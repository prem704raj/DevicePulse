package com.devicepulse.app

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

@Entity(tableName = "daily")
data class Daily(
    @PrimaryKey val day: Long,
    val observedMs: Long = 0,
    val pluggedMs: Long = 0,
    val unpluggedMs: Long = 0,
    val powerMs: Long = 0,
    val pluggedEnergyWh: Double = 0.0,
    val drainEnergyWh: Double = 0.0,
    val drainPowerMs: Long = 0,
    val onMs: Long = 0,
    val offMs: Long = 0,
    val onLoss: Double = 0.0,
    val offLoss: Double = 0.0,
    val onChargeLossMah: Double = 0.0,
    val offChargeLossMah: Double = 0.0,
    val onCounterMs: Long = 0,
    val offCounterMs: Long = 0,
    val starts: Int = 0,
    val maxTemp: Double? = null,
    val minLevel: Int? = null,
    val maxLevel: Int? = null,
    val sampleCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val deepSleepMs: Long = 0,
    @ColumnInfo(defaultValue = "0") val deepSleepTrackedMs: Long = 0
) {
    operator fun plus(b: Daily) = copy(
        observedMs = observedMs + b.observedMs,
        pluggedMs = pluggedMs + b.pluggedMs,
        unpluggedMs = unpluggedMs + b.unpluggedMs,
        powerMs = powerMs + b.powerMs,
        pluggedEnergyWh = pluggedEnergyWh + b.pluggedEnergyWh,
        drainEnergyWh = drainEnergyWh + b.drainEnergyWh,
        drainPowerMs = drainPowerMs + b.drainPowerMs,
        onMs = onMs + b.onMs,
        offMs = offMs + b.offMs,
        onLoss = onLoss + b.onLoss,
        offLoss = offLoss + b.offLoss,
        onChargeLossMah = onChargeLossMah + b.onChargeLossMah,
        offChargeLossMah = offChargeLossMah + b.offChargeLossMah,
        onCounterMs = onCounterMs + b.onCounterMs,
        offCounterMs = offCounterMs + b.offCounterMs,
        starts = starts + b.starts,
        maxTemp = listOfNotNull(maxTemp, b.maxTemp).maxOrNull(),
        minLevel = listOfNotNull(minLevel, b.minLevel).minOrNull(),
        maxLevel = listOfNotNull(maxLevel, b.maxLevel).maxOrNull(),
        sampleCount = sampleCount + b.sampleCount,
        deepSleepMs = deepSleepMs + b.deepSleepMs,
        deepSleepTrackedMs = deepSleepTrackedMs + b.deepSleepTrackedMs
    )

    fun drainRate(on: Boolean): Double? {
        val ms = if (on) onMs else offMs
        val loss = if (on) onLoss else offLoss
        return if (ms >= 900_000 && loss >= 0) loss * 3_600_000 / ms else null
    }

    fun counterRate(on: Boolean): Double? {
        val ms = if (on) onCounterMs else offCounterMs
        val loss = if (on) onChargeLossMah else offChargeLossMah
        return if (ms >= 900_000 && loss >= 0) loss * 3_600_000 / ms else null
    }

    fun deepSleepPercent(): Double? =
        if (deepSleepTrackedMs >= 60_000) (deepSleepMs * 100.0 / deepSleepTrackedMs).coerceIn(0.0, 100.0) else null
}

