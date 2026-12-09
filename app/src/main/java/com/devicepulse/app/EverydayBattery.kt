package com.devicepulse.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

internal data class NightWindow(val start: Long, val end: Long)
internal data class NightReport(
    val window: NightWindow, val observedMs: Long, val unpluggedMs: Long,
    val chargedMs: Long, val screenOffMs: Long, val usedPercent: Double,
    val corrected: Boolean
) {
    val coverage: Int get() = (observedMs * 100.0 / (window.end - window.start)).toInt().coerceIn(0, 100)
    val fullUnplugged: Boolean get() = coverage >= 80 && chargedMs == 0L && unpluggedMs >= (window.end - window.start) * 0.8 && !corrected
}
internal object EverydayBatteryMath {
    fun shortTime(ms: Long): String {
        val minutes = (ms / 60_000).coerceAtLeast(0)
        val hours = minutes / 60
        return when {
            hours == 0L -> "$minutes min"
            hours < 24L -> "$hours h" + if (minutes % 60 > 0) " ${minutes % 60} min" else ""
            else -> "${hours / 24} d ${hours % 24} h"
        }
    }

    /** Last completed 22:00–07:00 local window, including daylight saving changes. */
    fun lastNight(now: Long, zone: ZoneId = ZoneId.systemDefault()): NightWindow {
        val local = Instant.ofEpochMilli(now).atZone(zone)
        val endDate = if (local.hour >= 7) local.toLocalDate() else local.toLocalDate().minusDays(1)
        return NightWindow(endDate.minusDays(1).atTime(22, 0).atZone(zone).toInstant().toEpochMilli(),
            endDate.atTime(7, 0).atZone(zone).toInstant().toEpochMilli())
    }
    fun night(samples: List<Sample>, window: NightWindow): NightReport {
        var observed = 0L; var unplugged = 0L; var charging = 0L; var off = 0L; var loss = 0.0; var corrected = false
        val sorted = samples.distinctBy { it.wall }.sortedBy { it.wall }
        for ((a, b) in sorted.zipWithNext()) {
            if (!b.follows(a)) continue
            val wallSpan = b.wall - a.wall
            val clipped = (minOf(b.wall, window.end) - maxOf(a.wall, window.start)).coerceAtLeast(0)
            if (clipped <= 0 || wallSpan <= 0) continue
            val dt = ((b.elapsed - a.elapsed) * clipped.toDouble() / wallSpan).toLong()
            observed += dt
            if (a.plug != null && b.plug != null && (a.plug != 0 || b.plug != 0)) charging += dt
            if (a.plug == 0 && b.plug == 0 && a.level in 0..100 && b.level in 0..100) {
                unplugged += dt
                if (!a.screenOn && !b.screenOn && b.screenTransition != true) off += dt
                val difference = a.level!! - b.level!!
                if (difference < 0) corrected = true
                // Include rising percentage corrections instead of accumulating only downward steps.
                loss += difference * clipped.toDouble() / wallSpan
            }
        }
        return NightReport(window, observed, unplugged, charging, off, loss.coerceAtLeast(0.0), corrected)
    }
    /** At least two recorded hours and 3 percentage points avoid extrapolating a short burst. */
    fun timeLeft(level: Int?, observedMs: Long, usedPercent: Double): Long? {
        if (level == null || level !in 1..100 || observedMs < 2 * 3_600_000L || !usedPercent.isFinite() || usedPercent < 3.0) return null
        val estimate = level * observedMs.toDouble() / usedPercent
        return estimate.toLong().takeIf { it in 60_000L..7 * 86_400_000L }
    }
    fun latestCharge(sessions: List<Session>, now: Long): Session? = sessions
        .filter { it.endReason == "Unplugged" && it.startLevel in 0..100 && it.endLevel in 0..100 && it.endLevel!! > it.startLevel!! && it.durationMs >= 60_000 && it.endWall in (now - 7 * 86_400_000L)..now }
        .maxByOrNull { it.endWall }
}

@Composable
internal fun BatteryTimeLeftCard(reading: Reading, days: List<Daily>?) {
    val recent = remember(days, DailyMath.day(reading.wall)) {
        days.orEmpty().filter { it.day in (DailyMath.day(reading.wall) - 6)..DailyMath.day(reading.wall) }
    }
    val total = remember(recent) { DailyMath.total(recent) }
    val mixed = EverydayBatteryMath.timeLeft(reading.level, total.onMs + total.offMs, total.onLoss + total.offLoss)
    val on = EverydayBatteryMath.timeLeft(reading.level, total.onMs, total.onLoss)
    val off = EverydayBatteryMath.timeLeft(reading.level, total.offMs, total.offLoss)
    PulseCard(modifier = Modifier.testTag("battery_time_left")) {
        PulseSection("Battery time left", subtitle = if (reading.level == 0) "Connect a charger" else if (mixed != null) "About ${EverydayBatteryMath.shortTime(mixed)} with similar use" else "Learning your battery use")
        if (mixed == null && reading.level != 0) Text("Keep monitoring during normal use. An estimate needs at least 2 recorded hours and 3% battery used.")
        if (on != null || off != null) MetricGrid(listOf(
            "If using the screen" to (on?.let(EverydayBatteryMath::shortTime) ?: "Learning"),
            "If mostly idle" to (off?.let(EverydayBatteryMath::shortTime) ?: "Learning")
        ))
        Text("Based on recorded unplugged use from the last 7 days. Estimates change with apps, signal and brightness.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun LastChargeRecapCard(session: Session, tempUnit: String, open: () -> Unit) {
    PulseCard(modifier = Modifier.testTag("last_charge_recap")) {
        PulseSection("Last charge", subtitle = "${session.startLevel}% → ${session.endLevel}% · ${timestamp(session.endWall)}")
        MetricGrid(listOf("Battery added" to "${session.endLevel!! - session.startLevel!!}%", "Recorded time" to EverydayBatteryMath.shortTime(session.durationMs)))
        session.maxTemp?.let { temp -> Text("Highest battery temperature: ${num(Measurements.displayTemp(temp, tempUnit), Measurements.tempSuffix(tempUnit))}") }
        TextButton(onClick = open) { Text("View this charge") }
    }
}

@Composable
internal fun OvernightReportCard(report: NightReport?) {
    PulseCard(modifier = Modifier.testTag("overnight_report")) {
        PulseSection("Last night", subtitle = "10 pm–7 am · ${report?.window?.end?.let { timestamp(it) } ?: "Loading"}")
        when {
            report == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            report.observedMs == 0L -> Text("No recording for this night yet. Start monitoring before bed to see your morning report.")
            report.fullUnplugged -> {
                Text("${report.usedPercent.roundToInt()}% battery used overnight", style = MaterialTheme.typography.titleLarge)
                Text("Screen off for ${EverydayBatteryMath.shortTime(report.screenOffMs)} · ${report.coverage}% recorded")
            }
            else -> {
                Text("Partial night · ${report.coverage}% recorded", style = MaterialTheme.typography.titleMedium)
                Text("${EverydayBatteryMath.shortTime(report.unpluggedMs)} recorded on battery · ${num(report.usedPercent, "%", 1)} net drop during those intervals")
                if (report.chargedMs > 0) Text("Charging was recorded, so this is not a full-night drain measurement.")
                if (report.corrected) Text("Battery percentage rose while unplugged; readings may have recalibrated.")
                if (report.coverage < 80) Text("Keep monitoring through the night for a more complete report.")
            }
        }
        Text("Based on recorded intervals, not a sleep or per-app battery measurement.", style = MaterialTheme.typography.bodySmall)
    }
}
