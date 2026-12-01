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
        assertEquals(listOf(Alert.CHARGE),gate.evaluate(r,Preferences()))
        assertTrue(gate.evaluate(r,Preferences()).isEmpty())
        assertEquals(listOf(Alert.CHARGE),gate.evaluate(r,Preferences(chargeLimit=85)))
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
}
