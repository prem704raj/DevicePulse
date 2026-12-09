package com.devicepulse.app

data class CapacityResult(
    val mah: Double?,
    val eligibleSessions: Int,
    val spread: Double?,
    val minGainPercent: Int = 40
) {
    val consistent: Boolean get() = mah != null
    val progressText: String get() = when {
        mah != null -> "$eligibleSessions qualifying sessions"
        eligibleSessions >= 3 -> "Readings disagree; more consistent sessions needed"
        else -> "${3 - eligibleSessions} more qualifying sessions needed"
    }
}

/**
 * Endpoint charge-counter estimate, not a laboratory measurement. Require multiple
 * completed, uninterrupted, large-SOC sessions with plausible, consistent results.
 */
data class CapacityPoint(
    val wall: Long,
    val mah: Double,
    val gainPercent: Int
)

object CapacityEstimator {
    fun exclusionReason(s: Session, partialMode: Boolean = false, dualCell: Boolean = false): String? {
        val minGain = if (partialMode) 20 else 40
        if (s.endReason == null) return "Still charging. This reading can be checked after unplugging."
        if (s.endReason != "Unplugged") return "Recording ended before a complete unplug event (${s.endReason})."
        if (s.durationMs < 600_000) return "Less than 10 minutes of charging was recorded."
        if (s.maxTemp == null || s.minTemp == null || (s.tempMs ?: 0).toDouble() / s.durationMs < .8) return "Not enough battery temperature data was recorded."
        if (s.maxTemp !in 10.0..45.0 || s.minTemp < 10.0) return "Temperature was outside the 10–45°C range used for capacity estimates."
        if ((s.counterMs ?: 0).toDouble() / s.durationMs < .8 || s.counterAnomalies != 0) return "Charge-counter readings were missing or inconsistent."
        val start = s.startLevel ?: return "Starting battery percentage is missing."
        val end = s.endLevel ?: return "Ending battery percentage is missing."
        val gain = end - start
        if (gain < minGain) return "Battery gained less than $minGain percentage points."
        val a = s.startCharge ?: return "This phone did not provide a starting charge-counter reading."
        val b = s.endCharge ?: return "This phone did not provide an ending charge-counter reading."
        val scale = Measurements.chargeMultiplier(dualCell).toDouble()
        val added = (b.toLong() - a) / 1000.0 * scale
        if (added <= 0 || added * 100 / gain !in 500.0..30_000.0 * scale) return "The calculated capacity is outside the range accepted by the estimator."
        return null
    }
    private fun extractCandidate(s: Session, minGain: Int, scale: Double, maxPlausible: Double): Double? {
        if (exclusionReason(s, partialMode = minGain == 20, dualCell = scale > 1.0) != null) return null
        val added = (s.endCharge!!.toLong() - s.startCharge!!) / 1000.0 * scale
        return (added * 100 / (s.endLevel!! - s.startLevel!!)).takeIf { it in 500.0..maxPlausible }
    }

    fun history(
        sessions: List<Session>,
        partialMode: Boolean = false,
        dualCell: Boolean = false
    ): List<CapacityPoint> {
        val minGain = if (partialMode) 20 else 40
        val scale = Measurements.chargeMultiplier(dualCell).toDouble()
        val maxPlausible = 30_000.0 * scale
        return sessions.mapNotNull { s ->
            val mah = extractCandidate(s, minGain, scale, maxPlausible) ?: return@mapNotNull null
            val gain = (s.endLevel ?: 0) - (s.startLevel ?: 0)
            CapacityPoint(s.endWall, mah, gain)
        }.take(20).sortedBy { it.wall }
    }

    fun estimate(
        sessions: List<Session>,
        partialMode: Boolean = false,
        dualCell: Boolean = false
    ): CapacityResult {
        val minGain = if (partialMode) 20 else 40
        val scale = Measurements.chargeMultiplier(dualCell).toDouble()
        val maxPlausible = 30_000.0 * scale
        val candidates = sessions.mapNotNull { s ->
            extractCandidate(s, minGain, scale, maxPlausible)
        }.take(10).sorted()
        if (candidates.size < 3) return CapacityResult(null, candidates.size, null, minGain)
        val n = candidates.size
        val median = if (n % 2 == 0) (candidates[n / 2 - 1] + candidates[n / 2]) / 2 else candidates[n / 2]
        val spread = (candidates.last() - candidates.first()) / median
        return CapacityResult(median.takeIf { spread <= .15 }, n, spread, minGain)
    }
}
