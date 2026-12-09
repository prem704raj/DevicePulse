package com.devicepulse.app

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class ChargingVerdictTier {
    SUPER_FAST,
    FAST,
    NORMAL,
    SLOW,
    HOLD,
    FULL,
    OVERHEAT,
    UNPLUGGED
}

data class ChargingVerdict(
    val tier: ChargingVerdictTier,
    val badge: String,
    val subtitle: String,
    val powerW: Double?
)

object ChargingVerdictEngine {
    fun evaluate(reading: Reading?, preferences: Preferences): ChargingVerdict {
        if (reading == null) {
            return ChargingVerdict(
                tier = ChargingVerdictTier.UNPLUGGED,
                badge = "Reading battery…",
                subtitle = "Waiting for live battery telemetry",
                powerW = null
            )
        }
        val dual = preferences.dualCellBattery
        val w = reading.displayPowerW(dual)
        val tempC = reading.temperatureC
        val mode = reading.chargingStateMode(dual)

        if (tempC != null && tempC >= preferences.heatLimit) {
            val disp = Measurements.displayTemp(tempC, preferences.tempUnit) ?: tempC
            val unit = Measurements.tempSuffix(preferences.tempUnit)
            return ChargingVerdict(
                tier = ChargingVerdictTier.OVERHEAT,
                badge = "Overheating · ${String.format(Locale.getDefault(), "%.1f%s", disp, unit)}",
                subtitle = "Battery is running hot — pause heavy apps or remove thick case",
                powerW = w
            )
        }

        if (reading.plugged != true) {
            val drawText = w?.let { String.format(Locale.getDefault(), "%.1f W draw", abs(it)) } ?: "On battery power"
            return ChargingVerdict(
                tier = ChargingVerdictTier.UNPLUGGED,
                badge = "Unplugged · On Battery",
                subtitle = "Plug in a charger to check Fast / Normal / Slow speed ($drawText)",
                powerW = w
            )
        }

        if (mode == ChargingStateMode.FULL || reading.level == 100) {
            return ChargingVerdict(
                tier = ChargingVerdictTier.FULL,
                badge = "Charge complete · ${reading.level?.let { "$it%" } ?: "OS reported"}",
                subtitle = "Charging complete — safe to unplug your charger",
                powerW = w
            )
        }

        if (mode == ChargingStateMode.OS_CAP_HOLD || mode == ChargingStateMode.BYPASS_OR_HOLD) {
            return ChargingVerdict(
                tier = ChargingVerdictTier.HOLD,
                badge = if (mode == ChargingStateMode.OS_CAP_HOLD) "80% Limit Hold" else "Power Hold / Bypass",
                subtitle = "Android reports charging paused; the reason is not available",
                powerW = w
            )
        }

        if (w == null || w <= 0.2) {
            return ChargingVerdict(
                tier = ChargingVerdictTier.NORMAL,
                badge = "Measuring Charge Speed…",
                subtitle = "Keep cable connected for a few seconds to read live wattage",
                powerW = w
            )
        }

        val wattLabel = String.format(Locale.getDefault(), "%.1f W", w)
        return when {
            w >= 25.0 -> ChargingVerdict(
                tier = ChargingVerdictTier.SUPER_FAST,
                badge = "Super Fast Charging · $wattLabel",
                subtitle = "High observed battery-side power; protocol unknown",
                powerW = w
            )
            w >= 15.0 -> ChargingVerdict(
                tier = ChargingVerdictTier.FAST,
                badge = "Fast Charging · $wattLabel",
                subtitle = "High observed battery-side power",
                powerW = w
            )
            w >= 7.5 -> ChargingVerdict(
                tier = ChargingVerdictTier.NORMAL,
                badge = "Normal Charging · $wattLabel",
                subtitle = "Observed battery power varies with charge level, temperature and phone use",
                powerW = w
            )
            else -> ChargingVerdict(
                tier = ChargingVerdictTier.SLOW,
                badge = "Slow Charging · $wattLabel",
                subtitle = "Low net power can reflect tapering, phone activity, temperature or the charging setup",
                powerW = w
            )
        }
    }
}

