package com.devicepulse.app

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class EverydayBatteryTest {
    private val window = NightWindow(1_700_000_000_000L, 1_700_000_000_000L + 9 * 3_600_000L)
    private fun night() = (0..540).map { n -> Sample(
        id = n.toLong(), wall = window.start + n * 60_000L, elapsed = n * 60_000L, boot = 1,
        level = 90 - n / 60, plug = 0, currentUa = -100_000, voltageMv = 4000,
        temperatureC = 28.0, chargeUah = null, screenOn = false, runId = "night", sessionId = null
    ) }
    @Test fun fullNightReportsObservedDropAndScreenOffTime() {
        val report = EverydayBatteryMath.night(night(), window)
        assertEquals(100, report.coverage)
        assertEquals(9.0, report.usedPercent, 0.001)
        assertEquals(9 * 3_600_000L, report.screenOffMs)
        assertTrue(report.fullUnplugged)
    }
    @Test fun missingRecordingAndChargingAreNotFullNightReports() {
        val missing = EverydayBatteryMath.night(night().drop(240), window)
        assertTrue(missing.coverage < 80)
        assertFalse(missing.fullUnplugged)
        val charged = EverydayBatteryMath.night(night().mapIndexed { i, s -> if (i in 200..300) s.copy(plug = 1) else s }, window)
        assertTrue(charged.chargedMs > 0)
        assertFalse(charged.fullUnplugged)
    }
    @Test fun runChangesAndPercentageCorrectionsDoNotInventDrain() {
        val reset = EverydayBatteryMath.night(night().mapIndexed { i, s -> if (i % 2 == 0) s.copy(runId = "other") else s }, window)
        assertEquals(0, reset.coverage)
        val data = night().toMutableList(); data[data.lastIndex] = data.last().copy(level = 83)
        val corrected = EverydayBatteryMath.night(data, window)
        assertTrue(corrected.corrected)
        assertEquals(7.0, corrected.usedPercent, 0.001)
        assertFalse(corrected.fullUnplugged)
    }
    @Test fun localNightHandlesDstAndWaitsForCompletedNight() {
        val spring = EverydayBatteryMath.lastNight(Instant.parse("2026-03-08T15:00:00Z").toEpochMilli(), ZoneId.of("America/New_York"))
        assertEquals(8 * 3_600_000L, spring.end - spring.start)
        val autumn = EverydayBatteryMath.lastNight(Instant.parse("2026-11-01T15:00:00Z").toEpochMilli(), ZoneId.of("America/New_York"))
        assertEquals(10 * 3_600_000L, autumn.end - autumn.start)
        val early = EverydayBatteryMath.lastNight(Instant.parse("2026-12-09T06:00:00Z").toEpochMilli(), ZoneId.of("UTC"))
        assertEquals(Instant.parse("2026-12-08T07:00:00Z").toEpochMilli(), early.end)
    }
    @Test fun timeLeftNeedsCoverageLossAndPlausibleOutput() {
        assertNull(EverydayBatteryMath.timeLeft(80, 10 * 60_000L, 5.0))
        assertNull(EverydayBatteryMath.timeLeft(80, 2 * 3_600_000L, 0.0))
        assertNull(EverydayBatteryMath.timeLeft(0, 2 * 3_600_000L, 5.0))
        assertNull(EverydayBatteryMath.timeLeft(80, 2 * 3_600_000L, Double.NaN))
        assertEquals(8 * 3_600_000L, EverydayBatteryMath.timeLeft(80, 2 * 3_600_000L, 20.0))
    }
    private fun charge(id: Long, reason: String, end: Long) = Session(id, end - 3_600_000, end, 40, 80, 1,
        durationMs = 3_600_000, endReason = reason, startCharge = null, endCharge = null)
    @Test fun chargeRecapIgnoresInterruptedActiveAndStaleSessions() {
        val now = window.end
        val completed = charge(1, "Unplugged", now - 60_000)
        assertEquals(completed, EverydayBatteryMath.latestCharge(listOf(completed, charge(2, "Interrupted", now)), now))
        assertNull(EverydayBatteryMath.latestCharge(listOf(charge(3, "Unplugged", now - 8 * 86_400_000L)), now))
        assertNull(EverydayBatteryMath.latestCharge(listOf(completed.copy(endLevel = 39)), now))
    }
}
