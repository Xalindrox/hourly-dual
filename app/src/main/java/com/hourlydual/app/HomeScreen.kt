package com.hourlydual.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.PowerManager
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date

private val Ink = Color(0xFFF3F0E7)
private val Muted = Color(0xFFA8A294)
private val Card = Color(0xFF1C2118)
private val Warn = Color(0xFFE4B15A)

private val HourlyColors = darkColorScheme(
    background = Color(0xFF121410),
    surface = Card,
    primary = Color(0xFFD7E26A),
    onPrimary = Color(0xFF1A1C12),
    onBackground = Ink,
    onSurface = Ink,
)

data class HomeState(
    val enabled: Boolean,
    val capturing: Boolean,
    val nextAt: Long,
    val lastRunAt: Long,
    val summary: String,
    val backUri: Uri?,
    val frontUri: Uri?,
    val exactAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val cameraGranted: Boolean,
    val intervalMinutes: Int,
    val locationAllowed: Boolean,
    val locationOn: Boolean,
) {
    companion object {
        fun from(context: Context): HomeState {
            val store = SettingsStore(context)
            val power = context.getSystemService(PowerManager::class.java)
            return HomeState(
                enabled = store.enabled,
                capturing = Bus.capturing.value,
                nextAt = store.nextAt,
                lastRunAt = store.lastRunAt,
                summary = store.summary,
                backUri = store.backUri?.let(Uri::parse),
                frontUri = store.frontUri?.let(Uri::parse),
                exactAllowed = CaptureScheduler.canExact(context),
                batteryUnrestricted = power.isIgnoringBatteryOptimizations(context.packageName),
                cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED,
                intervalMinutes = store.intervalMinutes,
                locationAllowed = LocationFix.allowed(context),
                locationOn = LocationFix.switchedOn(context),
            )
        }
    }
}

@Composable
fun HourlyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = HourlyColors, content = content)
}

@Composable
fun rememberHomeState(): HomeState {
    val context = LocalContext.current
    val tick by Bus.ticks.collectAsStateWithLifecycle()
    val capturing by Bus.capturing.collectAsStateWithLifecycle()
    return remember(tick, capturing) { HomeState.from(context) }
}

@Composable
fun HomeScreen(
    state: HomeState,
    onToggle: () -> Unit,
    onTakeNow: () -> Unit,
    onAllowExact: () -> Unit,
    onAllowBattery: () -> Unit,
    onAllowLocation: () -> Unit,
    onInterval: (Int) -> Unit,
    onOpen: (Uri) -> Unit,
) {
    val context = LocalContext.current
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Text("Hourly Dual", color = Ink, fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            Text(
                "Takes one photo with the back camera and one with the front camera ${intervalPhrase(state.intervalMinutes)}. " +
                    "The time and location are printed on each photo and saved inside the file, so anyone you send it to can see them. " +
                    "This app has no internet access, but the phone's own photo backup can still upload the photos.",
                color = Muted,
                fontSize = 16.sp,
                lineHeight = 22.sp,
            )
            Spacer(Modifier.height(20.dp))
            StatusCard(context, state)
            if (state.enabled && !state.exactAllowed) {
                Spacer(Modifier.height(12.dp))
                Warning("Exact alarms are off, so scheduled photos will not run.", "Allow exact alarms", onAllowExact)
            }
            if (state.enabled && !state.batteryUnrestricted) {
                Spacer(Modifier.height(12.dp))
                Warning(
                    "Battery optimization can skip photos while the phone is asleep.",
                    "Allow unrestricted battery",
                    onAllowBattery,
                )
            }
            if (!state.locationAllowed || !state.locationOn) {
                Spacer(Modifier.height(12.dp))
                Warning(
                    if (state.locationAllowed) "The phone's location is switched off, so photos have no location."
                    else "Location is not allowed, so photos have no location.",
                    if (state.locationAllowed) "Turn on location" else "Allow location",
                    onAllowLocation,
                )
            }
            Spacer(Modifier.height(20.dp))
            IntervalPicker(state.intervalMinutes, onInterval)
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onToggle,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(if (state.enabled) "Turn off" else "Turn on", fontSize = 16.sp)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onTakeNow,
                enabled = !state.capturing,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(if (state.capturing) "Taking photos…" else "Take photos now", fontSize = 16.sp)
            }
            Spacer(Modifier.height(24.dp))
            Text("Latest pair", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                PhotoTile(Modifier.weight(1f), "Back", "Pictures/Hourly Dual/Back", state.backUri, onOpen)
                PhotoTile(Modifier.weight(1f), "Front", "Pictures/Hourly Dual/Front", state.frontUri, onOpen)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IntervalPicker(selected: Int, onInterval: (Int) -> Unit) {
    Text("Take photos every", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        INTERVAL_CHOICES.forEach { minutes ->
            FilterChip(
                selected = minutes == selected,
                onClick = { onInterval(minutes) },
                label = { Text(intervalLabel(minutes), fontSize = 15.sp) },
                colors = FilterChipDefaults.filterChipColors(
                    labelColor = Ink,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

@Composable
private fun StatusCard(context: Context, state: HomeState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Card)
            .padding(18.dp),
    ) {
        Text(if (state.enabled) "On" else "Off", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        val next = when {
            state.capturing -> "Taking the back photo, then the front photo."
            state.enabled && state.nextAt > 0L -> "Next photos at ${clock(context, state.nextAt)}."
            state.enabled -> "Waiting to schedule the next photos."
            else -> "Photos are not scheduled."
        }
        Text(next, color = Ink, fontSize = 16.sp, lineHeight = 22.sp)
        if (state.enabled && !state.cameraGranted) {
            Spacer(Modifier.height(8.dp))
            Text("Camera permission is off.", color = Warn, fontSize = 14.sp)
        }
        if (state.lastRunAt > 0L) {
            Spacer(Modifier.height(8.dp))
            val summary = state.summary.ifBlank { "Finished." }
            Text(
                "Last run ${clock(context, state.lastRunAt)}. $summary",
                color = Muted,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }
        if (state.enabled) {
            Spacer(Modifier.height(8.dp))
            Text(
                "An alarm-clock icon stays in the status bar so the phone does not sleep through a photo.",
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun Warning(text: String, action: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Card)
            .padding(18.dp),
    ) {
        Text(text, color = Warn, fontSize = 15.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onClick, shape = RoundedCornerShape(12.dp)) {
            Text(action)
        }
    }
}

@Composable
private fun PhotoTile(
    modifier: Modifier,
    label: String,
    folder: String,
    uri: Uri?,
    onOpen: (Uri) -> Unit,
) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        bitmap = uri?.let { loadThumb(context, it) }
    }
    Column(modifier) {
        Text(label, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0C0E0B))
                .clickable(enabled = uri != null) { uri?.let(onOpen) },
            contentAlignment = Alignment.Center,
        ) {
            val image = bitmap
            if (image != null) {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = label,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Text(
                    if (uri == null) "No photo yet" else "Could not read the photo",
                    color = Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(folder, color = Muted, fontSize = 11.sp, lineHeight = 14.sp)
    }
}

private fun clock(context: Context, millis: Long): String {
    return DateFormat.getTimeFormat(context).format(Date(millis))
}

private suspend fun loadThumb(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return@withContext null
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 480)
    }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}

private fun sampleSize(width: Int, height: Int, target: Int): Int {
    var sample = 1
    while (width / (sample * 2) >= target && height / (sample * 2) >= target) sample *= 2
    return sample
}
