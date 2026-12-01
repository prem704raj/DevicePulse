package com.devicepulse.app

import org.junit.Assert.*
import org.junit.Test

private fun reading(wall: Long = 10000, elapsed: Long = 10000, boot: Int? = 1, level: Int? = 50, plug: Int? = 1, current: Int? = 2_000_000, voltage: Int? = 4000, temperature: Double? = 40.0, screen: Boolean = false) =
    Reading(wall,elapsed,boot,level,plug,2,current,voltage,temperature,2_000_000,2,null,null,screen,null,"Li-ion")

class MeasurementsTest {
    @Test fun normalizationPreservesZeroAndSign() {
        assertEquals(0, Measurements.current(0))
        assertEquals(-200_000, Measurements.current(-200_000))
        assertNull(Measurements.current(Int.MIN_VALUE))
        assertNull(Measurements.current(Int.MAX_VALUE))
        assertEquals(0, Measurements.level(0,100))
        assertNull(Measurements.level(-1,100))
        assertNull(Measurements.level(30,0))
        assertNull(Measurements.voltage(0))
        assertEquals(0.0, Measurements.temp(0)!!,0.0)
        assertNull(Measurements.temp(Int.MIN_VALUE))
        assertNull(Measurements.charge(Int.MIN_VALUE))
    }
    @Test fun netPowerUsesCorrectUnitsAndSign() {
        assertEquals(8.0,reading().powerW!!,0.00001)
        assertEquals(-2.0,reading(current=-500_000).powerW!!,0.00001)
        assertEquals(0.0,reading(current=0).powerW!!,0.0)
        assertNull(reading(current=null).powerW)
        assertNull(reading(voltage=null).powerW)
    }
    @Test fun continuityRejectsRebootsClockChangesAndGaps() {
        val a=reading()
        assertTrue(Measurements.contiguous(a,reading(20_000,20_000)))
        assertFalse(Measurements.contiguous(a,reading(20_000,20_000,2)))
        assertFalse(Measurements.contiguous(a,reading(90_000,20_000)))
        assertFalse(Measurements.contiguous(a,reading(200_000,200_000)))
        assertFalse(Measurements.contiguous(a,reading(20_000,20_000,null)))
    }
    @Test fun thresholdAlertsAreLatchedAndRearmed() {
        val gate=AlertGate()
        val p=Preferences()
        assertTrue(gate.evaluate(reading(level=79),p).isEmpty())
        assertEquals(listOf(Alert.CHARGE,Alert.HEAT),gate.evaluate(reading(level=80,temperature=42.0),p))
        assertTrue(gate.evaluate(reading(level=90,temperature=43.0),p).isEmpty())
        gate.evaluate(reading(plug=0,level=78,temperature=39.0),p)
        assertEquals(listOf(Alert.CHARGE,Alert.HEAT),gate.evaluate(reading(level=80,temperature=42.0),p))
        assertTrue(AlertGate().evaluate(reading(level=null,temperature=null),p).isEmpty())
    }
    @Test fun sessionEnergyUsesElapsedTimeAndCoverage() {
        val a=reading()
        val b=reading(70_000,70_000,level=51,current=1_000_000)
        val s=Session(startWall=a.wall,endWall=a.wall,startLevel=a.level,endLevel=a.level,plug=1,peakW=a.powerW,maxTemp=a.temperatureC,startCharge=a.chargeUah,endCharge=a.chargeUah)
        val result=SessionMath.add(s,a,b)
        assertEquals(60_000L,result.durationMs)
        assertEquals(60_000L,result.powerMs)
        assertEquals(.1,result.energyWh,0.00001)
        assertEquals(8.0,result.peakW!!,0.0)
        val missing=SessionMath.add(result,b,reading(130_000,130_000,current=null))
        assertEquals(120_000L,missing.durationMs)
        assertEquals(60_000L,missing.powerMs)
        assertEquals(result.energyWh,missing.energyWh,0.0)
    }
    @Test fun drainRejectsPlugAndScreenTransitions() {
        val a=reading(plug=0,level=50)
        assertEquals(60.0,Measurements.drain(a,reading(70_000,70_000,plug=0,level=49))!!,0.01)
        assertNull(Measurements.drain(a,reading(70_000,70_000,plug=1,level=49)))
        assertNull(Measurements.drain(a,reading(70_000,70_000,plug=0,level=49,screen=true)))
    }

