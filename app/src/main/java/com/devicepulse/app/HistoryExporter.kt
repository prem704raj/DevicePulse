package com.devicepulse.app

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.Transactor
import androidx.room.useReaderConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

enum class ExportFormat { JSON, CSV }
data class ExportOptions(val format: ExportFormat, val dualCellBattery: Boolean = false)
data class ExportResult(val rows: Long, val bytes: Long)

object ExportEncoding {
    fun csv(value: Any?): String {
        if (value == null) return ""
        var s = value.toString()
        if (value is String && (s.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || s.startsWith('\t') || s.startsWith('\r') || s.startsWith('\n'))) {
            s = "'$s"
        }
        return "\"" + s.replace("\"", "\"\"") + "\""
    }

    fun json(value: Any?): String = when (value) {
        null -> "null"
        is Number -> if (value is Double && !value.isFinite() || value is Float && !value.isFinite()) "null" else value.toString()
        is Boolean -> value.toString()
        else -> buildString {
            append('"')
            for (c in value.toString()) when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 32) append("\\u" + c.code.toString(16).padStart(4, '0')) else append(c)
            }
            append('"')
        }
    }
}

private data class ExportTable(val name: String, val query: String)

private fun backupTablesFor(dualCell: Boolean): List<ExportTable> {
    val samplePowerMult = if (dualCell) "CASE WHEN voltageMv IS NULL OR voltageMv < 5500 THEN 2.0 ELSE 1.0 END" else "1.0"
    val sessionPowerMult = if (dualCell) "CASE WHEN peakVoltageMv IS NOT NULL AND peakVoltageMv < 5500 THEN 2.0 ELSE 1.0 END" else "1.0"
    return listOf(
        ExportTable(
            "battery_samples",
            """SELECT id,wall AS timestamp_epoch_ms,elapsed AS elapsed_realtime_ms,uptimeMs AS uptime_ms,boot AS boot_count,level AS battery_percent,plug AS plug_code,status AS battery_status_code,currentUa AS reported_current_uA,voltageMv AS reported_voltage_mV,temperatureC AS reported_temperature_C,chargeUah AS reported_charge_uAh,screenOn AS screen_interactive,runId AS recording_run_id,sessionId AS session_id,continuousFromPrevious AS continuous_from_previous,screenTransition AS screen_transition, CASE WHEN currentUa BETWEEN -100000000 AND 100000000 AND voltageMv BETWEEN 1 AND 20000 AND NOT (currentUa>0 AND (COALESCE(plug,-1)=0 OR COALESCE(status,-1)=3)) THEN (currentUa*1.0*voltageMv/1000000000.0)*($samplePowerMult) END AS calculated_net_battery_W FROM samples ORDER BY id"""
        ),
        ExportTable(
            "charging_sessions",
            """SELECT id,startWall AS start_epoch_ms,endWall AS end_epoch_ms,startLevel AS start_percent,endLevel AS end_percent,plug AS plug_code,durationMs AS observed_ms,peakW AS sampled_peak_net_W,CASE WHEN peakW IS NOT NULL THEN peakW*($sessionPowerMult) END AS effective_peak_net_W,maxTemp AS max_temperature_C,minTemp AS min_temperature_C,energyWh AS integrated_net_battery_Wh,energyWh*($sessionPowerMult) AS effective_integrated_net_battery_Wh,powerMs AS power_coverage_ms,endReason AS end_reason,startCharge AS start_reported_charge_uAh,endCharge AS end_reported_charge_uAh,profileId AS profile_id,counterMs AS counter_coverage_ms,tempMs AS temperature_coverage_ms,counterAnomalies AS counter_anomalies,screenOffPowerMs AS screen_off_power_coverage_ms,screenOffEnergyWh AS screen_off_net_battery_Wh,screenOffEnergyWh*($sessionPowerMult) AS effective_screen_off_net_battery_Wh,screenOffPeakW AS sampled_screen_off_peak_net_W,CASE WHEN screenOffPeakW IS NOT NULL THEN screenOffPeakW*($sessionPowerMult) END AS effective_screen_off_peak_net_W,peakVoltageMv AS peak_reported_voltage_mV,($sessionPowerMult) AS dual_cell_multiplier FROM sessions ORDER BY id"""
        ),
        ExportTable(
            "daily_summaries",
            """SELECT day AS local_epoch_day,observedMs AS observed_ms,pluggedMs AS connected_ms,unpluggedMs AS unplugged_ms,powerMs AS connected_power_coverage_ms,pluggedEnergyWh AS integrated_connected_net_Wh,drainEnergyWh AS integrated_unplugged_net_drain_Wh,drainPowerMs AS unplugged_power_coverage_ms,onMs AS screen_on_level_coverage_ms,offMs AS screen_off_level_coverage_ms,onLoss AS screen_on_level_loss_percentage_points,offLoss AS screen_off_level_loss_percentage_points,onChargeLossMah AS screen_on_counter_loss_mAh,offChargeLossMah AS screen_off_counter_loss_mAh,onCounterMs AS screen_on_counter_coverage_ms,offCounterMs AS screen_off_counter_coverage_ms,starts AS observed_session_starts,maxTemp AS max_temperature_C,minLevel AS min_battery_percent,maxLevel AS max_battery_percent,sampleCount AS samples,deepSleepMs AS deep_sleep_ms,deepSleepTrackedMs AS deep_sleep_coverage_ms FROM daily ORDER BY day"""
        ),
        ExportTable("discharge_history", "SELECT * FROM discharge_history ORDER BY startWall"),
        ExportTable("cable_tests", "SELECT * FROM cable_tests ORDER BY completedAtWall"),
        ExportTable("charger_profiles", "SELECT id,charger,cable FROM profiles ORDER BY id"),
        ExportTable("recording_gaps", "SELECT id,afterWall AS after_epoch_ms,beforeWall AS before_epoch_ms,reason FROM gaps ORDER BY id")
    )
}

