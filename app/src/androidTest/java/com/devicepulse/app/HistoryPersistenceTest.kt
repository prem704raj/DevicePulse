package com.devicepulse.app

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class HistoryPersistenceTest {
    @Test fun migrationPreservesV1RowsAndBackfillsExactlyOnce() = runBlocking {
        val instr=InstrumentationRegistry.getInstrumentation()
        val context=instr.targetContext
        val name="migration-v1-test.db"
        context.deleteDatabase(name)
        val path=context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val schema=JSONObject(instr.context.assets.open("com.devicepulse.app.PulseDb/1.json").bufferedReader().use{it.readText()}).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(path,null).use { old ->
            val entities=schema.getJSONArray("entities")
            for(n in 0 until entities.length()) {
                val e=entities.getJSONObject(n); val table=e.getString("tableName")
                old.execSQL(e.getString("createSql").replace("\${TABLE_NAME}",table))
                val indexes=e.optJSONArray("indices")
                if(indexes!=null) for(j in 0 until indexes.length()) old.execSQL(indexes.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}",table))
            }
            val setup=schema.getJSONArray("setupQueries")
            for(n in 0 until setup.length()) old.execSQL(setup.getString(n))
            old.execSQL("INSERT INTO sessions (id,startWall,endWall,startLevel,endLevel,plug,durationMs,energyWh,powerMs,endReason) VALUES (1,1000,16000,50,51,1,15000,0.0166667,15000,'Unplugged')")
            old.execSQL("INSERT INTO samples (wall,elapsed,boot,level,plug,currentUa,voltageMv,screenOn,runId,sessionId) VALUES (1000,1000,1,50,1,1000000,4000,0,'old',1),(16000,16000,1,51,1,1000000,4000,0,'old',1)")
            old.version=1
        }
        try {
            repeat(2) {
                val db=Room.databaseBuilder(context,PulseDb::class.java,name).build()
                try {
                    val dao=db.dao()
                    assertEquals(2,dao.samples().first().size)
                    assertEquals(1,dao.sessions().first().size)
                    assertNull(dao.sessions().first().single().profileId)
                    val total=DailyMath.total(dao.days().first())
                    assertEquals(15_000L,total.observedMs)
                    assertEquals(1,total.starts)
                    assertEquals(4.0/240,total.pluggedEnergyWh,1e-9)
                } finally { db.close() }
            }
        } finally { context.deleteDatabase(name) }
    }
    @Test fun profilesAndSummariesSurviveRawPruningAndRejectActiveAttribution() = runBlocking {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(context,PulseDb::class.java).build()
        try {
            val dao=db.dao()
            val recorder=Recorder(db); val run=recorder.newRun()
            val now=System.currentTimeMillis()
            fun r(t:Long,plug:Int)=Reading(now+t,t,1,50,plug,2,1_000_000,4000,32.0,2_000_000,2,null,null,false,null,null)
            recorder.record(r(1000,1),run,15)
            val active=dao.active()!!
            val profile=dao.addProfile(ChargerProfile(charger="Travel",cable="USB C"))
            assertEquals(0,dao.attribute(active.id,profile))
            recorder.record(r(16000,1),run,15)
            recorder.record(r(31000,0),run,15)
            assertEquals(0,dao.attribute(active.id,Long.MAX_VALUE))
            assertEquals(1,dao.attribute(active.id,profile))
            assertEquals(profile,dao.attributed().first().single().profileId)
            assertEquals(2,dao.sessionSamples(active.id).first().size)
            dao.pruneSamples(now+100_000)
            assertTrue(dao.samples().first().isEmpty())
            assertEquals(15_000L,DailyMath.total(dao.days().first()).pluggedMs)
            assertEquals(1,dao.attributed().first().size)
        } finally { db.close() }
    }
}