data class EtaBreakdown(
    val fullEtaMs: Long?,
    val targetEtaMs: Long?,
    val targetLevel: Int,
    val fromSystemApi: Boolean
)

object HybridEtaEstimator {
    private const val MIN_ETA_MS = 30_000L
    private const val MAX_ETA_MS = 24L * 3_600_000L

    fun estimate(
        reading: Reading?,
        preferences: Preferences,
        activeSession: Session?,
        estimatedCapacityMah: Double? = null
    ): EtaBreakdown {
        val target = preferences.chargeLimit.coerceIn(50, 100)
        if (reading == null || reading.plugged != true) {
            return EtaBreakdown(null, null, target, false)
        }
        val level = reading.level ?: return EtaBreakdown(null, null, target, false)
        if (reading.chargingStateMode(preferences.dualCellBattery) in setOf(ChargingStateMode.OS_CAP_HOLD, ChargingStateMode.BYPASS_OR_HOLD)) return EtaBreakdown(null, null, target, false)
        if (level >= 100 || reading.status == 5) {
            return EtaBreakdown(0L, if (level >= target) 0L else null, target, true)
        }

        val osEta = reading.etaMs?.takeIf { it in MIN_ETA_MS..MAX_ETA_MS }
        val sessionFullEta = ChargeTargetEstimator.etaToTargetMs(level, 100, activeSession, null)
        val livePhysicsFullEta = estimateFromLiveCurrent(reading, preferences, estimatedCapacityMah, targetPct = 100)

        val fullEta = osEta ?: sessionFullEta ?: livePhysicsFullEta
        val targetEta = if (level >= target) {
            0L
        } else {
            ChargeTargetEstimator.etaToTargetMs(level, target, activeSession, fullEta)
                ?: estimateFromLiveCurrent(reading, preferences, estimatedCapacityMah, targetPct = target)
        }

        return EtaBreakdown(
            fullEtaMs = fullEta,
            targetEtaMs = targetEta,
            targetLevel = target,
            fromSystemApi = osEta != null
        )
    }

    private fun estimateFromLiveCurrent(
        reading: Reading,
        preferences: Preferences,
        estimatedCapacityMah: Double?,
        targetPct: Int
    ): Long? {
        val level = reading.level ?: return null
        if (level >= targetPct) return 0L
        val currentMa = reading.displayCurrentMa(preferences.dualCellBattery)?.takeIf { it > 80.0 } ?: return null

        val inferredFromCounter = reading.displayChargeMah(preferences.dualCellBattery)
            ?.takeIf { it > 100.0 && level >= 5 }
            ?.let { it * 100.0 / level }
            ?.takeIf { it in 1200.0..15000.0 }

        val fullMah = preferences.designCapacityMah?.toDouble()
            ?: estimatedCapacityMah?.takeIf { it in 1200.0..15000.0 }
            ?: inferredFromCounter
            ?: return null

        val deltaPct = (targetPct - level).coerceAtLeast(1)
        val remainingMah = fullMah * (deltaPct / 100.0)
        // Li-Ion CC-CV taper slows charging above 80%
        val taperFactor = when {
            targetPct >= 98 && level < 80 -> 1.18
            targetPct >= 95 && level >= 80 -> 1.32
            else -> 1.05
        }
        val hours = (remainingMah / currentMa) * taperFactor
        val ms = (hours * 3_600_000.0).roundToLong()
        return ms.takeIf { it in MIN_ETA_MS..MAX_ETA_MS }
    }

    fun formatShort(ms: Long): String {
        if (ms <= 0L) return "0 min"
        if (ms < 60_000L) return "< 1 min"
        val totalMin = (ms + 30_000L) / 60_000L
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }
}

enum class RangeDirection { DISCHARGE, CHARGE }

