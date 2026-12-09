package com.devicepulse.app

import android.app.NotificationManager
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class SixFeaturesPersistenceTest {
    private val instr = InstrumentationRegistry.getInstrumentation()
    private val context = instr.targetContext
    private fun reading(n: Int, plug: Int = 0) = Reading(wall = 1_700_000_000_000 + n * 60_000L,
        elapsed = n * 60_000L, boot = 1, level = 90 - n, plug = plug, status = if (plug == 0) 3 else 2,
        currentUa = if (plug == 0) -100_000 else 1_000_000, voltageMv = 4000, temperatureC = 25.0,
        chargeUah = null, health = null, cycleCount = null, etaMs = null, screenOn = false, thermal = null, technology = null)
    @Test fun upgradeFromSixPreservesChargingDataAndAddsEmptyDischargeArchive() = runBlocking {
        val name = "six-feature-migration.db"; context.deleteDatabase(name)
        val file = context.getDatabasePath(name); file.parentFile?.mkdirs()
        val schema = JSONObject(instr.context.assets.open("com.devicepulse.app.PulseDb/6.json").bufferedReader().use { it.readText() }).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i); val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices")
                if (indices != null) for (j in 0 until indices.length()) old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
                if (table == "sessions") {
                    val values = ContentValues(); val fields = entity.getJSONArray("fields")
                    for (j in 0 until fields.length()) {
                        val field = fields.getJSONObject(j)
                        if (field.optBoolean("notNull", false)) {
                            if (field.getString("affinity") == "TEXT") values.put(field.getString("columnName"), "fixture")
                            else values.put(field.getString("columnName"), 0)
                        }
                    }
                    values.put("id", 8); values.put("startWall", 1000); values.put("endWall", 61000); values.put("endReason", "Unplugged")
                    old.insertOrThrow("sessions", null, values)
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO profiles (id, charger, cable) VALUES (1, 'Travel', 'USB C')")
            old.version = 6
        }
        val db = Room.databaseBuilder(context, PulseDb::class.java, name).build()
        try {
            assertEquals(1000L, db.dao().sessions().first().single().startWall)
            assertEquals("Travel", db.dao().profiles().first().single().charger)
            assertTrue(db.dao().dischargeHistory().first().isEmpty())
            assertEquals(7, db.openHelper.readableDatabase.version)
        } finally { db.close(); context.deleteDatabase(name) }
    }
    @Test fun recorderArchivesPeriodAndBackupRestoresItOnceWithSettings() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        val copy = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        val settings = SettingsStore(context); val original = settings.flow.first()
        try {
            val recorder = Recorder(db)
            for (n in 0..2) recorder.record(reading(n), "run", 15)
            recorder.record(reading(3, 1), "run", 15)
            val period = db.dao().dischargeHistory().first().single()
            assertEquals(120_000L, period.screenOffMs)
            assertEquals(90, period.startLevel); assertEquals(88, period.endLevel)
            recorder.record(reading(4, 1), "run", 15)
            recorder.record(reading(5), "run", 15)
            assertEquals(reading(5).wall, db.dao().getDischargeCycle()!!.startWall)
            assertEquals(1, db.dao().dischargeHistory().first().size)
            settings.save(original.copy(unusualDrainAlert = true))
            val out = ByteArrayOutputStream()
            HistoryExporter(context, db).writeSnapshot(out, ExportOptions(ExportFormat.JSON))
            val result = HistoryImporter(context, copy).importJson(out.toString("UTF-8"), restoreSettings = true)
            assertEquals(1, result.dischargePeriodsAdded)
            assertEquals(period, copy.dao().dischargeHistory().first().single())
            assertTrue(settings.flow.first().unusualDrainAlert)
            assertEquals(0, HistoryImporter(context, copy).importJson(out.toString("UTF-8")).totalAdded)
            Recorder(copy).clearHistory(); assertTrue(copy.dao().dischargeHistory().first().isEmpty())
        } finally { settings.save(original); db.close(); copy.close() }
        seedPreview()
    }
    @Test fun drainNotificationRendersAndCooldownPreventsReplacement() {
        assumeTrue(AlertNotifier.notificationsAllowed(context))
        val manager = context.getSystemService(NotificationManager::class.java)
        val store = context.getSharedPreferences("drain_warning", 0); val old = store.getLong("last", 0)
        store.edit().putLong("last", 0).commit()
        try {
            val r = reading(0).copy(wall = System.currentTimeMillis())
            val p = Preferences(unusualDrainAlert = true)
            DrainNotifications.show(context, DrainWarning(5.0, 0.5), r, p)
            val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
            while (manager.activeNotifications.none { it.id == 76 } && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
            val notification = manager.activeNotifications.single { it.id == 76 }.notification
            assertEquals("Battery is draining faster than usual", notification.extras.getString("android.title"))
            val last = store.getLong("last", 0)
            DrainNotifications.show(context, DrainWarning(8.0, 0.5), r.copy(wall = r.wall + 60_000), p)
            assertEquals(last, store.getLong("last", 0))
        } finally { DrainNotifications.cancel(context); store.edit().putLong("last", old).commit() }
    }
    private suspend fun seedPreview() {
        if (InstrumentationRegistry.getArguments().getString("seedSixFeatures") != "true") return
        val app = context.applicationContext as PulseApp; val now = System.currentTimeMillis()
        app.db.withTransaction {
            for (i in 0..2) {
                val start = now - i * 86_400_000L - 3_600_000
                app.db.dao().session(Session(startWall = start, endWall = start + 1_800_000, startLevel = 30, endLevel = 80, plug = 1,
                    durationMs = 1_800_000, endReason = "Unplugged", maxTemp = 35.0, minTemp = 25.0,
                    startCharge = 1_000_000, endCharge = 3_000_000, counterMs = 1_800_000, tempMs = 1_800_000))
                app.db.dao().putDischargeRecord(DischargeRecord(start - 8 * 3_600_000L, start - 60_000, 80, 30, 2 * 3_600_000L, 4 * 3_600_000L, "Charging resumed"))
            }
            for (i in 0..3) app.db.dao().putDay(Daily(DailyMath.day(now) - i, observedMs = 6 * 3_600_000L, sampleCount = 100,
                onMs = 2 * 3_600_000L, offMs = 4 * 3_600_000L, onLoss = 20.0, offLoss = 2.0))
        }
        app.settings.save(app.settings.flow.first().copy(designCapacityMah = 5000, unusualDrainAlert = true))
    }
}
