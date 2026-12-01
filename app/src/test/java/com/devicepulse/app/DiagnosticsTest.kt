package com.devicepulse.app

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class DiagnosticsTest {
    private val zone = ZoneId.of("UTC")

    @Test fun csvProtectsFormulasAndEscapesQuotesWithoutChangingNumericSign() {
        assertEquals("\"a,\"\"b\"\"\"", ExportEncoding.csv("a,\"b\""))
        assertEquals("\"'=SUM(A1)\"", ExportEncoding.csv("=SUM(A1)"))
        assertEquals("\"-5\"", ExportEncoding.csv(-5))
        assertEquals("", ExportEncoding.csv(null))
        assertEquals("\"a StartQuote b\"", ExportEncoding.csv("a StartQuote b"))
    }

    @Test fun jsonPreservesNullNumericValuesAndControlCharacters() {
        assertEquals("null", ExportEncoding.json(null))
        assertEquals("null", ExportEncoding.json(Double.NaN))
        assertEquals("-3.5", ExportEncoding.json(-3.5))
        assertEquals("\"a\\n\\\"b\\\\c\"", ExportEncoding.json("a\n\"b\\c"))
    }

    private fun r(
        t: Long,
        plug: Int = 0,
        screen: Boolean = false,
        current: Int = -1_000_000,
        uptime: Long? = t,
        level: Int = 50
    ) = Reading(t, t, 1, level, plug, if (plug == 0) 3 else 2, current, 4000, 30.0, 1_000_000, 2, null, null, screen, null, null, uptimeMs = uptime)

    @Test fun currentConflictsAreWithheldAndScreenTransitionsExcludeDrain() {
        val a = r(1000, current = 1_000_000)
        assertEquals(4.0, a.powerW!!, 1e-9)
        assertTrue(a.inconsistentCurrent)
        assertNull(a.usablePowerW)
        val d = DailyMath.interval(r(1000), r(16_000), zone, screenTransition = true).single()
        assertEquals(15_000L, d.unpluggedMs)
        assertEquals(0L, d.offMs)
        assertEquals(15_000L, d.drainPowerMs)
        assertEquals(0L, DailyMath.interval(a, r(16_000), zone).single().drainPowerMs)
        assertEquals(10_000L, Measurements.gapLimit(1, 5))
        assertEquals(60_000L, Measurements.gapLimit(0, 5))
        assertTrue(Measurements.clockChanged(r(1000), r(2000).copy(wall = 100_000)))
    }

    @Test fun deepSleepTracksElapsedMinusUptimeWhileScreenOffOnly() {
        val a = r(1000, plug = 0, screen = false, uptime = 1000L)
        val b = r(121_000, plug = 0, screen = false, uptime = 31_000L)
        val d = DailyMath.interval(a, b, zone).single()
        assertEquals(120_000L, d.deepSleepTrackedMs)
        assertEquals(90_000L, d.deepSleepMs)
        assertEquals(75.0, d.deepSleepPercent()!!, 1e-6)

        val screenOnDay = DailyMath.interval(r(1000, screen = true, uptime = 1000L), r(121_000, screen = true, uptime = 31_000L), zone).single()
        assertEquals(0L, screenOnDay.deepSleepTrackedMs)
        assertNull(screenOnDay.deepSleepPercent())
    }

    @Test fun lowBatteryAlertTriggersAndRearmsWithHysteresis() {
        val gate = AlertGate()
        val p = Preferences(chargeAlert = false, heatAlert = false, lowBatteryAlert = true, lowBatteryLimit = 20)
        assertTrue(gate.evaluate(r(1000, plug = 0, level = 21), p).isEmpty())
        assertEquals(listOf(Alert.LOW_BATTERY), gate.evaluate(r(2000, plug = 0, level = 20), p))
        assertTrue(gate.evaluate(r(3000, plug = 0, level = 18), p).isEmpty())
        assertTrue(gate.evaluate(r(4000, plug = 0, level = 22), p).isEmpty())
        assertTrue(gate.evaluate(r(5000, plug = 0, level = 23), p).isEmpty())
        assertEquals(listOf(Alert.LOW_BATTERY), gate.evaluate(r(6000, plug = 0, level = 20), p))
    }

    @Test fun flexibleBenchmarkAndSessionQualityWorkForRealWorldCharges() {
        val profile = ChargerProfile(1, "45W PD", "USB-C")
        val s = Session(
            id = 10,
            startWall = 0,
            endWall = 1_200_000,
            startLevel = 42,
            endLevel = 78,
            plug = 1,
            durationMs = 1_200_000,
            peakW = 28.0,
            maxTemp = 36.0,
            energyWh = 6.0,
            powerMs = 1_200_000,
            endReason = "Unplugged",
            startCharge = 1_000_000,
            endCharge = 2_500_000,
            profileId = 1,
            counterMs = 1_200_000,
            tempMs = 1_200_000,
            counterAnomalies = 0,
            minTemp = 30.0
        )
        assertTrue(SessionQuality.score(s) >= 90)
        assertTrue(Comparisons.compare(listOf(profile), listOf(s), 1).single().medianW == null)
        val flex = Comparisons.benchmark(listOf(profile), listOf(s), 1, strictStandard = false).single()
        assertEquals(18.0, flex.medianW!!, 1e-6)
        assertEquals(28.0, flex.peakW!!, 1e-6)
    }

    @Test fun chartSamplerPreservesExtremesWhileCappingPoints() {
        val samples = (0 until 500).map { i ->
            Sample(
                id = i.toLong() + 1,
                wall = 1000L + i * 1000L,
                elapsed = 1000L + i * 1000L,
                boot = 1,
                level = if (i == 250) 99 else i % 50,
                plug = 0,
                currentUa = -500_000,
                voltageMv = 4000,
                temperatureC = 30.0,
                chargeUah = 2_000_000,
                screenOn = false,
                runId = "run",
                sessionId = null
            )
        }
        val downsampled = ChartSampler.downsample(samples, { it.level?.toDouble() }, maxPoints = 80)
        assertTrue(downsampled.size <= 80)
        assertTrue(downsampled.any { it.value == 99.0 })
        assertTrue(downsampled.any { it.value == 0.0 })
        assertEquals(0, ChartSampler.nearestIndex(downsampled, downsampled.first().wall, (downsampled.last().wall - downsampled.first().wall).coerceAtLeast(1L), 0f))
        assertEquals(downsampled.lastIndex, ChartSampler.nearestIndex(downsampled, downsampled.first().wall, (downsampled.last().wall - downsampled.first().wall).coerceAtLeast(1L), 1f))
    }

    @Test fun screenOffChargingAndSinceLastChargeCycleAreTracked() {
        val off1 = r(1000, plug = 1, screen = false, current = 4_000_000, level = 20)
        val off2 = r(61_000, plug = 1, screen = false, current = 4_000_000, level = 25)
        val on1 = r(121_000, plug = 1, screen = true, current = 2_000_000, level = 28)
        val on2 = r(181_000, plug = 1, screen = true, current = 2_000_000, level = 30)
        var s = Session(startWall = off1.wall, endWall = off1.wall, startLevel = off1.level, endLevel = off1.level, plug = 1, peakW = off1.usablePowerW, maxTemp = off1.temperatureC, startCharge = off1.chargeUah, endCharge = off1.chargeUah, peakVoltageMv = off1.voltageMv)
        s = SessionMath.add(s, off1, off2, screenTransition = false)
        s = SessionMath.add(s, off2, on1, screenTransition = true)
        s = SessionMath.add(s, on1, on2, screenTransition = false)
        assertEquals(60_000L, s.screenOffPowerMs)
        assertEquals(16.0, s.displayScreenOffAvgW(false)!!, 1e-6)
        assertEquals(16.0, s.displayScreenOffPeakW(false)!!, 1e-6)

        var cycle = DischargeCycleMath.start(r(200_000, plug = 0, screen = false, current = -100_000, uptime = 200_000, level = 90))
        var prev = r(200_000, plug = 0, screen = false, current = -100_000, uptime = 200_000, level = 90)
        for (step in 1..6) {
            val t = 200_000L + step * 150_000L
            val u = 200_000L + step * 30_000L
            val curLevel = if (step == 6) 87 else 90
            val next = r(t, plug = 0, screen = false, current = -100_000, uptime = u, level = curLevel)
            cycle = DischargeCycleMath.add(cycle, prev, next, screenTransition = false)
            prev = next
        }
        assertEquals(900_000L, cycle.screenOffMs)
        assertEquals(80.0, cycle.deepSleepPercent()!!, 1e-6)
        assertNotNull(cycle.estimatedRemainingMs(87))
        assertEquals("87", StatusBarIconText.label(prev, "Percent"))
        assertEquals("30°", StatusBarIconText.label(prev, "Temp"))
        assertNull(StatusBarIconText.label(prev, "App"))

        val days = listOf(Daily(day = 1, onLoss = 95.0, offLoss = 25.0), Daily(day = 2, onLoss = 30.0, offLoss = 0.0))
        assertEquals(1.5, DailyMath.estimatedDischargeCycles(days), 1e-6)

        val activeSession = s.copy(startLevel = 40, durationMs = 600_000)
        // At 40 -> 50 in 10 min (1%/min), reaching 80 takes 30 min = 1,800,000 ms
        assertEquals(1_800_000L, ChargeTargetEstimator.etaToTargetMs(50, 80, activeSession, 3_600_000L))
        // Fallback proportionally scales OS 100% ETA when active session is <3 min
        assertEquals(1_800_000L, ChargeTargetEstimator.etaToTargetMs(50, 75, null, 3_600_000L))

        assertEquals(0.22, WearMath.sessionWearCycles(0, 80)!!, 1e-6)
        assertEquals(0.78, WearMath.sessionWearCycles(80, 100)!!, 1e-6)
        assertEquals(1.00, WearMath.sessionWearCycles(0, 100)!!, 1e-6)
        assertEquals("Low wear", WearMath.label(0.22))
        assertEquals("High stress", WearMath.label(0.78))

        val meter = LiveMeterMath.summarize(
            listOf(
                r(1000, plug = 1, current = 1_500_000, level = 40),
                r(3000, plug = 1, current = 2_500_000, level = 40)
            ),
            dualCell = false
        )!!
        assertEquals(6.0, meter.minPowerW, 1e-6)
        assertEquals(8.0, meter.avgPowerW, 1e-6)
        assertEquals(10.0, meter.maxPowerW, 1e-6)
        assertEquals("86°", StatusBarIconText.label(prev, "Temp", "F"))
    }
}