data class BatteryRangeMatch(
    val fromPct: Int,
    val toPct: Int,
    val direction: RangeDirection,
    val startWall: Long,
    val endWall: Long,
    val durationMs: Long,
    val screenOnMs: Long,
    val screenOffMs: Long,
    val avgPowerW: Double?,
    val minTempC: Double?,
    val maxTempC: Double?,
    val sampleCount: Int
) {
    val deltaPct: Int get() = abs(fromPct - toPct)
    val ratePctPerHour: Double?
        get() = if (durationMs >= 10_000L) deltaPct * 3_600_000.0 / durationMs else null
    val minutesPer10Pct: Double?
        get() = if (deltaPct > 0 && durationMs >= 10_000L) (durationMs / 60_000.0) * 10.0 / deltaPct else null
}

data class AppRangeUsage(
    val packageName: String,
    val appLabel: String,
    val foregroundMs: Long,
    val shareRatio: Float,
    val isSystemBucket: Boolean = false
)

data class BatteryRangeReport(
    val fromPct: Int = 100,
    val toPct: Int = 90,
    val direction: RangeDirection = RangeDirection.DISCHARGE,
    val match: BatteryRangeMatch? = null,
    val projectedDurationMs: Long? = null,
    val projectionSource: String? = null,
    val recordedMinLevel: Int? = null,
    val recordedMaxLevel: Int? = null,
    val appUsages: List<AppRangeUsage> = emptyList(),
    val usageAccessGranted: Boolean = false,
    val loadingApps: Boolean = false
)

object BatteryRangeAnalyzer {
    private const val MAX_SEGMENT_GAP_MS = 6L * 3_600_000L

    /**
     * Scans [samples] (in any order) to find the most recent contiguous transition crossing
     * [fromPct] -> [toPct] in the matching plug state (unplugged when fromPct > toPct, plugged when fromPct < toPct).
     */
    fun findLatestMatch(
        samples: List<Sample>,
        fromPct: Int,
        toPct: Int,
        dualCell: Boolean = false
    ): BatteryRangeMatch? {
        if (fromPct !in 1..100 || toPct !in 1..100 || fromPct == toPct) return null
        val direction = if (fromPct > toPct) RangeDirection.DISCHARGE else RangeDirection.CHARGE
        val wantPlugged = direction == RangeDirection.CHARGE

        val ordered = samples
            .filter { it.level != null && it.level in 0..100 && it.plug != null }
            .sortedBy { it.wall }
        if (ordered.size < 2) return null

        // Split into plug-consistent segments without massive gaps
        val segments = mutableListOf<List<Sample>>()
        var current = mutableListOf<Sample>()
        for (s in ordered) {
            val isPlugged = s.plug != 0
            if (isPlugged != wantPlugged) {
                if (current.size >= 2) segments += current
                current = mutableListOf()
                continue
            }
            val prev = current.lastOrNull()
            if (prev != null && (s.wall < prev.wall || s.wall - prev.wall > MAX_SEGMENT_GAP_MS)) {
                if (current.size >= 2) segments += current
                current = mutableListOf()
            }
            current += s
        }
        if (current.size >= 2) segments += current

        // Search segments from newest to oldest for the latest valid transition
        for (segment in segments.asReversed()) {
            val match = scanSegmentForLatest(segment, fromPct, toPct, direction, dualCell)
            if (match != null) return match
        }
        return null
    }