private class JsonSink(private val out: Writer) {
    private var firstTable = true
    private var firstRow = true
    private var columns = emptyList<String>()

    init {
        out.write("{")
    }

    fun begin(name: String, columns: List<String>) {
        if (!firstTable) out.write(",")
        firstTable = false
        this.columns = columns
        firstRow = true
        out.write(ExportEncoding.json(name))
        out.write(":[")
    }

    fun row(values: List<Any?>) {
        if (!firstRow) out.write(",")
        firstRow = false
        out.write(
            columns.zip(values).joinToString(",", prefix = "{", postfix = "}") { (k, v) ->
                ExportEncoding.json(k) + ":" + ExportEncoding.json(v)
            }
        )
    }

    fun end() = out.write("]")

    fun finish() {
        out.write("}")
        out.flush()
    }
}

class HistoryExporter(private val context: Context, private val db: PulseDb) {
    suspend fun export(uri: Uri, options: ExportOptions, progress: (String) -> Unit): ExportResult = withContext(Dispatchers.IO) {
        var stage: File? = null
        var success = false
        try {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.filter { it.name.startsWith("pulse-") && System.currentTimeMillis() - it.lastModified() > 86_400_000L }
                ?.forEach { it.delete() }
            val file = File.createTempFile("pulse-", ".tmp", dir)
            stage = file
            progress("Preparing local export…")
            val count = file.outputStream().buffered().use { writeSnapshot(it, options, progress) }
            currentCoroutineContext().ensureActive()
            progress("Writing selected file…")
            context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                file.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                    }
                    out.flush()
                }
            } ?: throw java.io.IOException("Document provider returned no output stream.")
            currentCoroutineContext().ensureActive()
            success = true
            ExportResult(count, file.length())
        } finally {
            stage?.delete()
            if (!success) runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
        }
    }

    internal suspend fun writeSnapshot(
        output: OutputStream,
        options: ExportOptions,
        progress: (String) -> Unit = {}
    ): Long = if (options.format == ExportFormat.CSV) {
        writeSessionsCsv(output, options.dualCellBattery, progress)
    } else {
        writeJsonBackup(output, options.dualCellBattery, progress)
    }

    private suspend fun writeSessionsCsv(output: OutputStream, dualCell: Boolean, progress: (String) -> Unit): Long {
        val jobContext = currentCoroutineContext()
        var count = 0L
        output.bufferedWriter(Charsets.UTF_8).use { out ->
            out.write(
                listOf(
                    "Start (UTC)", "End (UTC)", "Start %", "End %", "Source",
                    "Duration (min)", "Avg Power (W)", "Peak Power (W)", "Screen-off Avg (W)",
                    "Max Temp (C)", "Energy (Wh)", "Charger Setup", "End Reason"
                ).joinToString(",") { ExportEncoding.csv(it) }
            )
            out.write("\r\n")
            db.useReaderConnection { connection ->
                connection.withTransaction(Transactor.SQLiteTransactionType.DEFERRED) {
                    progress("Exporting charging sessions…")
                    val q = """
                        SELECT s.startWall, s.endWall, s.startLevel, s.endLevel, s.plug, s.durationMs,
                               CASE WHEN s.powerMs > 0 THEN s.energyWh * 3600000.0 / s.powerMs END,
                               s.peakW,
                               CASE WHEN s.screenOffPowerMs >= 60000 THEN s.screenOffEnergyWh * 3600000.0 / s.screenOffPowerMs END,
                               s.maxTemp,
                               CASE WHEN s.powerMs > 0 THEN s.energyWh END,
                               p.charger, p.cable, s.endReason, s.peakVoltageMv
                        FROM sessions s LEFT JOIN profiles p ON s.profileId = p.id
                        ORDER BY s.id
                    """.trimIndent()
                    usePrepared(q) { stmt ->
                        while (stmt.step()) {
                            jobContext.ensureActive()
                            val startWall = stmt.getLong(0)
                            val endWall = stmt.getLong(1)
                            val startLvl = if (stmt.isNull(2)) null else stmt.getLong(2)
                            val endLvl = if (stmt.isNull(3)) null else stmt.getLong(3)
                            val plug = stmt.getLong(4).toInt()
                            val durMin = String.format(Locale.US, "%.1f", stmt.getLong(5) / 60_000.0)
                            val peakVoltageMv = if (stmt.isNull(14)) null else stmt.getLong(14).toInt()
                            val mult = if (dualCell && peakVoltageMv != null && peakVoltageMv < 5_500) 2.0 else 1.0
                            val avgW = if (stmt.isNull(6)) null else String.format(Locale.US, "%.2f", stmt.getDouble(6) * mult)
                            val peakW = if (stmt.isNull(7)) null else String.format(Locale.US, "%.2f", stmt.getDouble(7) * mult)
                            val offW = if (stmt.isNull(8)) null else String.format(Locale.US, "%.2f", stmt.getDouble(8) * mult)
                            val maxT = if (stmt.isNull(9)) null else String.format(Locale.US, "%.1f", stmt.getDouble(9))
                            val energy = if (stmt.isNull(10)) null else String.format(Locale.US, "%.2f", stmt.getDouble(10) * mult)
                            val charger = if (stmt.isNull(11)) null else stmt.getText(11)
                            val cable = if (stmt.isNull(12)) null else stmt.getText(12)
                            val setup = when {
                                charger == null -> null
                                cable.isNullOrBlank() -> charger
                                else -> "$charger / $cable"
                            }
                            val reason = if (stmt.isNull(13)) "Active" else stmt.getText(13)
                            val row = listOf(
                                Instant.ofEpochMilli(startWall).toString(),
                                Instant.ofEpochMilli(endWall).toString(),
                                startLvl,
                                endLvl,
                                plugName(plug),
                                durMin,
                                avgW,
                                peakW,
                                offW,
                                maxT,
                                energy,
                                setup,
                                reason
                            )
                            out.write(row.joinToString(",") { ExportEncoding.csv(it) })
                            out.write("\r\n")
                            count++
                        }
                    }
                }
            }
            out.flush()
        }
        return count
    }

    private suspend fun writeJsonBackup(output: OutputStream, dualCell: Boolean, progress: (String) -> Unit): Long {
        val jobContext = currentCoroutineContext()
        val sink = JsonSink(output.bufferedWriter(Charsets.UTF_8))
        var count = 0L
        sink.begin("metadata", listOf("key", "value"))
        linkedMapOf(
            "format_version" to "1",
            "app_version" to BuildConfig.VERSION_NAME,
            "exported_utc" to Instant.now().toString(),
            "timezone_at_export" to ZoneId.systemDefault().id,
            "dual_cell_mode" to dualCell.toString()
        ).forEach { (k, v) -> sink.row(listOf(k, v)) }
        sink.end()
        sink.begin("app_settings", listOf("key", "value"))
        SettingsStore(context).exportBackup().forEach { (key, value) -> sink.row(listOf(key, value)) }
        sink.end()
        val tables = backupTablesFor(dualCell)
        db.useReaderConnection { connection ->
            connection.withTransaction(Transactor.SQLiteTransactionType.DEFERRED) {
                for (table in tables) {
                    jobContext.ensureActive()
                    progress("Backing up " + table.name.replace('_', ' ') + "…")
                    usePrepared(table.query) { stmt ->
                        val columns = (0 until stmt.getColumnCount()).map(stmt::getColumnName)
                        sink.begin(table.name, columns)
                        while (stmt.step()) {
                            jobContext.ensureActive()
                            sink.row(columns.indices.map { idx -> readValue(stmt, idx) })
                            count++
                        }
                        sink.end()
                    }
                }
            }
        }
        sink.finish()
        return count
    }

    private fun readValue(s: SQLiteStatement, i: Int): Any? = when (s.getColumnType(i)) {
        1 -> s.getLong(i)
        2 -> s.getDouble(i)
        3 -> s.getText(i)
        5 -> null
        else -> if (s.isNull(i)) null else s.getText(i)
    }
}
