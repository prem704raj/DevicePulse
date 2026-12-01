package com.devicepulse.app

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecorderTest {
    @Test fun recordsSessionsGapsAndStop() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,PulseDb::class.java).build()
        try {
            val recorder=Recorder(db)
            val run=recorder.newRun()
            fun r(t:Long,plug:Int,boot:Int=1) = Reading(t,t,boot,50,plug,2,1_000_000,4000,32.0,2000,2,null,null,false,null,null)
            recorder.record(r(1000,1),run,15)
            recorder.record(r(16000,1),run,15)
            assertEquals(15000L,db.dao().active()!!.durationMs)
            assertEquals(15000L,db.dao().active()!!.screenOffPowerMs)
            recorder.record(r(31000,0),run,15)
            assertNull(db.dao().active())
            assertEquals("Unplugged",db.dao().sessions().first().single().endReason)
            assertEquals(31000L, db.dao().getDischargeCycle()!!.startWall)
            assertTrue(db.dao().getDischargeCycle()!!.active)
            recorder.record(r(46000,1),run,15)
            assertFalse(db.dao().getDischargeCycle()!!.active)
            recorder.record(r(61000,1),recorder.newRun(),15)
            assertEquals(1,db.dao().gaps().first().size)
            assertEquals(3,db.dao().sessions().first().size)
            assertEquals("Interrupted",db.dao().sessions().first()[1].endReason)
            val activeId = db.dao().active()!!.id
            assertFalse(recorder.deleteSession(activeId))
            assertTrue(db.dao().samples().first().any { it.sessionId == activeId })
            val daysBeforeDelete = db.dao().days().first()
            val closedId = db.dao().sessions().first().last().id
            assertTrue(recorder.deleteSession(closedId))
            assertEquals(2, db.dao().sessions().first().size)
            assertTrue(db.dao().samples().first().none { it.sessionId == closedId })
            assertEquals(daysBeforeDelete, db.dao().days().first())
            recorder.stop()
            assertEquals("Recording stopped",db.dao().sessions().first().first().endReason)
            assertEquals(5,db.dao().samples().first().size)
        } finally { db.close() }
    }
}