    private fun scanSegmentForLatest(
        seg: List<Sample>,
        fromPct: Int,
        toPct: Int,
        direction: RangeDirection,
        dualCell: Boolean
    ): BatteryRangeMatch? {
        // Walk from oldest to newest and keep overwriting with the latest completed crossing
        var latest: BatteryRangeMatch? = null
        var startIdx: Int? = null
        var startWall: Long = 0L

        for (i in seg.indices) {
            val cur = seg[i]
            val curLvl = cur.level ?: continue
            val prev = if (i > 0) seg[i - 1] else null
            val prevLvl = prev?.level

            if (direction == RangeDirection.DISCHARGE) {
                // Capture latest crossing down through fromPct (or exact hit at fromPct)
                if (curLvl == fromPct) {
                    startIdx = i
                    startWall = cur.wall
                } else if (prev != null && prevLvl != null && prevLvl > fromPct && curLvl < fromPct) {
                    startIdx = i - 1
                    startWall = interpolateWall(prev.wall, prevLvl, cur.wall, curLvl, fromPct)
                }

                // Check completion crossing down to toPct
                if (startIdx != null && curLvl <= toPct) {
                    val endWall = if (curLvl == toPct) {
                        cur.wall
                    } else if (prev != null && prevLvl != null && prevLvl > toPct && curLvl < toPct) {
                        interpolateWall(prev.wall, prevLvl, cur.wall, curLvl, toPct)
                    } else {
                        cur.wall
                    }
                    if (endWall > startWall) {
                        latest = buildMatch(seg, startIdx, i, fromPct, toPct, direction, startWall, endWall, dualCell)
                    }
                    // Reset so only a fresh visit to fromPct starts a newer match
                    startIdx = null
                }
            } else {
                // CHARGE: capture latest crossing up through fromPct (or exact hit at fromPct)
                if (curLvl == fromPct) {
                    startIdx = i
                    startWall = cur.wall
                } else if (prev != null && prevLvl != null && prevLvl < fromPct && curLvl > fromPct) {
                    startIdx = i - 1
                    startWall = interpolateWall(prev.wall, prevLvl, cur.wall, curLvl, fromPct)
                }

                // Check completion crossing up to toPct
                if (startIdx != null && curLvl >= toPct) {
                    val endWall = if (curLvl == toPct) {
                        cur.wall
                    } else if (prev != null && prevLvl != null && prevLvl < toPct && curLvl > toPct) {
                        interpolateWall(prev.wall, prevLvl, cur.wall, curLvl, toPct)
                    } else {
                        cur.wall
                    }
                    if (endWall > startWall) {
                        latest = buildMatch(seg, startIdx, i, fromPct, toPct, direction, startWall, endWall, dualCell)
                    }
                    startIdx = null
                }
            }
        }
        return latest
    }

    private fun interpolateWall(t1: Long, l1: Int, t2: Long, l2: Int, target: Int): Long {
        if (l2 == l1 || t2 <= t1) return t2
        val frac = ((target - l1).toDouble() / (l2 - l1).toDouble()).coerceIn(0.0, 1.0)
        return t1 + ((t2 - t1) * frac).roundToLong()
    }

    private fun buildMatch(
        seg: List<Sample>,
        startIdx: Int,
        endIdx: Int,
        fromPct: Int,
        toPct: Int,
        direction: RangeDirection,
        startWall: Long,
        endWall: Long,
        dualCell: Boolean
    ): BatteryRangeMatch {
        val slice = seg.subList(startIdx, endIdx + 1)
        var screenOnMs = 0L
        var screenOffMs = 0L
        var powerSumW = 0.0
        var powerWeightMs = 0L
        val temps = mutableListOf<Double>()

        for (k in slice.indices) {
            slice[k].temperatureC?.let { temps += it }
            if (k == 0) continue
            val a = slice[k - 1]
            val b = slice[k]
            val overlapStart = maxOf(a.wall, startWall)
            val overlapEnd = minOf(b.wall, endWall)
            val dt = (overlapEnd - overlapStart).coerceAtLeast(0L)
            if (dt == 0L) continue
            if (a.screenOn) screenOnMs += dt else screenOffMs += dt
            val wa = a.reading().displayPowerW(dualCell)?.let(::abs)
            val wb = b.reading().displayPowerW(dualCell)?.let(::abs)
            if (wa != null && wb != null) {
                powerSumW += ((wa + wb) / 2.0) * dt
                powerWeightMs += dt
            }
        }

        val durationMs = (endWall - startWall).coerceAtLeast(1_000L)
        val trackedScreen = screenOnMs + screenOffMs
        if (trackedScreen < durationMs) {
            val remainder = durationMs - trackedScreen
            if (slice.firstOrNull()?.screenOn == true) screenOnMs += remainder else screenOffMs += remainder
        }

        return BatteryRangeMatch(
            fromPct = fromPct,
            toPct = toPct,
            direction = direction,
            startWall = startWall,
            endWall = endWall,
            durationMs = durationMs,
            screenOnMs = screenOnMs,
            screenOffMs = screenOffMs,
            avgPowerW = if (powerWeightMs > 0L) powerSumW / powerWeightMs else null,
            minTempC = temps.minOrNull(),
            maxTempC = temps.maxOrNull(),
            sampleCount = slice.size
        )
    }

