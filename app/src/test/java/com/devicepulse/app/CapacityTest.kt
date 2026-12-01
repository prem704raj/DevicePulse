package com.devicepulse.app

import org.junit.Assert.*
import org.junit.Test

class CapacityTest {
    private fun session(added: Int = 2_400_000, reason: String = "Unplugged", end: Int = 70, temp: Double? = 35.0) =
        Session(startWall=0,endWall=1_800_000,startLevel=20,endLevel=end,plug=1,durationMs=1_800_000,
            maxTemp=temp,endReason=reason,startCharge=1_000_000,endCharge=1_000_000+added,
            minTemp=temp,tempMs=1_800_000,counterMs=1_800_000,counterAnomalies=0)
    @Test fun needsMultipleEligibleSessions() {
        assertNull(CapacityEstimator.estimate(listOf(session(),session())).mah)
        assertNull(CapacityEstimator.estimate(listOf(session(reason="Interrupted"),session(end=30),session(temp=null))).mah)
    }
    @Test fun medianAndSpread() {
        val result=CapacityEstimator.estimate(listOf(session(2_350_000),session(),session(2_450_000)))
        assertEquals(4800.0,result.mah!!,0.001)
        assertEquals(3,result.eligibleSessions)
        assertTrue(result.spread!! < .15)
    }
    @Test fun inconsistentCounterDataWithheld() {
        val result=CapacityEstimator.estimate(listOf(session(),session(),session(4_000_000)))
        assertNull(result.mah)
        assertTrue(result.spread!! > .15)
    }
    @Test fun missingQualityCoverageAndCounterJumpsAreExcluded() {
        val good=session()
        val bad=listOf(good.copy(counterMs=null),good.copy(counterMs=1000),good.copy(tempMs=1000),good.copy(counterAnomalies=1))
        assertEquals(0,CapacityEstimator.estimate(bad).eligibleSessions)
    }

    @Test fun partialModeAndDualCellCompensation() {
        val partial = listOf(
            session(added = 1_250_000, end = 45),
            session(added = 1_250_000, end = 45),
            session(added = 1_250_000, end = 45)
        )
        assertNull(CapacityEstimator.estimate(partial, partialMode = false).mah)
        val estPartial = CapacityEstimator.estimate(partial, partialMode = true, dualCell = false)
        assertEquals(5000.0, estPartial.mah!!, 0.001)
        val estDualCell = CapacityEstimator.estimate(partial, partialMode = true, dualCell = true)
        assertEquals(10_000.0, estDualCell.mah!!, 0.001)

        val history = CapacityEstimator.history(
            listOf(
                session(added = 1_250_000, end = 45).copy(endWall = 2000L),
                session(added = 1_200_000, end = 45).copy(endWall = 1000L)
            ),
            partialMode = true
        )
        assertEquals(2, history.size)
        assertEquals(1000L, history[0].wall)
        assertEquals(4800.0, history[0].mah, 0.001)
    }
}
