package com.devicepulse.app

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

/** Backfill retained v1 raw observations once, without reconstructing missing history. */
class HistoryMigration : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        val days = mutableMapOf<Long, Daily>()
        fun add(d: Daily) { days[d.day] = (days[d.day] ?: Daily(d.day)) + d }
        var previous: Sample? = null
        db.query("SELECT * FROM samples ORDER BY id").use { c ->
            while (c.moveToNext()) {
                val s = c.sample()
                val a = previous
                if (a != null && a.runId == s.runId && Measurements.contiguous(a.reading(), s.reading(), 120_000)) {
                    DailyMath.interval(a.reading(), s.reading()).forEach(::add)
                }
                add(
                    Daily(
                        day = DailyMath.day(s.wall),
                        maxTemp = s.reading().temperatureC,
                        minLevel = s.reading().level,
                        maxLevel = s.reading().level,
                        sampleCount = 1
                    )
                )
                previous = s
            }
        }
        db.query("SELECT startWall FROM sessions").use { c ->
            while (c.moveToNext()) add(Daily(DailyMath.day(c.getLong(0)), starts = 1))
        }
        for (d in days.values) {
            val v = ContentValues().apply {
                put("day", d.day)
                put("observedMs", d.observedMs)
                put("pluggedMs", d.pluggedMs)
                put("unpluggedMs", d.unpluggedMs)
                put("powerMs", d.powerMs)
                put("pluggedEnergyWh", d.pluggedEnergyWh)
                put("drainEnergyWh", d.drainEnergyWh)
                put("drainPowerMs", d.drainPowerMs)
                put("onMs", d.onMs)
                put("offMs", d.offMs)
                put("onLoss", d.onLoss)
                put("offLoss", d.offLoss)
                put("onChargeLossMah", d.onChargeLossMah)
                put("offChargeLossMah", d.offChargeLossMah)
                put("onCounterMs", d.onCounterMs)
                put("offCounterMs", d.offCounterMs)
                put("starts", d.starts)
                if (d.maxTemp == null) putNull("maxTemp") else put("maxTemp", d.maxTemp)
                if (d.minLevel == null) putNull("minLevel") else put("minLevel", d.minLevel)
                if (d.maxLevel == null) putNull("maxLevel") else put("maxLevel", d.maxLevel)
                put("sampleCount", d.sampleCount)
            }
            db.insert("daily", SQLiteDatabase.CONFLICT_REPLACE, v)
        }
    }

    private fun Cursor.sample(): Sample {
        fun i(n: String) = getColumnIndexOrThrow(n)
        fun int(n: String) = i(n).let { if (isNull(it)) null else getInt(it) }
        fun long(n: String) = i(n).let { if (isNull(it)) null else getLong(it) }
        fun reqLong(n: String) = getLong(i(n))
        fun double(n: String) = i(n).let { if (isNull(it)) null else getDouble(it) }
        return Sample(
            id = reqLong("id"),
            wall = reqLong("wall"),
            elapsed = reqLong("elapsed"),
            boot = int("boot"),
            level = int("level"),
            plug = int("plug"),
            currentUa = int("currentUa"),
            voltageMv = int("voltageMv"),
            temperatureC = double("temperatureC"),
            chargeUah = int("chargeUah"),
            screenOn = int("screenOn") == 1,
            runId = getString(i("runId")),
            sessionId = long("sessionId")
        )
    }
}
