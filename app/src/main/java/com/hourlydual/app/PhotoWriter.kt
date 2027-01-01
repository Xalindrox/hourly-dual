package com.hourlydual.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.location.Location
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Prints the time and position on a photo, writes both to its metadata, and adds it to the gallery. */
object PhotoWriter {
    private const val TAG = "HourlyDual"
    private const val FRESH_MS = 10 * 60 * 1000L
    private val PRINTED = DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm:ss xxx", Locale.ENGLISH)
    private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
    private val EXIF_TIME = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ENGLISH)
    private val EXIF_OFFSET = DateTimeFormatter.ofPattern("xxx", Locale.ENGLISH)

    // Re-encoding drops the camera's own metadata, so these are carried over.
    private val KEEP = listOf(
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE,
    )

    fun write(context: Context, raw: File, folder: String, name: String, takenAt: Instant, place: Location?): Uri {
        val printed = File(raw.path + ".out")
        try {
            val source = try {
                print(raw, printed, lines(takenAt, place))
                printed
            } catch (t: Throwable) {
                // An unprinted photo is better than none. Its metadata still has the time and place.
                Log.e(TAG, "could not print on the photo", t)
                raw
            }
            tag(source, takenAt, place)
            return publish(context, source, folder, name, takenAt)
        } finally {
            printed.delete()
        }
    }

    private fun lines(takenAt: Instant, place: Location?): List<String> {
        val zone = ZoneId.systemDefault()
        val where = if (place == null) {
            "Location unavailable"
        } else {
            val spot = String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude)
            val accuracy = if (place.hasAccuracy()) " ±${Math.round(place.accuracy)} m" else ""
            val age = LocationFix.ageMs(place)
            val note = if (age > FRESH_MS) {
                " (as of ${CLOCK.format(Instant.now().minusMillis(age).atZone(zone))})"
            } else {
                ""
            }
            spot + accuracy + note
        }
        return listOf(PRINTED.format(takenAt.atZone(zone)), where)
    }

    private fun print(raw: File, out: File, lines: List<String>) {
        val exif = ExifInterface(raw)
        val source = BitmapFactory.decodeFile(raw.path) ?: throw IOException("unreadable photo")
        val degrees = exif.rotationDegrees
        val matrix = Matrix().apply {
            if (exif.isFlipped) postScale(-1f, 1f)
            postRotate(degrees.toFloat())
        }
        // Bake the rotation in, so the text is upright in every viewer.
        val upright = if (matrix.isIdentity) {
            source
        } else {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
                .also { if (it !== source) source.recycle() }
        }
        val photo = if (upright.isMutable) {
            upright
        } else {
            upright.copy(Bitmap.Config.ARGB_8888, true).also { upright.recycle() }
        }

        val canvas = Canvas(photo)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = minOf(photo.width, photo.height) * 0.032f
        }
        val pad = paint.textSize * 0.6f
        val widest = lines.maxOf { paint.measureText(it) }
        val room = photo.width - 2 * pad
        if (widest > room) paint.textSize *= room / widest
        val step = paint.textSize * 1.3f
        val top = photo.height - step * lines.size - pad
        canvas.drawRect(
            0f, top, photo.width.toFloat(), photo.height.toFloat(),
            Paint().apply { color = Color.argb(140, 0, 0, 0) },
        )
        lines.forEachIndexed { i, line ->
            canvas.drawText(line, pad, top + pad / 2 + step * i + paint.textSize, paint)
        }
        val ok = out.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        photo.recycle()
        if (!ok) throw IOException("could not encode the photo")

        val copy = ExifInterface(out)
        KEEP.forEach { key -> exif.getAttribute(key)?.let { copy.setAttribute(key, it) } }
        copy.saveAttributes()
    }

    private fun tag(file: File, takenAt: Instant, place: Location?) {
        val local = takenAt.atZone(ZoneId.systemDefault())
        ExifInterface(file).apply {
            for (key in listOf(
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_DATETIME_DIGITIZED,
            )) setAttribute(key, EXIF_TIME.format(local))
            for (key in listOf(
                ExifInterface.TAG_OFFSET_TIME,
                ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
                ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            )) setAttribute(key, EXIF_OFFSET.format(local))
            if (place != null) setGpsInfo(place)
            saveAttributes()
        }
    }

    private fun publish(context: Context, file: File, folder: String, name: String, takenAt: Instant): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Hourly Dual/$folder")
            put(MediaStore.Images.Media.DATE_TAKEN, takenAt.toEpochMilli())
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("gallery refused the photo")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("gallery refused the photo")
            out.use { sink -> file.inputStream().use { it.copyTo(sink) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }
}