object DailyMath {
    fun day(wall: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(wall).atZone(zone).toLocalDate().toEpochDay()

    // Intervals are only credited when the recorder established continuity. Split at local midnight,
    // including DST; use elapsed time for duration, proportional wall boundaries for allocation.
    fun interval(a: Reading, b: Reading, zone: ZoneId = ZoneId.systemDefault(), screenTransition: Boolean = false): List<Daily> {
        if (!Measurements.contiguous(a, b, 180_000) || b.wall <= a.wall) return emptyList()
        val elapsed = b.elapsed - a.elapsed
        val wallSpan = b.wall - a.wall
        val sleepDelta = Measurements.deepSleepDeltaMs(a, b)
        var cursor = a.wall
        var used = 0L
        val result = mutableListOf<Daily>()
        while (cursor < b.wall) {
            val day = day(cursor, zone)
            val boundary = LocalDate.ofEpochDay(day + 1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = minOf(b.wall, boundary)
            if (end <= cursor) break
            val cumulative = if (end == b.wall) elapsed else ((end - a.wall).toDouble() / wallSpan * elapsed).toLong()
            val ms = cumulative - used
            val f = ms.toDouble() / elapsed
            val plugged = a.plugged == true && b.plugged == true && a.plug == b.plug
            val unplugged = a.plugged == false && b.plugged == false
            val stableScreen = unplugged && a.screenOn == b.screenOn && !screenTransition
            val loss = if (stableScreen && a.level != null && b.level != null) (a.level - b.level) * f else null
            val chargeLoss = if (stableScreen && a.chargeUah != null && b.chargeUah != null) (a.chargeUah.toLong() - b.chargeUah) / 1000.0 * f else null
            val counter = chargeLoss?.takeIf { kotlin.math.abs(it) <= 100_000.0 * ms / 3_600_000 }
            val wa = a.usablePowerW
            val wb = b.usablePowerW
            val energy = if (wa != null && wb != null) (wa + wb) / 2 * ms / 3_600_000 else null
            val sleepTracked = if (sleepDelta != null && stableScreen && !a.screenOn) ms else 0L
            val sleepMs = if (sleepDelta != null && sleepTracked > 0L) (sleepDelta.first * f).toLong().coerceIn(0L, sleepTracked) else 0L
            result += Daily(
                day = day,
                observedMs = ms,
                pluggedMs = if (plugged) ms else 0,
                unpluggedMs = if (unplugged) ms else 0,
                powerMs = if (plugged && energy != null) ms else 0,
                pluggedEnergyWh = if (plugged) energy ?: 0.0 else 0.0,
                drainEnergyWh = if (unplugged) -(energy ?: 0.0) else 0.0,
                drainPowerMs = if (unplugged && energy != null) ms else 0,
                onMs = if (loss != null && a.screenOn) ms else 0,
                offMs = if (loss != null && !a.screenOn) ms else 0,
                onLoss = if (a.screenOn) loss ?: 0.0 else 0.0,
                offLoss = if (!a.screenOn) loss ?: 0.0 else 0.0,
                onChargeLossMah = if (a.screenOn) counter ?: 0.0 else 0.0,
                offChargeLossMah = if (!a.screenOn) counter ?: 0.0 else 0.0,
                onCounterMs = if (counter != null && a.screenOn) ms else 0,
                offCounterMs = if (counter != null && !a.screenOn) ms else 0,
                deepSleepMs = sleepMs,
                deepSleepTrackedMs = sleepTracked
            )
            cursor = end
            used = cumulative
        }
        return result
    }

    fun total(days: List<Daily>): Daily = days.fold(Daily(0)) { a, b -> a + b }

    /** Estimates cumulative full-discharge cycles from logged screen-on + screen-off % drain. */
    fun estimatedDischargeCycles(days: List<Daily>): Double =
        days.sumOf { (it.onLoss + it.offLoss).coerceAtLeast(0.0) } / 100.0
}

object ChargeTargetEstimator {
    /**
     * Estimates time in ms from [currentLevel] to [targetLevel] using active charging session speed
     * when >=3% gained and >=3 min elapsed, or scaling Android's 100% ETA proportionally.
     */
    fun etaToTargetMs(
        currentLevel: Int?,
        targetLevel: Int,
        activeSession: Session?,
        osFullEtaMs: Long?
    ): Long? {
        val level = currentLevel ?: return null
        if (level >= targetLevel || targetLevel !in 1..100) return null
        val start = activeSession?.startLevel
        if (activeSession != null && activeSession.durationMs >= 180_000 && start != null && level > start + 2) {
            val ratePerMs = (level - start).toDouble() / activeSession.durationMs
            if (ratePerMs > 0.0) {
                return ((targetLevel - level) / ratePerMs).toLong().takeIf { it in 30_000L..24 * 3_600_000L }
            }
        }
        val fullEta = osFullEtaMs ?: return null
        if (targetLevel == 100) return fullEta
        val remainingTo100 = (100 - level).coerceAtLeast(1)
        return (fullEta.toDouble() * (targetLevel - level) / remainingTo100).toLong().takeIf { it in 30_000L..24 * 3_600_000L }
    }
}

object WearMath {
    /**
     * Estimates cyclic Li-Ion battery wear equivalent in full cycles for charging from
     * [startLevel] to [endLevel]. Higher states of charge cause exponentially steeper stress
     * (e.g., 0->80% = ~0.22 cycles; 80->100% = ~0.78 cycles; 0->100% = 1.00 cycle).
     */
    fun sessionWearCycles(startLevel: Int?, endLevel: Int?): Double? {
        val a = startLevel?.coerceIn(0, 100) ?: return null
        val b = endLevel?.coerceIn(0, 100) ?: return null
        if (b <= a) return null
        var sum = 0.0
        for (pct in (a + 1)..b) {
            sum += when {
                pct <= 60 -> 0.0020
                pct <= 75 -> 0.0040
                pct <= 85 -> 0.0080
                pct <= 92 -> 0.0200
                else -> 0.0750
            }
        }
        return sum
    }

    fun label(wearCycles: Double?): String? = when {
        wearCycles == null -> null
        wearCycles <= 0.30 -> "Low wear"
        wearCycles <= 0.60 -> "Moderate wear"
        else -> "High stress"
    }
}

@Entity(tableName = "profiles")
data class ChargerProfile(@PrimaryKey(autoGenerate = true) val id: Long = 0, val charger: String, val cable: String)

data class ProfileComparison(
    val profile: ChargerProfile,
    val count: Int,
    val medianW: Double?,
    val medianMinutesPer10: Double?,
    val medianTemp: Double?,
    val peakW: Double? = null,
    val avgScore: Int? = null,
    val medianScreenOffW: Double? = null
)

@Entity(tableName = "discharge_cycle")
data class DischargeCycle(
    @PrimaryKey val id: Int = 1,
    val startWall: Long,
    val startLevel: Int? = null,
    val endWall: Long,
    val endLevel: Int? = null,
    val startChargeUah: Int? = null,
    val endChargeUah: Int? = null,
    val screenOnMs: Long = 0,
    val screenOffMs: Long = 0,
    val energyWh: Double = 0.0,
    val powerMs: Long = 0,
    val deepSleepMs: Long = 0,
    val deepSleepTrackedMs: Long = 0,
    val levelLoss: Double = 0.0,
    val counterLossMah: Double = 0.0,
    val onMs: Long = 0,
    val offMs: Long = 0,
    val onLoss: Double = 0.0,
    val offLoss: Double = 0.0,
    val peakVoltageMv: Int? = null,
    @ColumnInfo(defaultValue = "1") val active: Boolean = true
) {
    fun powerMultiplier(dualCell: Boolean): Int = Measurements.powerMultiplier(dualCell, peakVoltageMv)

    fun displayEnergyWh(dualCell: Boolean): Double = energyWh * powerMultiplier(dualCell)

    fun displayChargeLossMah(dualCell: Boolean): Double =
        counterLossMah * Measurements.chargeMultiplier(dualCell)

    fun deepSleepPercent(): Double? =
        if (deepSleepTrackedMs >= 60_000) (deepSleepMs * 100.0 / deepSleepTrackedMs).coerceIn(0.0, 100.0) else null

    fun drainRate(on: Boolean): Double? {
        val ms = if (on) onMs else offMs
        val loss = if (on) onLoss else offLoss
        return if (ms >= 900_000 && loss >= 0.0) loss * 3_600_000 / ms else null
    }

    fun combinedDrainRatePerHour(): Double? {
        val totalMs = onMs + offMs
        val totalLoss = onLoss + offLoss
        return if (totalMs >= 900_000 && totalLoss > 0.05) totalLoss * 3_600_000 / totalMs else null
    }

    fun estimatedRemainingMs(currentLevel: Int?, fallbackRatePerHour: Double? = null): Long? {
        val level = currentLevel?.takeIf { it > 0 } ?: return null
        val rate = combinedDrainRatePerHour() ?: fallbackRatePerHour?.takeIf { it > 0.05 } ?: return null
        return ((level / rate) * 3_600_000.0).toLong().takeIf { it in 60_000L..14 * 86_400_000L }
    }
}

object DischargeCycleMath {
    fun start(r: Reading): DischargeCycle = DischargeCycle(
        id = 1,
        startWall = r.wall,
        startLevel = r.level,
        endWall = r.wall,
        endLevel = r.level,
        startChargeUah = r.chargeUah,
        endChargeUah = r.chargeUah,
        peakVoltageMv = r.voltageMv,
        active = true
    )

    fun add(c: DischargeCycle, a: Reading, b: Reading, screenTransition: Boolean = false): DischargeCycle {
        if (!Measurements.contiguous(a, b, 180_000) || a.plugged != false || b.plugged != false) return c
        val dt = b.elapsed - a.elapsed
        val stableScreen = a.screenOn == b.screenOn && !screenTransition
        val loss = if (stableScreen && a.level != null && b.level != null) (a.level - b.level).toDouble() else null
        val chargeLoss = if (stableScreen && a.chargeUah != null && b.chargeUah != null) (a.chargeUah.toLong() - b.chargeUah) / 1000.0 else null
        val counter = chargeLoss?.takeIf { kotlin.math.abs(it) <= 100_000.0 * dt / 3_600_000 }
        val wa = a.usablePowerW
        val wb = b.usablePowerW
        val energy = if (wa != null && wb != null) -((wa + wb) / 2.0 * dt / 3_600_000.0) else null
        val sleepDelta = Measurements.deepSleepDeltaMs(a, b)
        val sleepTracked = if (sleepDelta != null && stableScreen && !a.screenOn) dt else 0L
        val sleepMs = if (sleepDelta != null && sleepTracked > 0L) sleepDelta.first.coerceIn(0L, sleepTracked) else 0L
        return c.copy(
            endWall = b.wall,
            endLevel = b.level,
            endChargeUah = b.chargeUah,
            screenOnMs = c.screenOnMs + if (stableScreen && a.screenOn) dt else 0L,
            screenOffMs = c.screenOffMs + if (stableScreen && !a.screenOn) dt else 0L,
            energyWh = c.energyWh + (energy ?: 0.0),
            powerMs = c.powerMs + if (energy != null) dt else 0L,
            deepSleepMs = c.deepSleepMs + sleepMs,
            deepSleepTrackedMs = c.deepSleepTrackedMs + sleepTracked,
            levelLoss = c.levelLoss + (loss?.coerceAtLeast(0.0) ?: 0.0),
            counterLossMah = c.counterLossMah + (counter ?: 0.0),
            onMs = c.onMs + if (loss != null && a.screenOn) dt else 0L,
            offMs = c.offMs + if (loss != null && !a.screenOn) dt else 0L,
            onLoss = c.onLoss + if (a.screenOn) (loss ?: 0.0) else 0.0,
            offLoss = c.offLoss + if (!a.screenOn) (loss ?: 0.0) else 0.0,
            peakVoltageMv = listOfNotNull(c.peakVoltageMv, a.voltageMv, b.voltageMv).maxOrNull(),
            active = true
        )
    }
}

object SessionQuality {
    /** 0–100 quality score based on sensor coverage, thermal control, and counter integrity. */
    fun score(s: Session): Int {
        if (s.durationMs <= 0) return 0
        val powerRatio = (s.powerMs.toDouble() / s.durationMs).coerceIn(0.0, 1.0)
        val tempRatio = ((s.tempMs ?: s.powerMs).toDouble() / s.durationMs).coerceIn(0.0, 1.0)
        val thermalPenalty = when (val t = s.maxTemp) {
            null -> 10.0
            in 0.0..38.0 -> 0.0
            in 38.0..41.0 -> (t - 38.0) * 4.0
            else -> 12.0 + (t - 41.0) * 8.0
        }
        val anomalyPenalty = ((s.counterAnomalies ?: 0) * 15.0).coerceAtMost(30.0)
        val interruptionPenalty = if (s.endReason == null || s.endReason == "Interrupted") 15.0 else 0.0
        val raw = powerRatio * 55.0 + tempRatio * 45.0 - thermalPenalty - anomalyPenalty - interruptionPenalty
        return raw.roundToInt().coerceIn(0, 100)
    }
}

object Comparisons {
    fun eligible(s: Session, plug: Int): Boolean {
        val a = s.startLevel ?: return false
        val b = s.endLevel ?: return false
        return s.endReason == "Unplugged" && s.plug == plug && a in 10..30 && b in 70..90 &&
            s.durationMs >= 600_000 && s.powerMs.toDouble() / s.durationMs >= .8 &&
            s.maxTemp?.let { it in 10.0..45.0 } == true && s.minTemp?.let { it >= 10.0 } == true &&
            (s.tempMs ?: 0).toDouble() / s.durationMs >= .8 && s.energyWh > 0
    }

    fun flexibleEligible(s: Session, plug: Int): Boolean {
        val a = s.startLevel ?: return false
        val b = s.endLevel ?: return false
        return s.endReason != null && s.endReason != "Interrupted" && s.plug == plug &&
            (b - a) >= 15 && s.durationMs >= 600_000 &&
            s.powerMs.toDouble() / s.durationMs >= .75 && s.energyWh > 0
    }

    private fun median(v: List<Double>): Double? {
        val a = v.sorted()
        if (a.isEmpty()) return null
        return (a[(a.size - 1) / 2] + a[a.size / 2]) / 2
    }

    fun compare(profiles: List<ChargerProfile>, sessions: List<Session>, plug: Int): List<ProfileComparison> =
        benchmark(profiles, sessions, plug, strictStandard = true, minSessions = 2)

    fun benchmark(
        profiles: List<ChargerProfile>,
        sessions: List<Session>,
        plug: Int,
        strictStandard: Boolean = false,
        minSessions: Int = if (strictStandard) 2 else 1,
        dualCell: Boolean = false
    ): List<ProfileComparison> =
        profiles.map { p ->
            val valid = sessions.filter {
                it.profileId == p.id && if (strictStandard) eligible(it, plug) else flexibleEligible(it, plug)
            }
            if (valid.size < minSessions) {
                ProfileComparison(p, valid.size, null, null, null)
            } else {
                val watts = valid.mapNotNull { it.displayAvgW(dualCell) }
                val screenOffWatts = valid.mapNotNull { it.displayScreenOffAvgW(dualCell) }
                val minsPer10 = valid.mapNotNull { s ->
                    val start = s.startLevel
                    val end = s.endLevel
                    if (start != null && end != null && end > start) s.durationMs / 60_000.0 * 10 / (end - start) else null
                }
                ProfileComparison(
                    profile = p,
                    count = valid.size,
                    medianW = median(watts),
                    medianMinutesPer10 = median(minsPer10),
                    medianTemp = median(valid.mapNotNull { it.maxTemp }),
                    peakW = valid.mapNotNull { it.displayPeakW(dualCell) }.maxOrNull(),
                    avgScore = valid.map(SessionQuality::score).average().roundToInt(),
                    medianScreenOffW = median(screenOffWatts)
                )
            }
        }
}
