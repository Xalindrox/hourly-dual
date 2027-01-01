package com.hourlydual.app

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Every choice divides a day evenly, so shots land on the same clock times each day. */
val INTERVAL_CHOICES = listOf(5, 10, 15, 30, 60, 120, 180, 240, 360, 720, 1440)
const val DEFAULT_INTERVAL = 60

/**
 * The next multiple of [minutes] counted from local midnight, strictly after [now].
 * With 60, 7:43 becomes 8:00 and 8:00:00 becomes 9:00. With 180, 7:43 becomes 9:00.
 */
fun nextShot(minutes: Int, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Instant {
    val local = now.atZone(zone).truncatedTo(ChronoUnit.MINUTES)
    val minuteOfDay = local.hour * 60 + local.minute
    // Adding elapsed minutes keeps the result in the future even when the clocks go back.
    return local.plusMinutes((minutes - minuteOfDay % minutes).toLong()).toInstant()
}

fun intervalLabel(minutes: Int): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h"

fun intervalPhrase(minutes: Int): String = when {
    minutes == 60 -> "every hour"
    minutes == 1440 -> "once a day, at midnight"
    minutes < 60 -> "every $minutes minutes"
    else -> "every ${minutes / 60} hours"
}
