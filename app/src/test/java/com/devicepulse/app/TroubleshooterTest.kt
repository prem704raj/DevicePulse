package com.devicepulse.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TroubleshooterTest {

    private fun baseReading(
        level: Int = 55,
        plug: Int = 1,
        status: Int = 2,
        currentUa: Int = 2_000_000,
        voltageMv: Int = 4_100,
        tempC: Double = 32.0,
        thermal: Int = 0,
        cycleCount: Int? = 120,
        chargingPolicy: Int? = 1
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
        chargeUah = 2_500_000,
        health = 2,
        cycleCount = cycleCount,
        etaMs = null,
        screenOn = true,
        thermal = thermal,
        technology = "Li-poly",
        chargingPolicy = chargingPolicy
    )

    @Test
    fun chargingStateModeDistinguishesBypassAndOsCap() {
        val bypass = baseReading(plug = 1, status = 4, currentUa = 10_000, chargingPolicy = 1)
        assertEquals(ChargingStateMode.BYPASS_OR_HOLD, bypass.chargingStateMode())

        val osCap = baseReading(level = 80, plug = 1, status = 4, currentUa = 0, chargingPolicy = 4)
        assertEquals(ChargingStateMode.OS_CAP_HOLD, osCap.chargingStateMode())

        val normalCharge = baseReading(plug = 1, status = 2, currentUa = 3_000_000)
        assertEquals(ChargingStateMode.CHARGING, normalCharge.chargingStateMode())

        val unplugged = baseReading(plug = 0, status = 3, currentUa = -400_000)
        assertEquals(ChargingStateMode.DISCHARGING, unplugged.chargingStateMode())
    }

    @Test
    fun diagnosticPersistenceRoundTripsCleanly() {
        val map = mapOf(
            HardwareTestId.TOUCHSCREEN to HardwareTestOutcome(TestStatus.PASSED, 123456L, "60/60 cells | clean"),
            HardwareTestId.SPEAKERS to HardwareTestOutcome(TestStatus.ISSUE, 789012L, "Right channel muffled")
        )
        val encoded = DiagnosticPersistence.encode(map)
        val decoded = DiagnosticPersistence.decode(encoded)
        assertEquals(2, decoded.size)
        assertEquals(TestStatus.PASSED, decoded[HardwareTestId.TOUCHSCREEN]?.status)
        assertEquals("60/60 cells / clean", decoded[HardwareTestId.TOUCHSCREEN]?.summary)
        assertEquals(TestStatus.ISSUE, decoded[HardwareTestId.SPEAKERS]?.status)
    }

    @Test
    fun troubleshooterFlagsSlowChargingAndLowStorageWithoutFalseBypassAlarm() {
        val slow = baseReading(plug = 1, status = 2, currentUa = 500_000, voltageMv = 4_000) // 2.0 W
        val lowStorageHw = HardwareSnapshot(
            model = "TestPhone",
            manufacturer = "Acme",
            hardware = "qcom",
            androidRelease = "16",
            apiLevel = 36,
            securityPatch = "2026-11-05",
            soc = "Snapdragon",
            cpuCores = 8,
            ramAvailBytes = 3_000_000_000L,
            ramTotalBytes = 8_000_000_000L,
            storageAvailBytes = 5_000_000_000L,
            storageTotalBytes = 100_000_000_000L,
            widthPx = 1080,
            heightPx = 2400,
            densityDpi = 420,
            refreshRateHz = 120f,
            supportedRefreshRatesHz = listOf(60, 120),
            hdrSupported = "HDR10",
            uptimeMs = 10_000_000L,
            deepSleepMs = 50_000_000L
        )
        val checks = SymptomTroubleshooter.evaluateAll(
            reading = slow,
            hardware = lowStorageHw,
            today = null,
            dischargeCycle = null,
            liveMeter = null,
            sessions = emptyList(),
            preferences = Preferences()
        )
        assertEquals(SymptomSeverity.ATTENTION, checks.first { it.id == "slow_charging" }.severity)
        assertEquals(SymptomSeverity.ISSUE, checks.first { it.id == "lag_storage" }.severity)

        val bypass = baseReading(plug = 1, status = 4, currentUa = 0, chargingPolicy = 1)
        val bypassChecks = SymptomTroubleshooter.evaluateAll(
            reading = bypass,
            hardware = lowStorageHw,
            today = null,
            dischargeCycle = null,
            liveMeter = null,
            sessions = emptyList(),
            preferences = Preferences()
        )
        assertEquals(SymptomSeverity.NEEDS_DATA, bypassChecks.first { it.id == "slow_charging" }.severity)
    }

    @Test
    fun diagnosticCertificateIncludesDeviceBatteryAndSelfTests() {
        val r = baseReading(cycleCount = 412)
        val checks = SymptomTroubleshooter.evaluateAll(r, null, null, null, null, emptyList(), Preferences(siliconCarbonBattery = true))
        val outcomes = mapOf(HardwareTestId.TOUCHSCREEN to HardwareTestOutcome(TestStatus.PASSED, 1000L, "60/60 cells"))
        val report = DiagnosticCertificate.buildReport(
            hw = null,
            reading = r,
            capacity = CapacityResult(null, 1, null, 40),
            bestCharger = null,
            symptoms = checks,
            outcomes = outcomes,
            preferences = Preferences(siliconCarbonBattery = true),
            generatedAtWall = 1_700_000_000_000L
        )
        assertTrue(report.contains("CHARGE MONITOR SELF-TEST REPORT"))
        assertTrue(report.contains("412 (OS reported; cycle count alone does not determine condition)"))
        assertTrue(report.contains("Silicon-Carbon (Si-C)"))
        assertTrue(report.contains("[PASSED] Touchscreen & Multi-Touch"))
    }
}
