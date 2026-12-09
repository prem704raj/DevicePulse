package com.devicepulse.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryRangeAnalyticsTest {

    private fun reading(
        level: Int = 50,
        plug: Int = 1,
        status: Int = 2,
        currentUa: Int? = 3_000_000,
        voltageMv: Int? = 4_200,
        tempC: Double? = 32.0,
        etaMs: Long? = null
    ) = Reading(
        wall = 1_700_000_000_000L,
        elapsed = 100_000L,
        boot = 1,
        level = level,
        plug = plug,
        status = status,
        currentUa = currentUa,
        voltageMv = voltageMv,
        temperatureC = tempC,
        chargeUah = null,
        health = 2,
        cycleCount = null,
        etaMs = etaMs,
        screenOn = true,
        thermal = 0,
        technology = "Li-ion"
    )

    private fun sample(
        wall: Long,
        level: Int,
        plug: Int,
        screenOn: Boolean = true,
        currentUa: Int? = -500_000,
        voltageMv: Int? = 4_000,
        tempC: Double? = 33.0
    ) = Sample(
        wall = wall,
        elapsed = wall,
        boot = 1,
        level = level,
        plug = plug,
        currentUa = currentUa,
        voltageMv = voltageMv,
        temperatureC = tempC,
        chargeUah = null,
        screenOn = screenOn,
        runId = "run-1",
        sessionId = null,
        status = if (plug == 0) 3 else 2
    )

    @Test
    fun chargingVerdictClassifiesFastNormalSlowAndOverheat() {
        val prefs = Preferences(heatLimit = 42)
        val superFast = ChargingVerdictEngine.evaluate(reading(currentUa = 7_000_000, voltageMv = 4_300), prefs)
        assertEquals(ChargingVerdictTier.SUPER_FAST, superFast.tier)

        val fast = ChargingVerdictEngine.evaluate(reading(currentUa = 4_200_000, voltageMv = 4_300), prefs)
        assertEquals(ChargingVerdictTier.FAST, fast.tier)

        val normal = ChargingVerdictEngine.evaluate(reading(currentUa = 2_500_000, voltageMv = 4_000), prefs)
        assertEquals(ChargingVerdictTier.NORMAL, normal.tier)

        val slow = ChargingVerdictEngine.evaluate(reading(currentUa = 900_000, voltageMv = 4_000), prefs)
        assertEquals(ChargingVerdictTier.SLOW, slow.tier)

        val hot = ChargingVerdictEngine.evaluate(reading(tempC = 44.5), prefs)
        assertEquals(ChargingVerdictTier.OVERHEAT, hot.tier)
    }

    @Test
    fun hybridEtaUsesOsEtaAndFallsBackToLiveCurrentWhenMissing() {
        val prefs = Preferences(designCapacityMah = 5000, chargeLimit = 80, chargeAlert = true)

        val withOs = HybridEtaEstimator.estimate(
            reading = reading(level = 50, etaMs = 42 * 60_000L),
            preferences = prefs,
            activeSession = null
        )
        assertEquals(42 * 60_000L, withOs.fullEtaMs)
        assertTrue(withOs.fromSystemApi)
        assertEquals("42 min", HybridEtaEstimator.formatShort(withOs.fullEtaMs!!))

        val withoutOs = HybridEtaEstimator.estimate(
            reading = reading(level = 50, currentUa = 2_500_000, etaMs = null),
            preferences = prefs,
            activeSession = null
        )
        assertNotNull(withoutOs.fullEtaMs)
        assertNotNull(withoutOs.targetEtaMs)
        assertTrue(withoutOs.targetEtaMs!! < withoutOs.fullEtaMs!!)
    }

    @Test
    fun rangeAnalyzerMeasuresExactDischargeWindowWithInterpolation() {
        val t0 = 1_700_000_000_000L
        val samples = listOf(
            sample(t0 + 0 * 60_000L, level = 100, plug = 0, screenOn = true),
            sample(t0 + 20 * 60_000L, level = 95, plug = 0, screenOn = true),
            sample(t0 + 40 * 60_000L, level = 91, plug = 0, screenOn = false),
            // jumps from 91 -> 89 in 20 minutes => crosses 90% at +50m
            sample(t0 + 60 * 60_000L, level = 89, plug = 0, screenOn = false),
            sample(t0 + 90 * 60_000L, level = 84, plug = 0, screenOn = true)
        )

        val match = BatteryRangeAnalyzer.findLatestMatch(samples, fromPct = 100, toPct = 90)
        assertNotNull(match)
        assertEquals(RangeDirection.DISCHARGE, match!!.direction)
        assertEquals(50 * 60_000L, match.durationMs)
        assertEquals(10, match.deltaPct)
        assertTrue(match.screenOnMs > 0L)
        assertTrue(match.screenOffMs > 0L)
    }

    @Test
    fun rangeAnalyzerMeasuresCustomChargeRange43To57And1To49() {
        val t0 = 1_700_000_000_000L
        val samples = listOf(
            sample(t0 + 0 * 60_000L, level = 1, plug = 1, currentUa = 3_500_000),
            sample(t0 + 18 * 60_000L, level = 43, plug = 1, currentUa = 3_500_000),
            sample(t0 + 24 * 60_000L, level = 49, plug = 1, currentUa = 3_500_000),
            sample(t0 + 32 * 60_000L, level = 57, plug = 1, currentUa = 3_500_000)
        )

        val charge43to57 = BatteryRangeAnalyzer.findLatestMatch(samples, fromPct = 43, toPct = 57)
        assertNotNull(charge43to57)
        assertEquals(RangeDirection.CHARGE, charge43to57!!.direction)
        assertEquals(14 * 60_000L, charge43to57.durationMs)

        val charge1to49 = BatteryRangeAnalyzer.findLatestMatch(samples, fromPct = 1, toPct = 49)
        assertNotNull(charge1to49)
        assertEquals(24 * 60_000L, charge1to49!!.durationMs)

        // Reverse direction (unplugged drain) should return null because plug == 1
        assertNull(BatteryRangeAnalyzer.findLatestMatch(samples, fromPct = 57, toPct = 43))
    }

    @Test
    fun appRangeRanksObservedForegroundTime() {
        val match = BatteryRangeMatch(
            fromPct = 100,
            toPct = 90,
            direction = RangeDirection.DISCHARGE,
            startWall = 1_000L,
            endWall = 1_000L + 60 * 60_000L,
            durationMs = 60 * 60_000L,
            screenOnMs = 60 * 60_000L,
            screenOffMs = 0L,
            avgPowerW = 4.2,
            minTempC = 32.0,
            maxTempC = 36.0,
            sampleCount = 10
        )

        val ranked = AppRangeAttributionMath.attribute(
            foregroundByPackage = mapOf(
                "com.google.android.youtube" to 40 * 60_000L,
                "com.instagram.android" to 20 * 60_000L
            ),
            labelResolver = { pkg -> if (pkg.contains("youtube")) "YouTube" else "Instagram" },
            match = match
        )
        assertEquals(2, ranked.size)
        assertEquals("YouTube", ranked[0].appLabel)
        assertEquals(40 * 60_000L, ranked[0].foregroundMs)
        assertEquals(20 * 60_000L, ranked[1].foregroundMs)
    }
}