    fun projectDurationMs(
        fromPct: Int,
        toPct: Int,
        reading: Reading?,
        sessions: List<Session>,
        days: List<Daily>?,
        dischargeCycle: DischargeCycle?,
        preferences: Preferences
    ): Pair<Long, String>? {
        val delta = abs(fromPct - toPct)
        if (delta == 0) return null
        return if (fromPct > toPct) {
            // Discharge projection
            val cycleRate = dischargeCycle?.combinedDrainRatePerHour()
            val todayRate = days?.firstOrNull()?.let { d ->
                val ms = d.onMs + d.offMs
                val loss = d.onLoss + d.offLoss
                if (ms >= 600_000L && loss > 0.1) loss * 3_600_000.0 / ms else null
            }
            val recentAvgRate = days?.take(7)?.let { list ->
                val ms = list.sumOf { it.onMs + it.offMs }
                val loss = list.sumOf { it.onLoss + it.offLoss }
                if (ms >= 900_000L && loss > 0.5) loss * 3_600_000.0 / ms else null
            }
            val rate = cycleRate ?: todayRate ?: recentAvgRate
            if (rate != null && rate > 0.1) {
                val ms = ((delta / rate) * 3_600_000.0).roundToLong()
                ms to "Estimated from your recent drain rate (${String.format(Locale.getDefault(), "%.1f", rate)}%/h)"
            } else null
        } else {
            // Charge projection
            val recentSessions = sessions.filter {
                val s = it.startLevel
                val e = it.endLevel
                s != null && e != null && (e - s) >= 5 && it.durationMs >= 180_000L
            }.take(5)
            if (recentSessions.isNotEmpty()) {
                val rates = recentSessions.map { s ->
                    ((s.endLevel!! - s.startLevel!!).toDouble() / (s.durationMs / 3_600_000.0))
                }
                val avgRate = rates.average()
                if (avgRate > 1.0) {
                    val ms = ((delta / avgRate) * 3_600_000.0).roundToLong()
                    return ms to "Estimated from recent charging speed (${String.format(Locale.getDefault(), "%.0f", avgRate)}%/h)"
                }
            }
            // Fallback to live charging current if currently plugged
            if (reading?.plugged == true) {
                val currentMa = reading.displayCurrentMa(preferences.dualCellBattery)?.takeIf { it > 100.0 }
                if (currentMa != null) {
                    val capMah = preferences.designCapacityMah?.toDouble() ?: return null
                    val hours = (capMah * delta / 100.0) / currentMa
                    val ms = (hours * 3_600_000.0).roundToLong()
                    return ms to "Estimated from current live charge rate (${String.format(Locale.getDefault(), "%.0f", currentMa)} mA)"
                }
            }
            null
        }
    }

    fun recordedLevelSpan(samples: List<Sample>): Pair<Int, Int>? {
        val levels = samples.mapNotNull { it.level?.takeIf { l -> l in 0..100 } }
        if (levels.isEmpty()) return null
        return levels.min() to levels.max()
    }
}

object AppRangeAttributionMath {
    /** Rank observed foreground time. Usage events cannot measure per-app battery energy. */
    fun attribute(
        foregroundByPackage: Map<String, Long>,
        labelResolver: (String) -> String,
        match: BatteryRangeMatch,
        maxApps: Int = 6
    ): List<AppRangeUsage> {
        val window = match.durationMs.coerceAtLeast(0L)
        val cleaned = foregroundByPackage.mapValues { it.value.coerceIn(0L, window) }
            .filterValues { it >= 3_000L }.entries.sortedByDescending { it.value }
        val total = cleaned.sumOf { it.value }.coerceAtLeast(1L)
        return cleaned.take(maxApps).map { (pkg, ms) ->
            AppRangeUsage(pkg, labelResolver(pkg), ms, (ms.toDouble() / total).toFloat())
        }
    }
}
