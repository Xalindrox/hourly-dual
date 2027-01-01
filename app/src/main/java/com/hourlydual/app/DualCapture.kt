package com.hourlydual.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.location.Location
import android.net.Uri
import android.util.Log
import android.view.Display
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class CameraShot(val folder: String, val uri: Uri?, val problem: String?) {
    fun describe(): String {
        val detail = problem?.replace('\n', ' ')?.take(80)
        return when {
            uri != null -> "$folder saved"
            problem == MISSING -> "no $folder camera"
            detail.isNullOrBlank() -> "$folder failed"
            else -> "$folder failed ($detail)"
        }
    }

    companion object {
        const val MISSING = "missing"
    }
}

data class PairResult(val back: CameraShot, val front: CameraShot, val located: Boolean) {
    val summary: String
        get() = "${back.describe()}. ${front.describe()}." + if (located) "" else " No location."
}

/**
 * Opens one camera at a time. Most phones cannot run the front and back sensors together,
 * and a still capture stalls unless something is draining preview frames.
 */
class DualCapture(
    private val context: Context,
    private val owner: LifecycleOwner,
) {
    private class Raw(val file: File, val takenAt: Instant)

    suspend fun capturePair(): PairResult = coroutineScope {
        // Look for the position while the cameras work, so the pair is not held up.
        val place = async {
            try {
                LocationFix.get(context)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.e(TAG, "no location", t)
                null
            }
        }
        val provider = ProcessCameraProvider.getInstance(context).await()
        val stamp = STAMP.format(Instant.now().atZone(ZoneId.systemDefault()))
        val back = captureOne(provider, "Back", CameraSelector.DEFAULT_BACK_CAMERA)
        delay(500)
        val front = captureOne(provider, "Front", CameraSelector.DEFAULT_FRONT_CAMERA)
        val fix = withTimeoutOrNull(30_000) { place.await() }
        place.cancel()
        PairResult(finish("Back", stamp, back, fix), finish("Front", stamp, front, fix), fix != null)
    }

    private suspend fun finish(folder: String, stamp: String, shot: Result<Raw>, fix: Location?): CameraShot {
        val raw = shot.getOrElse { return CameraShot(folder, null, it.message ?: it.javaClass.simpleName) }
        return withContext(Dispatchers.IO) {
            try {
                val name = "${folder.lowercase()}_$stamp.jpg"
                val uri = PhotoWriter.write(context, raw.file, folder, name, raw.takenAt, fix)
                Log.i(TAG, "$folder saved $uri")
                CameraShot(folder, uri, null)
            } catch (t: Throwable) {
                Log.e(TAG, "$folder not saved", t)
                CameraShot(folder, null, t.message ?: t.javaClass.simpleName)
            } finally {
                raw.file.delete()
            }
        }
    }

    private suspend fun captureOne(
        provider: ProcessCameraProvider,
        folder: String,
        selector: CameraSelector,
    ): Result<Raw> {
        val present = try {
            provider.hasCamera(selector)
        } catch (t: Throwable) {
            return Result.failure(t)
        }
        if (!present) return Result.failure(IllegalStateException(CameraShot.MISSING))

        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionFilter { sizes, _ ->
                        listOf(sizes.minBy { it.width.toLong() * it.height })
                    }
                    .build(),
            )
            .build()
        val firstFrame = CompletableDeferred<Unit>()
        analysis.setAnalyzer(ContextCompat.getMainExecutor(context)) { image ->
            image.close()
            if (!firstFrame.isCompleted) firstFrame.complete(Unit)
        }
        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setJpegQuality(90)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionFilter { sizes, _ ->
                        val underCap = sizes.filter { it.width.toLong() * it.height <= MAX_PIXELS }
                        val pool = underCap.ifEmpty { sizes }
                        pool.sortedByDescending { it.width.toLong() * it.height }
                    }
                    .build(),
            )
            .build()
        imageCapture.flashMode = ImageCapture.FLASH_MODE_OFF
        imageCapture.targetRotation = rotation()

        try {
            provider.unbindAll()
            provider.bindToLifecycle(owner, selector, analysis, imageCapture)
            val sawFrame = try {
                withTimeout(8_000) { firstFrame.await() }
                true
            } catch (e: TimeoutCancellationException) {
                false
            }
            if (sawFrame) delay(700)
            return Result.success(withTimeout(20_000) { shoot(imageCapture, folder) })
        } catch (e: TimeoutCancellationException) {
            return Result.failure(IllegalStateException("timed out"))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e(TAG, "$folder failed", t)
            return Result.failure(t)
        } finally {
            analysis.clearAnalyzer()
            provider.unbindAll()
        }
    }

    private suspend fun shoot(imageCapture: ImageCapture, folder: String): Raw {
        val file = File(context.cacheDir, "raw_${folder.lowercase()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        return suspendCancellableCoroutine { cont ->
            imageCapture.takePicture(
                options,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        if (cont.isActive) cont.resume(Raw(file, Instant.now()))
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resumeWithException(exception)
                    }
                },
            )
        }
    }

    /** Context.getDisplay() throws for an application context, so ask the DisplayManager. */
    private fun rotation(): Int {
        return context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    private companion object {
        const val TAG = "HourlyDual"
        const val MAX_PIXELS = 8_000_000L
        val STAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
    }
}
