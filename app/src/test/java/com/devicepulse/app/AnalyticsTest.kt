package com.devicepulse.app

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class AnalyticsTest {
    private fun reading(wall:Long,elapsed:Long,plug:Int=0,screen:Boolean=false,level:Int=50,current:Int?=-1_000_000,counter:Int=2_000_000,boot:Int?=1)=
        Reading(wall,elapsed,boot,level,plug,if(plug==0) 3 else 2,current,4000,32.0,counter,2,null,null,screen,null,null)
    @Test fun dailyIntervalConservesTimeAndEnergyAcrossMidnight() {
        val start=Instant.parse("2026-11-01T23:59:30Z").toEpochMilli()
        val a=reading(start,1000,plug=1,current=1_000_000)
        val b=reading(start+60_000,61_000,plug=1,current=1_000_000)
        val days=DailyMath.interval(a,b,ZoneId.of("UTC"))
        assertEquals(2,days.size)
        assertEquals(30_000L,days[0].observedMs)
        assertEquals(30_000L,days[1].pluggedMs)
        assertEquals(60_000L,DailyMath.total(days).powerMs)
        assertEquals(4.0/60,DailyMath.total(days).pluggedEnergyWh,1e-9)
    }
    @Test fun drainRatesUseObservedCoverageAndSignedChanges() {
        val start=Instant.parse("2026-11-01T12:00:00Z").toEpochMilli()
        val ds=(0 until 15).flatMap { n ->
            val a=reading(start+n*60_000L,n*60_000L,level=50-n/5,counter=2_000_000-n*10_000)
            val b=reading(start+(n+1)*60_000L,(n+1)*60_000L,level=50-(n+1)/5,counter=2_000_000-(n+1)*10_000)
            DailyMath.interval(a,b,ZoneId.of("UTC"))
        }
        val total=DailyMath.total(ds)
        assertEquals(900_000L,total.offMs)
        assertEquals(12.0,total.drainRate(false)!!,1e-9)
        assertEquals(600.0,total.counterRate(false)!!,1e-9)
        assertNull(total.drainRate(true))
        assertEquals(1.0,total.drainEnergyWh,1e-9)
    }
    @Test fun transitionsGapsAndUnknownPowerAreNotInvented() {
        val a=reading(1000,1000)
        assertTrue(DailyMath.interval(a,reading(500_000,500_000)).isEmpty())
        assertTrue(DailyMath.interval(a,reading(2000,2000,boot=2)).isEmpty())
        assertTrue(DailyMath.interval(a,reading(200_000,2000)).isEmpty())
        val screen=DailyMath.interval(a,reading(61_000,61_000,screen=true)).single()
        assertEquals(0L,screen.onMs+screen.offMs)
        assertEquals(60_000L,screen.unpluggedMs)
        val plug=DailyMath.interval(a,reading(61_000,61_000,plug=1)).single()
        assertEquals(0L,plug.pluggedMs+plug.unpluggedMs)
        val missing=DailyMath.interval(a,reading(61_000,61_000,current=null)).single()
        assertEquals(0L,missing.drainPowerMs)
    }
    @Test fun dstDayUsesActualLocalMidnight() {
        val start=Instant.parse("2026-03-09T03:59:30Z").toEpochMilli()
        val a=reading(start,1000)
        val b=reading(start+60_000,61_000)
        val days=DailyMath.interval(a,b,ZoneId.of("America/New_York"))
        assertEquals(2,days.size)
        assertEquals(30_000L,days[0].observedMs)
    }
    private fun session(id:Long=1,profile:Long?=1,source:Int=1,reason:String?="Unplugged",powerMs:Long=1_800_000)=Session(
        id=id,startWall=0,endWall=1_800_000,startLevel=20,endLevel=80,plug=source,durationMs=1_800_000,
        peakW=15.0,maxTemp=36.0,energyWh=5.0,powerMs=powerMs,endReason=reason,startCharge=1_000_000,endCharge=4_000_000,profileId=profile,
        minTemp=32.0,tempMs=1_800_000)
    @Test fun comparisonUsesOnlyExplicitComparableCompletedSessions() {
        val profiles=listOf(ChargerProfile(1,"A","C"),ChargerProfile(2,"B","D"))
        val list=listOf(session(),session(2),session(3,2),session(4,null),session(5,1,2),session(6,1,reason="Interrupted"),session(7,1,powerMs=1000))
        val results=Comparisons.compare(profiles,list,1)
        assertEquals(2,results[0].count)
        assertEquals(10.0,results[0].medianW!!,1e-9)
        assertEquals(5.0,results[0].medianMinutesPer10!!,1e-9)
        assertEquals(1,results[1].count)
        assertNull(results[1].medianW)
    }
    @Test fun widgetFreshnessNeverClaimsLive() {
        assertEquals("No reading",WidgetData.freshness(null,500))
        assertEquals("Snapshot",WidgetData.freshness(1000,1100))
        assertEquals("Last snapshot",WidgetData.freshness(1000,121_001))
        assertEquals("Last snapshot",WidgetData.freshness(1000,999))
    }
    @Test fun changedThresholdRearmsAlertAndAbsurdCurrentIsRejected() {
        val gate=AlertGate()
        val r=reading(1000,1000,plug=1,level=90)
        assertEquals(listOf(Alert.CHARGE),gate.evaluate(r,Preferences(chargeAlert=true)))
        assertTrue(gate.evaluate(r,Preferences(chargeAlert=true)).isEmpty())
        assertEquals(listOf(Alert.CHARGE),gate.evaluate(r,Preferences(chargeAlert=true,chargeLimit=85)))
        assertNull(Measurements.current(101_000_000))
    }
    @Test fun sessionQualityRejectsCounterJumpAndWrongPlug() {
        val s=session().copy(counterMs=0,tempMs=0,counterAnomalies=0)
        val a=reading(1000,1000,plug=1,counter=2_000_000)
        val b=reading(16_000,16_000,plug=1,counter=3_000_000)
        val added=SessionMath.add(s,a,b)
        assertEquals(1,added.counterAnomalies)
        assertEquals(0L,added.counterMs)
        assertEquals(15_000L,added.tempMs)
        assertEquals(s,SessionMath.add(s,a,b.copy(plug=0)))
    }

    @Test fun widgetSummaryShowsSpeedTierAndTimeToFullWhenCharging() {
        val fastCharging = Reading(
            wall = 10_000,
            elapsed = 10_000,
            boot = 1,
            level = 55,
            plug = 1,
            status = 2,
            currentUa = 5_000_000,
            voltageMv = 4200,
            temperatureC = 34.0,
            chargeUah = 2_750_000,
            health = 2,
            cycleCount = null,
            etaMs = 42L * 60_000L,
            screenOn = true,
            thermal = 0,
            technology = "Li-ion"
        )
        val (fullMetrics, compactMetrics) = WidgetData.formatSummary(fastCharging, Preferences())
        val compactSub = WidgetData.formatCompactSub(fastCharging, Preferences())
        assertTrue("Expected Fast · 21.0W in fullMetrics: $fullMetrics", fullMetrics.contains("Fast · 21.0W"))
        assertTrue("Expected Time to Full in fullMetrics: $fullMetrics", fullMetrics.contains("42 min to 100%"))
        assertEquals("Fast · 21.0W", compactMetrics)
        assertEquals("42 min to 100%", compactSub)
    }

    @Test fun cableTestBenchmarkComputesPeakAvgStabilityAndTempDelta() {
        val samples = (0..15).map { n ->
            reading(wall = 1_000L + n * 1000L, elapsed = 1_000L + n * 1000L, plug = 1, current = 4_100_000)
                .copy(voltageMv = 4200, temperatureC = 32.0 + n * 0.04)
        }
        val result = CableTestMath.summarize(samples, dualCell = false, completedAtWall = 3_000L)
        assertNotNull(result)
        assertEquals(17.22, result!!.peakW, 0.01)
        assertEquals(17.22, result.avgW, 0.01)
        assertTrue("Expected high stability >= 95%, got ${result.stabilityPct}", result.stabilityPct >= 95)
        assertEquals(0.6, result.tempDeltaC!!, 0.001)
        assertEquals("Fast", result.verdictLabel)
        assertTrue(CableTestMath.formatShareText(result, "C").contains("15s Cable & Charger Test"))
    }

    @Test fun chargerClassEstimatorClassifiesPowerTiersAndHandlesUnplugged() {
        assertNull(ChargerClassEstimator.estimate(powerW = 15.0, plugged = false))
        assertNull(ChargerClassEstimator.estimate(powerW = null, plugged = true))
        assertTrue(ChargerClassEstimator.estimate(4.5, true)!!.badge.contains("4.5"))
        assertTrue(ChargerClassEstimator.estimate(12.0, true)!!.detail.contains("not identified"))
        assertTrue(ChargerClassEstimator.estimate(22.0, true)!!.detail.contains("not identified"))
        assertTrue(ChargerClassEstimator.estimate(38.0, true)!!.detail.contains("not identified"))
    }
}
