package com.devicepulse.app

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class SixBatteryFeaturesTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z").toEpochMilli()
    private fun session(n: Int = 0) = Session(startWall = now - (n + 2) * 3_600_000L, endWall = now - (n + 1) * 3_600_000L,
        startLevel = 30, endLevel = 80, plug = 1, durationMs = 3_600_000, maxTemp = 35.0, minTemp = 25.0,
        endReason = "Unplugged", startCharge = 1_000_000, endCharge = 3_000_000, counterMs = 3_600_000, tempMs = 3_600_000)
    private fun reading(minute: Int, level: Int = 90 - minute / 15) = Reading(wall = now + minute * 60_000L,
        elapsed = minute * 60_000L, boot = 1, level = level, plug = 0, status = 3,
        currentUa = -100_000, voltageMv = 4000, temperatureC = 25.0, chargeUah = null,
        health = null, cycleCount = null, etaMs = null, screenOn = false, thermal = null, technology = null)
    private fun baseline() = (1..3).map { Daily(DailyMath.day(now) - it, offMs = 3 * 3_600_000L, offLoss = 1.5) }
    @Test fun weeklyUsesOnlyCompleteRecordedChargesAndDeduplicates() {
        val a = session().copy(durationMs = 20 * 60_000L)
        val b = session(1).copy(durationMs = 40 * 60_000L)
        val facts = BatteryFeatureMath.weekly(listOf(a, a.copy(id = 99), b, session(2).copy(endReason = "Interrupted"), session(200)), listOf(Daily(DailyMath.day(now), sampleCount = 1)), now, ZoneId.of("UTC"))
        assertEquals(2, facts.count); assertEquals(30 * 60_000L, facts.averageMs); assertEquals(1, facts.daysRecorded)
        assertNull(BatteryFeatureMath.weekly(emptyList(), emptyList(), now).averageMs)
    }
    @Test fun finishClockHandlesTomorrowAndUnavailableEstimates() {
        val late = Instant.parse("2026-12-09T23:30:00Z").toEpochMilli()
        assertEquals("Ready around tomorrow 01:30", BatteryFeatureMath.finishTime(late, 2 * 3_600_000, true, true, ZoneId.of("UTC")))
        assertNull(BatteryFeatureMath.finishTime(now, 0, true, true))
        assertNull(BatteryFeatureMath.finishTime(now, 600_000, false, true))
        assertNull(BatteryFeatureMath.finishTime(now, null, true, true))
    }
    @Test fun healthReasonsAgreeWithCandidateEligibility() {
        assertNull(CapacityEstimator.exclusionReason(session()))
        assertNotNull(CapacityEstimator.estimate(listOf(session(), session(1), session(2))).mah)
        val short = session().copy(endLevel = 40)
        assertTrue(CapacityEstimator.exclusionReason(short)!!.contains("less than 40"))
        assertTrue(CapacityEstimator.history(listOf(short)).isEmpty())
        assertTrue(CapacityEstimator.exclusionReason(session().copy(startCharge = null))!!.contains("counter"))
        assertTrue(CapacityEstimator.exclusionReason(session().copy(endReason = "Interrupted"))!!.contains("Recording ended"))
    }
    @Test fun idleWarningRequiresLearnedBaselineAndSustainedIdleLoss() {
        val watch = IdleDrainWatch()
        assertNull(watch.evaluate(reading(0), baseline(), true))
        var warning: DrainWarning? = null
        for (n in 1..60) warning = watch.evaluate(reading(n), baseline(), true)
        assertNotNull(warning); assertEquals(0.5, warning!!.usual, 0.001)
        val learning = IdleDrainWatch()
        for (n in 0..60) assertNull(learning.evaluate(reading(n), baseline().take(1), true))
    }
    @Test fun gapsScreenActivityAndRecalibrationResetIdleWindow() {
        val watch = IdleDrainWatch()
        for (n in 0..54) watch.evaluate(reading(n), baseline(), true)
        assertNull(watch.evaluate(reading(70), baseline(), true))
        assertNull(watch.evaluate(reading(71).copy(screenOn = true), baseline(), true))
        for (n in 72..126) watch.evaluate(reading(n), baseline(), true)
        assertNull(watch.evaluate(reading(127, 99), baseline(), true))
    }
    @Test fun drainWarningsRespectOptInQuietHoursAndPersistentCooldown() {
        val p = Preferences(unusualDrainAlert = true, quietHoursEnabled = true)
        assertTrue(BatteryFeatureMath.drainAlertDue(now, 0, p, 12 * 60))
        assertFalse(BatteryFeatureMath.drainAlertDue(now, now - 3_600_000, p, 12 * 60))
        assertFalse(BatteryFeatureMath.drainAlertDue(now, 0, p, 0))
        assertFalse(BatteryFeatureMath.drainAlertDue(now, 0, p.copy(unusualDrainAlert = false), 12 * 60))
    }
}
