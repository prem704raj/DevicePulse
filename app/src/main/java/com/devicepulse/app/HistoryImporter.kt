package com.devicepulse.app

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

data class ImportResult(
    val profilesAdded: Int,
    val daysAdded: Int,
    val sessionsAdded: Int,
    val gapsAdded: Int,
    val samplesAdded: Int
) {
    val totalAdded: Int get() = profilesAdded + daysAdded + sessionsAdded + gapsAdded + samplesAdded
}

class HistoryImporter(private val context: Context, private val db: PulseDb) {
    companion object {
        private const val MAX_BYTES = 50L * 1024 * 1024
    }

    suspend fun import(uri: Uri): ImportResult = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            readBoundedUtf8(stream)
        } ?: throw IllegalStateException("Unable to open the selected backup file.")
        importJson(raw)
    }

    private fun readBoundedUtf8(input: InputStream): String {
        val buffer = ByteArray(16 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            check(total <= MAX_BYTES) { "Backup file exceeds 50 MB limit." }
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    internal suspend fun importJson(jsonText: String): ImportResult {
        val root = JSONObject(jsonText)
        val meta = root.optJSONArray("metadata")
        if (meta != null) {
            val version = (0 until meta.length())
                .map { meta.getJSONObject(it) }
                .firstOrNull { it.optString("key") == "format_version" }
                ?.optString("value")
            if (version != null && version != "1") {
                throw IllegalArgumentException("Unsupported backup format version: $version")
            }
        }
        val hasKnownTable = listOf("battery_samples", "charging_sessions", "daily_summaries", "charger_profiles", "recording_gaps")
            .any { root.has(it) }
        require(hasKnownTable) { "File is not a recognized DevicePulse JSON backup." }

        val dao = db.dao()
        var profilesAdded = 0
        var daysAdded = 0
        var sessionsAdded = 0
        var gapsAdded = 0
        var samplesAdded = 0

        db.withTransaction {
            val existingProfiles = dao.allProfiles().associateBy { it.charger to it.cable }.toMutableMap()
            val profileIdMap = mutableMapOf<Long, Long>()
            val profilesArray = root.optJSONArray("charger_profiles") ?: JSONArray()
            for (i in 0 until profilesArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = profilesArray.getJSONObject(i)
                val oldId = obj.optLong("id", -1L)
                val charger = obj.optString("charger").trim().take(80)
                val cable = obj.optString("cable").trim().take(80)
                if (charger.isEmpty() || cable.isEmpty()) continue
                val existing = existingProfiles[charger to cable]
                val newId = if (existing != null) {
                    existing.id
                } else {
                    val inserted = dao.addProfile(ChargerProfile(charger = charger, cable = cable))
                    existingProfiles[charger to cable] = ChargerProfile(inserted, charger, cable)
                    profilesAdded++
                    inserted
                }
                if (oldId > 0) profileIdMap[oldId] = newId
            }

            val daysArray = root.optJSONArray("daily_summaries") ?: JSONArray()
            for (i in 0 until daysArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = daysArray.getJSONObject(i)
                val day = obj.optLong("local_epoch_day", Long.MIN_VALUE)
                if (day == Long.MIN_VALUE || dao.day(day) != null) continue
                dao.putDay(
                    Daily(
                        day = day,
                        observedMs = obj.optLong("observed_ms", 0L).coerceAtLeast(0L),
                        pluggedMs = obj.optLong("connected_ms", 0L).coerceAtLeast(0L),
                        unpluggedMs = obj.optLong("unplugged_ms", 0L).coerceAtLeast(0L),
                        powerMs = obj.optLong("connected_power_coverage_ms", 0L).coerceAtLeast(0L),
                        pluggedEnergyWh = obj.optDouble("integrated_connected_net_Wh", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        drainEnergyWh = obj.optDouble("integrated_unplugged_net_drain_Wh", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        drainPowerMs = obj.optLong("unplugged_power_coverage_ms", 0L).coerceAtLeast(0L),
                        onMs = obj.optLong("screen_on_level_coverage_ms", 0L).coerceAtLeast(0L),
                        offMs = obj.optLong("screen_off_level_coverage_ms", 0L).coerceAtLeast(0L),
                        onLoss = obj.optDouble("screen_on_level_loss_percentage_points", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        offLoss = obj.optDouble("screen_off_level_loss_percentage_points", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        onChargeLossMah = obj.optDouble("screen_on_counter_loss_mAh", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        offChargeLossMah = obj.optDouble("screen_off_counter_loss_mAh", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        onCounterMs = obj.optLong("screen_on_counter_coverage_ms", 0L).coerceAtLeast(0L),
                        offCounterMs = obj.optLong("screen_off_counter_coverage_ms", 0L).coerceAtLeast(0L),
                        starts = obj.optInt("observed_session_starts", 0).coerceAtLeast(0),
                        maxTemp = obj.optNullableDouble("max_temperature_C"),
                        minLevel = obj.optNullableInt("min_battery_percent"),
                        maxLevel = obj.optNullableInt("max_battery_percent"),
                        sampleCount = obj.optInt("samples", 0).coerceAtLeast(0),
                        deepSleepMs = obj.optLong("deep_sleep_ms", 0L).coerceAtLeast(0L),
                        deepSleepTrackedMs = obj.optLong("deep_sleep_coverage_ms", 0L).coerceAtLeast(0L)
                    )
                )
                daysAdded++
            }

            val sessionIdMap = mutableMapOf<Long, Long>()
            val sessionsArray = root.optJSONArray("charging_sessions") ?: JSONArray()
            for (i in 0 until sessionsArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = sessionsArray.getJSONObject(i)
                val oldId = obj.optLong("id", -1L)
                val startWall = obj.optLong("start_epoch_ms", -1L)
                val endWall = obj.optLong("end_epoch_ms", -1L)
                val plug = obj.optInt("plug_code", -1)
                if (startWall <= 0 || endWall < startWall || plug < 0) continue
                if (dao.countSession(startWall, endWall, plug) > 0) continue
                val mappedProfile = obj.optNullableLong("profile_id")?.let { profileIdMap[it] }
                val newId = dao.session(
                    Session(
                        startWall = startWall,
                        endWall = endWall,
                        startLevel = obj.optNullableInt("start_percent"),
                        endLevel = obj.optNullableInt("end_percent"),
                        plug = plug,
                        durationMs = obj.optLong("observed_ms", 0L).coerceAtLeast(0L),
                        peakW = obj.optNullableDouble("sampled_peak_net_W"),
                        maxTemp = obj.optNullableDouble("max_temperature_C"),
                        energyWh = obj.optDouble("integrated_net_battery_Wh", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        powerMs = obj.optLong("power_coverage_ms", 0L).coerceAtLeast(0L),
                        endReason = obj.optNullableString("end_reason") ?: "Imported",
                        startCharge = obj.optNullableInt("start_reported_charge_uAh"),
                        endCharge = obj.optNullableInt("end_reported_charge_uAh"),
                        profileId = mappedProfile,
                        counterMs = obj.optNullableLong("counter_coverage_ms"),
                        tempMs = obj.optNullableLong("temperature_coverage_ms"),
                        counterAnomalies = obj.optNullableInt("counter_anomalies"),
                        minTemp = obj.optNullableDouble("min_temperature_C"),
                        screenOffPowerMs = obj.optLong("screen_off_power_coverage_ms", 0L).coerceAtLeast(0L),
                        screenOffEnergyWh = obj.optDouble("screen_off_net_battery_Wh", 0.0).takeIf { it.isFinite() } ?: 0.0,
                        screenOffPeakW = obj.optNullableDouble("sampled_screen_off_peak_net_W"),
                        peakVoltageMv = obj.optNullableInt("peak_reported_voltage_mV")
                    )
                )
                if (oldId > 0) sessionIdMap[oldId] = newId
                sessionsAdded++
            }

            val gapsArray = root.optJSONArray("recording_gaps") ?: JSONArray()
            for (i in 0 until gapsArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = gapsArray.getJSONObject(i)
                val after = obj.optLong("after_epoch_ms", -1L)
                val before = obj.optLong("before_epoch_ms", -1L)
                val reason = obj.optNullableString("reason") ?: continue
                if (after <= 0 || before <= 0 || dao.countGap(after, before) > 0) continue
                dao.gap(Gap(afterWall = after, beforeWall = before, reason = reason))
                gapsAdded++
            }

            val samplesArray = root.optJSONArray("battery_samples") ?: JSONArray()
            for (i in 0 until samplesArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = samplesArray.getJSONObject(i)
                val wall = obj.optLong("timestamp_epoch_ms", -1L)
                val elapsed = obj.optLong("elapsed_realtime_ms", -1L)
                val runId = obj.optNullableString("recording_run_id") ?: continue
                if (wall <= 0 || elapsed < 0 || dao.countSample(wall, elapsed, runId) > 0) continue
                dao.sample(
                    Sample(
                        wall = wall,
                        elapsed = elapsed,
                        boot = obj.optNullableInt("boot_count"),
                        level = obj.optNullableInt("battery_percent"),
                        plug = obj.optNullableInt("plug_code"),
                        currentUa = obj.optNullableInt("reported_current_uA"),
                        voltageMv = obj.optNullableInt("reported_voltage_mV"),
                        temperatureC = obj.optNullableDouble("reported_temperature_C"),
                        chargeUah = obj.optNullableInt("reported_charge_uAh"),
                        screenOn = obj.optInt("screen_interactive", 0) == 1,
                        runId = runId,
                        sessionId = obj.optNullableLong("session_id")?.let { sessionIdMap[it] },
                        status = obj.optNullableInt("battery_status_code"),
                        continuousFromPrevious = obj.optNullableBoolean("continuous_from_previous"),
                        screenTransition = obj.optNullableBoolean("screen_transition"),
                        uptimeMs = obj.optNullableLong("uptime_ms")
                    )
                )
                samplesAdded++
            }
        }
        return ImportResult(profilesAdded, daysAdded, sessionsAdded, gapsAdded, samplesAdded)
    }

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (!has(key) || isNull(key)) null else optInt(key)

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key)

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun JSONObject.optNullableBoolean(key: String): Boolean? {
        if (!has(key) || isNull(key)) return null
        val raw = opt(key)
        return when (raw) {
            is Boolean -> raw
            is Number -> raw.toInt() != 0
            else -> null
        }
    }
}
