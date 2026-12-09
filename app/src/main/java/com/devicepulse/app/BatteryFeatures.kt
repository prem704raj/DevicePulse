package com.devicepulse.app

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Entity(tableName = "discharge_history")
data class DischargeRecord(
    @PrimaryKey val startWall: Long, val endWall: Long, val startLevel: Int?, val endLevel: Int?,
    val screenOnMs: Long, val screenOffMs: Long, val reason: String
) {
    val recordedMs: Long get() = screenOnMs + screenOffMs
    val coverage: Int get() = if (endWall > startWall) (recordedMs * 100.0 / (endWall - startWall)).toInt().coerceIn(0, 100) else 0
    companion object {
        fun from(c: DischargeCycle, reason: String) = DischargeRecord(c.startWall, c.endWall, c.startLevel, c.endLevel, c.screenOnMs, c.screenOffMs, reason)
    }
}
internal data class WeeklyFacts(val count: Int, val averageMs: Long?, val daysRecorded: Int)
internal object BatteryFeatureMath {
    fun weekly(sessions: List<Session>, days: List<Daily>, now: Long, zone: ZoneId = ZoneId.systemDefault()): WeeklyFacts {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        val complete = sessions.distinctBy { Triple(it.startWall, it.endWall, it.plug) }.filter {
            it.startWall >= start && it.endWall <= now && it.endReason == "Unplugged" && it.durationMs >= 60_000 && it.durationMs <= it.endWall - it.startWall + 10_000 &&
                it.startLevel in 0..100 && it.endLevel in 0..100 && it.endLevel!! > it.startLevel!!
        }
        return WeeklyFacts(complete.size, complete.takeIf { it.isNotEmpty() }?.map { it.durationMs.toDouble() }?.average()?.toLong(),
            days.filter { it.day in today.minusDays(6).toEpochDay()..today.toEpochDay() && (it.sampleCount > 0 || it.observedMs > 0) }.map { it.day }.distinct().size)
    }
    fun drainAlertDue(now: Long, last: Long, p: Preferences, minute: Int): Boolean =
        p.unusualDrainAlert && (last <= 0 || now - last >= 6 * 3_600_000L) &&
            !(p.quietHoursEnabled && QuietHours.isQuietMinute(minute, p.quietStartMin, p.quietEndMin))
    fun finishTime(now: Long, etaMs: Long?, available: Boolean, use24h: Boolean, zone: ZoneId = ZoneId.systemDefault()): String? {
        if (!available || etaMs == null || etaMs !in 1..86_400_000L) return null
        val finish = Instant.ofEpochMilli(now + etaMs).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val prefix = if (finish.toLocalDate() == today) "" else "tomorrow "
        return "Ready around $prefix" + finish.format(DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm a", Locale.getDefault()))
    }
}
internal data class DrainWarning(val rate: Double, val usual: Double)
internal class IdleDrainWatch {
    private val readings = java.util.ArrayDeque<Reading>()
    fun reset() = readings.clear()
    fun evaluate(r: Reading, days: List<Daily>, enabled: Boolean, screenTransition: Boolean = false): DrainWarning? {
        if (!enabled || r.plugged != false || r.screenOn || r.level == null || screenTransition) { reset(); return null }
        val previous = readings.peekLast()
        if (previous != null && (!Measurements.contiguous(previous, r, 120_000) || r.level > previous.level!!)) reset()
        readings.add(r)
        while (readings.size > 1 && r.elapsed - (readings.peekFirst()?.elapsed ?: r.elapsed) > 3_600_000L) readings.removeFirst()
        val first = readings.peekFirst() ?: return null
        val span = r.elapsed - first.elapsed
        if (span < 55 * 60_000L) return null
        val loss = first.level!! - r.level
        if (loss < 3) return null
        val today = DailyMath.day(r.wall)
        val past = days.filter { it.day in (today - 7) until today && it.offMs >= 3_600_000 && it.offLoss >= 0 }
        val ms = past.sumOf { it.offMs }; val used = past.sumOf { it.offLoss }
        if (past.map { it.day }.distinct().size < 3 || ms < 8 * 3_600_000L || used < 2) return null
        val usual = used * 3_600_000 / ms
        val rate = loss * 3_600_000.0 / span
        return if (rate >= maxOf(3.0, usual * 2.5)) DrainWarning(rate, usual) else null
    }
}
