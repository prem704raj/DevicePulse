package com.devicepulse.app

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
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
    val samplesAdded: Int,
    val cableTestsAdded: Int = 0,
    val settingsRestored: Boolean = false,
    val warning: String? = null,
    val dischargePeriodsAdded: Int = 0
) {
    val totalAdded: Int get() = profilesAdded + daysAdded + sessionsAdded + gapsAdded + samplesAdded + cableTestsAdded + dischargePeriodsAdded
}

class HistoryImporter(private val context: Context, private val db: PulseDb) {
    companion object {
        private const val MAX_BYTES = 50L * 1024 * 1024
    }

    suspend fun import(uri: Uri, restoreSettings: Boolean = false, expectedDigest: String? = null): ImportResult = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
            readBoundedUtf8(stream)
        } ?: throw IllegalStateException("Unable to open the selected backup file.")
        check(expectedDigest == null || backupDigest(raw) == expectedDigest) { "Backup changed after preview. Select it again." }
        importJson(raw, restoreSettings)
    }

    suspend fun preview(uri: Uri): BackupPreview = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use(::readBoundedUtf8)
            ?: error("Unable to open backup")
        val root = JSONObject(raw)
        val counts = listOf("battery_samples", "charging_sessions", "daily_summaries", "charger_profiles", "cable_tests", "discharge_history")
            .associateWith { root.optJSONArray(it)?.length() ?: 0 }
        require(counts.keys.any { root.has(it) }) { "Not a recognized battery history backup" }
        BackupPreview(counts, root.has("app_settings"), backupDigest(raw))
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

    internal suspend fun importJson(jsonText: String, restoreSettings: Boolean = false): ImportResult {
        val root = JSONObject(jsonText)
        val meta = root.optJSONArray("metadata")
        if (meta != null) {
            val version = (0 until meta.length())
                .mapNotNull { meta.optJSONObject(it) }
                .firstOrNull { it.optString("key") == "format_version" }
                ?.optString("value")
            if (version != null && version != "1") {
                throw IllegalArgumentException("Unsupported backup format version: $version")
            }
        }
        val hasKnownTable = listOf("battery_samples", "charging_sessions", "daily_summaries", "charger_profiles", "recording_gaps", "cable_tests", "discharge_history")
            .any { root.has(it) }
        require(hasKnownTable) { "File is not a recognized Charge Monitor JSON backup." }

        val dao = db.dao()
        var profilesAdded = 0
        var daysAdded = 0
        var sessionsAdded = 0
        var gapsAdded = 0
        var samplesAdded = 0
        var cableTestsAdded = 0
        var dischargePeriodsAdded = 0

        db.withTransaction {
            val oldDischarges = dao.dischargeHistory().first().map { it.startWall }.toMutableSet()
            val periods = root.optJSONArray("discharge_history") ?: JSONArray()
            for (i in 0 until periods.length()) {
                currentCoroutineContext().ensureActive()
                val obj = periods.optJSONObject(i) ?: continue
                val start = obj.optLong("startWall", -1); val end = obj.optLong("endWall", -1)
                if (start < 0 || end <= start || start in oldDischarges) continue
                val on = obj.optLong("screenOnMs", -1); val off = obj.optLong("screenOffMs", -1)
                if (on < 0 || off < 0 || on > end - start || off > end - start - on) continue
                val from = obj.optNullableInt("startLevel"); val to = obj.optNullableInt("endLevel")
                if (from != null && from !in 0..100 || to != null && to !in 0..100) continue
                dao.putDischargeRecord(DischargeRecord(start, end, from, to, on, off, obj.optString("reason", "Restored").take(80)))
                oldDischarges += start; dischargePeriodsAdded++
            }
            val existingProfiles = dao.allProfiles().associateBy { it.charger to it.cable }.toMutableMap()
            val profileIdMap = mutableMapOf<Long, Long>()
            val profilesArray = root.optJSONArray("charger_profiles") ?: JSONArray()
            for (i in 0 until profilesArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = profilesArray.optJSONObject(i) ?: continue
                val oldId = obj.optLong("id", -1L)
                val charger = obj.optString("charger").trim().take(80)
                val cable = obj.optString("cable").trim().take(80)
                if (charger.isEmpty()) continue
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
                val obj = daysArray.optJSONObject(i) ?: continue
                val day = obj.optLong("local_epoch_day", Long.MIN_VALUE)
                if (day == Long.MIN_VALUE) continue
                val existingDay = dao.day(day)
                if (existingDay != null && existingDay.observedMs >= obj.optLong("observed_ms", 0L)) continue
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
                val obj = sessionsArray.optJSONObject(i) ?: continue
                val oldId = obj.optLong("id", -1L)
                val startWall = obj.optLong("start_epoch_ms", -1L)
                val endWall = obj.optLong("end_epoch_ms", -1L)
                val plug = obj.optInt("plug_code", -1)
                if (startWall <= 0 || endWall < startWall || plug < 0) continue
                val existingId = dao.findSessionId(startWall, endWall, plug)
                if (existingId != null) {
                    if (oldId > 0) sessionIdMap[oldId] = existingId
                    continue
                }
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

            val testArray = root.optJSONArray("cable_tests") ?: JSONArray()
            val existingTests = dao.cableTests().first().map { it.completedAtWall }.toSet()
            for (i in 0 until testArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = testArray.optJSONObject(i) ?: continue
                val wall = obj.optLong("completedAtWall", -1)
                val avg = obj.optDouble("avgW", Double.NaN)
                val peak = obj.optDouble("peakW", Double.NaN)
                val min = obj.optDouble("minW", Double.NaN)
                if (wall <= 0 || wall in existingTests || !avg.isFinite() || !peak.isFinite() || !min.isFinite() || min < 0 || avg < min || peak < avg || peak > 200) continue
                dao.putCableTest(CableTestRecord(wall, peak, avg, min, obj.optInt("stabilityPct").coerceIn(0,100),
                    obj.optNullableDouble("startTempC"), obj.optNullableDouble("endTempC"), obj.optNullableDouble("avgMa"),
                    obj.optNullableInt("plug"), obj.optInt("sampleCount").coerceIn(0,1000), obj.optNullableInt("startLevel"), obj.optNullableInt("endLevel"),
                    obj.optLong("durationMs").coerceIn(0,60_000), obj.optInt("screenOnSamples").coerceIn(0,1000),
                    obj.optInt("dualCell") == 1, obj.optString("currentUnitMode", "Auto").take(16), obj.optInt("invertSign") == 1,
                    obj.optString("verdictLabel").take(80), obj.optString("charger").take(80), obj.optString("cable").take(80)))
                cableTestsAdded++
            }
            dao.pruneCableTests()

            val gapsArray = root.optJSONArray("recording_gaps") ?: JSONArray()
            for (i in 0 until gapsArray.length()) {
                currentCoroutineContext().ensureActive()
                val obj = gapsArray.optJSONObject(i) ?: continue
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
                val obj = samplesArray.optJSONObject(i) ?: continue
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
        val settingsRows = root.optJSONArray("app_settings")
        var settingsRestored = false
        var warning: String? = null
        if (restoreSettings && settingsRows != null) {
            try { SettingsStore(context).restoreBackup(settingsRows); settingsRestored = true }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { warning = "History restored, but settings could not be restored." }
        }
        return ImportResult(profilesAdded, daysAdded, sessionsAdded, gapsAdded, samplesAdded, cableTestsAdded, settingsRestored, warning, dischargePeriodsAdded)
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

data class BackupPreview(val counts: Map<String, Int>, val hasSettings: Boolean, val digest: String)
data class PendingRestore(val uri: Uri, val preview: BackupPreview)

private fun backupDigest(raw: String): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
