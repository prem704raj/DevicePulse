package com.devicepulse.app

import org.junit.Assert.*
import org.junit.Test

class HardeningRegressionTest {
    private fun reading(n: Int = 0, current: Int? = 4_000_000) = Reading(
        wall = 1_700_000_000_000L + n * 1000, elapsed = 1000L + n * 1000, boot = 1,
        level = 40, plug = 1, status = 2, currentUa = current, voltageMv = 4000,
        temperatureC = 30.0, chargeUah = 2_000_000, health = 2, cycleCount = null,
        etaMs = null, screenOn = true, thermal = null, technology = "Li-ion")

    @Test fun benchmarkRejectsSparseDischargingAndDiscontinuousData() {
        val good = (0..15).map { reading(it) }
        assertNotNull(CableTestMath.summarize(good, false))
        assertNull(CableTestMath.summarize(listOf(reading()), false))
        assertNull(CableTestMath.summarize(good.map { it.copy(currentUa = -4_000_000) }, false))
        assertNull(CableTestMath.summarize(good.mapIndexed { i, r -> if (i < 5) r.copy(currentUa = null) else r }, false))
        assertNull(CableTestMath.summarize(good.mapIndexed { i, r -> if (i > 8) r.copy(elapsed = r.elapsed + 30_000) else r }, false))
    }

    @Test fun alarmStopsForQuietHoursDisabledTargetAndUnplugging() {
        val alarm = ActiveAlarm("Target", "", 80)
        val p = Preferences(chargeAlert = true)
        assertTrue(AlarmPlaybackPolicy.shouldContinue(alarm, p, true, 600))
        assertFalse(AlarmPlaybackPolicy.shouldContinue(alarm, p.copy(audibleChargeAlarm = false), true, 600))
        assertFalse(AlarmPlaybackPolicy.shouldContinue(alarm, p.copy(chargeAlert = false), true, 600))
        assertFalse(AlarmPlaybackPolicy.shouldContinue(alarm, p, false, 600))
        assertFalse(AlarmPlaybackPolicy.shouldContinue(alarm, p.copy(quietHoursEnabled = true), true, 0))
        assertFalse(AlarmPlaybackPolicy.shouldContinue(alarm.copy(type = Alert.FULL), p, true, 600))
    }

    @Test fun samplingPreservesGapsEvenWhenGapBoundaryIsNotAnExtreme() {
        val samples = (0..399).map { n ->
            Sample(id = n.toLong(), wall = 1_700_000_000_000L + n * 1000, elapsed = n * 1000L,
                boot = 1, level = 40, plug = 1, currentUa = 1_000_000, voltageMv = 4000,
                temperatureC = 30.0, chargeUah = 1_000_000, screenOn = true, runId = if (n < 201) "a" else "b", sessionId = 1)
        }
        val down = ChartSampler.downsample(samples, { if (it.id % 2 == 0L) 1.0 else 2.0 }, 20)
        assertTrue(down.drop(1).any { !it.continuous })
        val missing = ChartSampler.downsample(samples.take(3), { if (it.id == 1L) null else 1.0 })
        assertFalse(missing.last().continuous)
    }

    @Test fun testRecordRetainsMeasurementConditions() {
        val samples = (0..15).map { reading(it) }
        val result = CableTestMath.summarize(samples, false)!!
        val record = CableTestRecord.from(result, samples, Preferences(currentUnitMode = "mA"))
        assertEquals(15_000L, record.durationMs)
        assertEquals(40, record.startLevel)
        assertEquals("mA", record.currentUnitMode)
        assertEquals(result, record.result())
    }

    @Test fun lowPowerAtFullChargeDoesNotDiagnoseACableFault() {
        val check = SymptomTroubleshooter.evaluateAll(reading().copy(level = 100, currentUa = 500_000),
            null, null, null, null, emptyList(), Preferences()).first { it.id == "slow_charging" }
        assertEquals(SymptomSeverity.GOOD, check.severity)
        assertTrue(check.findings.any { it.contains("not evidence") })
    }

    @Test fun aFreshInstallDoesNotRingAtChargeThresholdBeforeOptIn() {
        assertFalse(Preferences().chargeAlert)
        assertFalse(AlertGate().evaluate(reading().copy(level = 100), Preferences()).contains(Alert.CHARGE))
    }

    @Test fun persistentLowMicroampReadingsNeverAutoScale() {
        var observation = CurrentScaleObservation()
        repeat(20) { observation = observation.observe(5000, 1, 2, 50) }
        assertEquals(5000, CurrentCalibration.normalizeToUa(5000, 1, 2, observation = observation))
        assertEquals(5_000_000, CurrentCalibration.normalizeToUa(5000, 1, 2, unitMode = "mA", observation = observation))
    }

    @Test fun inconsistentCapacityProgressNeverRequestsNegativeSessions() {
        assertTrue(CapacityResult(null, 10, 0.5).progressText.contains("disagree"))
        assertTrue(CapacityResult(null, 1, null).progressText.contains("2 more"))
    }
}