    @Test fun coldAlertQuietHoursAndDualCellPhysics() {
        val gate = AlertGate()
        val p = Preferences(
            chargeAlert = true,
            chargeLimit = 80,
            heatAlert = false,
            coldAlert = true,
            coldLimit = 5,
            quietHoursEnabled = true,
            quietStartMin = 23 * 60,
            quietEndMin = 7 * 60
        )
        assertTrue(QuietHours.isQuietMinute(23 * 60 + 30, p.quietStartMin, p.quietEndMin))
        assertTrue(QuietHours.isQuietMinute(6 * 60 + 59, p.quietStartMin, p.quietEndMin))
        assertFalse(QuietHours.isQuietMinute(7 * 60, p.quietStartMin, p.quietEndMin))

        // Suppressed during quiet hours at 06:50, then fires at 07:00 if still triggered
        assertTrue(gate.evaluate(reading(level = 85, temperature = 4.0), p, nowMinutesOfDay = 6 * 60 + 50).isEmpty())
        assertEquals(listOf(Alert.CHARGE, Alert.COLD), gate.evaluate(reading(level = 85, temperature = 4.0), p, nowMinutesOfDay = 7 * 60))
        // Hysteresis prevents repeat fire until dropped below threshold - 2
        assertTrue(gate.evaluate(reading(level = 85, temperature = 4.0), p, nowMinutesOfDay = 8 * 60).isEmpty())
        assertTrue(gate.evaluate(reading(plug = 0, level = 70, temperature = 8.0), p, nowMinutesOfDay = 8 * 60 + 5).isEmpty())
        assertEquals(listOf(Alert.COLD), gate.evaluate(reading(plug = 0, level = 70, temperature = 5.0), p, nowMinutesOfDay = 8 * 60 + 10))

        // Dual-cell (2S) physics: per-cell voltage (<5.5V) doubles power; pack voltage (>=5.5V) preserves Watts
        val splitCell = reading(current = 2_500_000, voltage = 4200)
        assertEquals(21.0, splitCell.displayPowerW(true)!!, 0.001)
        assertEquals(5000.0, splitCell.displayCurrentMa(true)!!, 0.001)
        assertEquals(4000.0, splitCell.displayChargeMah(true)!!, 0.001)

        val packVoltage = reading(current = 2_500_000, voltage = 8400)
        assertEquals(21.0, packVoltage.displayPowerW(true)!!, 0.001)
        assertEquals(5000.0, packVoltage.displayCurrentMa(true)!!, 0.001)
    }

    @Test fun temperatureUnitsSpeedTiersFullAndRepeatingAlerts() {
        assertEquals(86.0, Measurements.displayTemp(30.0, "F")!!, 0.001)
        assertEquals("°F", Measurements.tempSuffix("F"))
        assertEquals(30.0, Measurements.displayTemp(30.0, "C")!!, 0.001)
        assertEquals("°C", Measurements.tempSuffix("C"))

        assertEquals("Slow charge", Measurements.speedTier(5.0, true))
        assertEquals("Standard charge", Measurements.speedTier(12.0, true))
        assertEquals("Fast charge", Measurements.speedTier(20.0, true))
        assertEquals("Super fast charge", Measurements.speedTier(33.0, true))
        assertNull(Measurements.speedTier(20.0, false))

        val gate = AlertGate()
        val p = Preferences(chargeAlert = true, chargeLimit = 80, heatAlert = false, fullAlert = true, repeatChargeAlert = true)
        assertEquals(listOf(Alert.CHARGE), gate.evaluate(reading(elapsed = 10_000, level = 80, plug = 1), p))
        assertTrue(gate.evaluate(reading(elapsed = 50_000, level = 80, plug = 1), p).isEmpty())
        assertEquals(listOf(Alert.CHARGE), gate.evaluate(reading(elapsed = 70_000, level = 80, plug = 1), p))
        assertEquals(listOf(Alert.FULL), gate.evaluate(reading(elapsed = 100_000, level = 100, plug = 1), p))
        // Unplug clears repeat & full latches
        assertTrue(gate.evaluate(reading(elapsed = 120_000, level = 99, plug = 0), p).isEmpty())
        assertEquals(listOf(Alert.CHARGE), gate.evaluate(reading(elapsed = 125_000, level = 85, plug = 1), p))
    }
}
