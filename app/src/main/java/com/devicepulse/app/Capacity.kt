package com.devicepulse.app

data class CapacityResult(
    val mah: Double?,
    val eligibleSessions: Int,
    val spread: Double?,
    val minGainPercent: Int = 40
) {
    val consistent: Boolean get() = mah != null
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
    private fun extractCandidate(s: Session, minGain: Int, scale: Double, maxPlausible: Double): Double? {
        if (s.endReason != "Unplugged" || s.durationMs < 600_000 || s.maxTemp == null || s.maxTemp !in 10.0..45.0) return null
        if (s.minTemp?.let { it >= 10.0 } != true || (s.tempMs ?: 0).toDouble() / s.durationMs < .8 ||
            (s.counterMs ?: 0).toDouble() / s.durationMs < .8 || s.counterAnomalies != 0) return null
        val startLevel = s.startLevel ?: return null
        val endLevel = s.endLevel ?: return null
        val gain = endLevel - startLevel
        if (gain < minGain) return null
        val startCharge = s.startCharge ?: return null
        val endCharge = s.endCharge ?: return null
        val added = (endCharge.toLong() - startCharge) / 1000.0 * scale
        if (added <= 0) return null
        return (added * 100 / gain).takeIf { it in 500.0..maxPlausible }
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
