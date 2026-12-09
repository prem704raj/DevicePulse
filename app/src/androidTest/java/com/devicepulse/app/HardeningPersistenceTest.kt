package com.devicepulse.app

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class HardeningPersistenceTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val context = instr.targetContext

    @Test fun migrationFromFivePreservesProfilesAndAddsCableHistory() = runBlocking {
        val name = "hardening-v5-test.db"
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val schema = JSONObject(instr.context.assets.open("com.devicepulse.app.PulseDb/5.json").bufferedReader().use { it.readText() }).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            val entities = schema.getJSONArray("entities")
            for (n in 0 until entities.length()) {
                val entity = entities.getJSONObject(n)
                val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indexes = entity.optJSONArray("indices")
                if (indexes != null) for (i in 0 until indexes.length()) old.execSQL(indexes.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO profiles (id, charger, cable) VALUES (1, 'Travel', 'USB C')")
            old.version = 5
        }
        val db = Room.databaseBuilder(context, PulseDb::class.java, name).build()
        try {
            assertEquals("Travel", db.dao().profiles().first().single().charger)
            assertTrue(db.dao().cableTests().first().isEmpty())
            assertEquals(7, db.openHelper.readableDatabase.version)
        } finally { db.close(); context.deleteDatabase(name) }
    }

    @Test fun incrementalRestoreMapsNewSamplesToAnExistingSession() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        try {
            val existing = db.dao().session(Session(startWall = 1000, endWall = 4000, startLevel = 40, endLevel = 41,
                plug = 1, durationMs = 3000, endReason = "Unplugged", startCharge = null, endCharge = null))
            val json = """{"charging_sessions":[{"id":99,"start_epoch_ms":1000,"end_epoch_ms":4000,"plug_code":1}],"battery_samples":[{"timestamp_epoch_ms":2000,"elapsed_realtime_ms":2000,"recording_run_id":"backup","session_id":99}]}"""
            val result = HistoryImporter(context, db).importJson(json)
            assertEquals(0, result.sessionsAdded)
            assertEquals(1, result.samplesAdded)
            assertEquals(existing, db.dao().samples().first().single().sessionId)
        } finally { db.close() }
    }

    @Test fun savedCableTestsRoundTripWithConditionsAndNames() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        val restored = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        try {
            val record = CableTestRecord(1_700_000_000_000L, 20.0, 18.0, 16.0, 96, 30.0, 30.5, 4000.0,
                1, 16, 40, 41, 15_000, 16, true, "mA", true, "Fast", "Travel", "USB C")
            db.dao().putCableTest(record)
            val out = ByteArrayOutputStream()
            HistoryExporter(context, db).writeSnapshot(out, ExportOptions(ExportFormat.JSON))
            val raw = out.toString("UTF-8")
            assertTrue(JSONObject(raw).has("app_settings"))
            val first = HistoryImporter(context, restored).importJson(raw)
            assertEquals(1, first.cableTestsAdded)
            assertEquals(record, restored.dao().cableTests().first().single())
            assertEquals(0, HistoryImporter(context, restored).importJson(raw).totalAdded)
        } finally { db.close(); restored.close() }
    }
}
