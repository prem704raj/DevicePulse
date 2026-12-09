package com.devicepulse.app

import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EverydayBatteryPersistenceTest {
    private fun records(window: NightWindow) = (0..540).map { n -> Sample(
        wall = window.start + n * 60_000L, elapsed = n * 60_000L, boot = 1,
        level = 90 - n / 60, plug = 0, currentUa = -100_000, voltageMv = 4000,
        temperatureC = 28.0, chargeUah = null, screenOn = false, runId = "night-demo", sessionId = null
    ) }
    @Test fun nightQueryAndChargeRecapRoundTrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, PulseDb::class.java).build()
        try {
            val window = NightWindow(1_700_000_000_000L, 1_700_000_000_000L + 9 * 3_600_000L)
            db.withTransaction { records(window).forEach { db.dao().sample(it) } }
            val report = EverydayBatteryMath.night(db.dao().nightSamples(window.start - 120_000, window.end + 120_000), window)
            assertTrue(report.fullUnplugged)
            assertEquals(9.0, report.usedPercent, 0.001)
            assertTrue(db.dao().nightSamples(window.end + 1, window.end + 60_000).isEmpty())
            val id = db.dao().session(Session(startWall = window.end, endWall = window.end + 1_800_000,
                startLevel = 40, endLevel = 70, plug = 1, durationMs = 1_800_000, maxTemp = 32.0,
                endReason = "Unplugged", startCharge = null, endCharge = null))
            assertEquals(id, EverydayBatteryMath.latestCharge(db.dao().sessions().first(), window.end + 3_600_000)?.id)
        } finally { db.close() }
        seedPreview()
    }
    /** Explicit opt-in only, on our disposable emulator: populate synthetic UI preview records. */
    private suspend fun seedPreview() {
        if (InstrumentationRegistry.getArguments().getString("seedEverydayPreview") != "true") return
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PulseApp
        val now = System.currentTimeMillis()
        val window = EverydayBatteryMath.lastNight(now)
        app.db.withTransaction {
            records(window).forEach { app.db.dao().sample(it) }
            app.db.dao().session(Session(startWall = now - 3_600_000, endWall = now - 1_800_000,
                startLevel = 40, endLevel = 70, plug = 1, durationMs = 1_800_000, maxTemp = 32.0,
                endReason = "Unplugged", startCharge = null, endCharge = null))
            app.db.dao().putDay(Daily(DailyMath.day(now), onMs = 2 * 3_600_000L, offMs = 4 * 3_600_000L, onLoss = 20.0, offLoss = 4.0))
        }
    }
}
