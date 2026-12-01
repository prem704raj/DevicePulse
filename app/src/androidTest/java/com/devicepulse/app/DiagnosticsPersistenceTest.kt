package com.devicepulse.app

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class DiagnosticsPersistenceTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val context = instr.targetContext

    private fun r(t: Long, plug: Int = 1, uptime: Long? = t) =
        Reading(t, t, 1, 50, plug, 2, 1_000_000, 4000, 32.0, 2_000_000, 2, null, null, false, null, null, uptimeMs = uptime)

    @Test fun migrateV2AndV3DropNetworkTableAndRetainHistory() = runBlocking {
        for (version in listOf(2, 3, 4)) {
            val name = "migration-v$version-test.db"
            context.deleteDatabase(name)
            val path = context.getDatabasePath(name)
            path.parentFile?.mkdirs()
            val schema = JSONObject(
                instr.context.assets.open("com.devicepulse.app.PulseDb/$version.json").bufferedReader().use { it.readText() }
            ).getJSONObject("database")
            SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val e = entities.getJSONObject(i)
                    val table = e.getString("tableName")
                    old.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = e.optJSONArray("indices")
                    if (indices != null) {
                        for (j in 0 until indices.length()) {
                            old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                        }
                    }
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
                old.execSQL("INSERT INTO profiles (id,charger,cable) VALUES (1,'Preserved','Cable')")
                old.execSQL("INSERT INTO samples (wall,elapsed,boot,level,plug,currentUa,voltageMv,screenOn,runId) VALUES (1000,1000,1,55,1,1000000,4000,0,'v$version')")
                old.execSQL("INSERT INTO sessions (startWall,endWall,plug,durationMs,energyWh,powerMs) VALUES (1000,2000,1,1000,0.5,1000)")
                old.version = version
            }
            try {
                val db = Room.databaseBuilder(context, PulseDb::class.java, name).build()
                try {
                    val dao = db.dao()
                    assertEquals("Preserved", dao.profiles().first().single().charger)
                    val sample = dao.samples().first().single()
                    assertEquals(55, sample.level)
                    assertNull(sample.uptimeMs)
                    val session = dao.sessions().first().single()
                    assertEquals(0L, session.screenOffPowerMs)
                    assertEquals(0.0, session.screenOffEnergyWh, 0.0)
                    assertNull(dao.getDischargeCycle())
                    if (version == 2) {
                        assertNull(sample.status)
                        assertNull(sample.continuousFromPrevious)
                    }
                    db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type='table' AND name='network_observations'").use {
                        assertFalse(it.moveToFirst())
                    }
                } finally {
                    db.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }

    @Test fun exportAndImportRoundTripRestoresHistoryWithoutDuplicates() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        val restoredDb = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        try {
            val rec = Recorder(db)
            val run = rec.newRun()
            rec.record(r(1000, uptime = 1000), run, 15)
            rec.record(r(16_000, uptime = 16_000), run, 15)
            rec.record(r(31_000, 0, uptime = 21_000), run, 15)
            rec.record(r(100_000, 0, uptime = 30_000), run, 15)
            val pid = db.dao().addProfile(ChargerProfile(charger = "=formula", cable = "a,b"))
            val closedSessionId = db.dao().sessions().first().single().id
            db.dao().attribute(closedSessionId, pid)

            val exporter = HistoryExporter(context, db)
            val json = ByteArrayOutputStream()
            val count = exporter.writeSnapshot(json, ExportOptions(ExportFormat.JSON))
            val jsonText = json.toString("UTF-8")
            val parsed = JSONObject(jsonText)
            assertEquals(4, parsed.getJSONArray("battery_samples").length())
            val first = parsed.getJSONArray("battery_samples").getJSONObject(0)
            assertEquals(4.0, first.getDouble("calculated_net_battery_W"), 1e-9)
            assertFalse(first.isNull("session_id"))
            assertTrue(parsed.getJSONArray("battery_samples").getJSONObject(2).isNull("calculated_net_battery_W"))
            assertEquals(1, parsed.getJSONArray("recording_gaps").length())
            assertFalse(parsed.has("network_observations"))
            assertTrue(parsed.has("daily_summaries"))
            assertTrue(parsed.has("charging_sessions"))

            val importer = HistoryImporter(context, restoredDb)
            val imported = importer.importJson(jsonText)
            assertEquals(1, imported.profilesAdded)
            assertEquals(1, imported.daysAdded)
            assertEquals(1, imported.sessionsAdded)
            assertEquals(1, imported.gapsAdded)
            assertEquals(4, imported.samplesAdded)
            assertEquals(1, restoredDb.dao().attributed().first().size)

            val duplicateImport = importer.importJson(jsonText)
            assertEquals(0, duplicateImport.totalAdded)

            val csv = ByteArrayOutputStream()
            val csvRows = exporter.writeSnapshot(csv, ExportOptions(ExportFormat.CSV))
            assertEquals(1L, csvRows)
            val csvText = csv.toString("UTF-8")
            assertTrue(csvText.contains("Charger Setup"))
            assertTrue(csvText.contains("'=formula / a,b"))
            assertTrue(count >= 4L)
        } finally {
            db.close()
            restoredDb.close()
        }
    }

    @Test fun emptyAndCancelledExportDoesNotChangeHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        try {
            val exporter = HistoryExporter(context, db)
            val output = ByteArrayOutputStream()
            assertEquals(0L, exporter.writeSnapshot(output, ExportOptions(ExportFormat.JSON)))
            assertEquals(0, JSONObject(output.toString("UTF-8")).getJSONArray("battery_samples").length())
            val job = launch {
                exporter.writeSnapshot(ByteArrayOutputStream(), ExportOptions(ExportFormat.JSON), progress = { throw CancellationException("test") })
            }
            job.join()
            assertTrue(job.isCancelled)
            assertTrue(db.dao().samples().first().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test fun deviceInspectorDoesNotCrash() {
        val hw = DeviceInspector.inspect(context)
        assertTrue(hw.model.isNotBlank())
        assertTrue(hw.cpuCores > 0)
        val summary = DeviceInspector.formatShareReport(hw, null, null, false)
        assertTrue(summary.contains(hw.model))
    }
}
