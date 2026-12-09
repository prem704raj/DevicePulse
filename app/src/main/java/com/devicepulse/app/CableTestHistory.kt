package com.devicepulse.app

import android.content.Intent
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Entity(tableName = "cable_tests")
data class CableTestRecord(
    @PrimaryKey val completedAtWall: Long,
    val peakW: Double,
    val avgW: Double,
    val minW: Double,
    val stabilityPct: Int,
    val startTempC: Double?,
    val endTempC: Double?,
    val avgMa: Double?,
    val plug: Int?,
    val sampleCount: Int,
    val startLevel: Int?,
    val endLevel: Int?,
    val durationMs: Long,
    val screenOnSamples: Int,
    val dualCell: Boolean,
    val currentUnitMode: String,
    val invertSign: Boolean,
    val verdictLabel: String,
    val charger: String = "",
    val cable: String = ""
) {
    fun result() = CableTestResult(peakW, avgW, minW, stabilityPct, startTempC, endTempC,
        if (startTempC != null && endTempC != null) endTempC - startTempC else null,
        avgMa, plug, sampleCount, completedAtWall, verdictLabel)

    companion object {
        fun from(result: CableTestResult, readings: List<Reading>, p: Preferences) = CableTestRecord(
            result.completedAtWall, result.peakW, result.avgW, result.minW, result.stabilityPct,
            result.startTempC, result.endTempC, result.avgMa, result.plug, result.sampleCount,
            readings.firstOrNull()?.level, readings.lastOrNull()?.level,
            (readings.lastOrNull()?.elapsed ?: 0L) - (readings.firstOrNull()?.elapsed ?: 0L),
            readings.count { it.screenOn }, p.dualCellBattery, p.currentUnitMode, p.invertCurrentSign,
            result.verdictLabel
        )
    }
}

@Composable
internal fun CableTestHistoryPanel(records: List<CableTestRecord>, tempUnit: String, delete: (Long) -> Unit) {
    val context = LocalContext.current
    var page by rememberSaveable { mutableIntStateOf(0) }
    var deleting by remember { mutableStateOf<CableTestRecord?>(null) }
    val lastPage = (records.size - 1).coerceAtLeast(0) / 10
    val current = page.coerceIn(0, lastPage)
    PulseSection("Saved test history", subtitle = "Tests are saved automatically with their measurement conditions")
    if (records.isEmpty()) PulseNote("Complete a charging test to save its result here. Results remain after restarting the app.")
    records.drop(current * 10).take(10).forEach { record ->
        PulseCard {
            Text(record.charger.ifBlank { "Unnamed charging setup" }, style = MaterialTheme.typography.titleMedium)
            if (record.cable.isNotBlank()) Text(record.cable, style = MaterialTheme.typography.bodySmall)
            Text(timestamp(record.completedAtWall), style = MaterialTheme.typography.labelMedium)
            MetricGrid(listOf("Average" to num(record.avgW, "W"), "Peak" to num(record.peakW, "W")))
            Text("${record.durationMs / 1000}s observed · Temperature change ${CableTestMath.formatTempDelta(record.result().tempDeltaC, tempUnit)}", style = MaterialTheme.typography.bodySmall)
            Text("Battery ${record.startLevel ?: "—"}% → ${record.endLevel ?: "—"}% · ${record.sampleCount} valid readings · ${record.stabilityPct}% stability", style = MaterialTheme.typography.bodySmall)
            Text("${plugName(record.plug)} · ${record.currentUnitMode} current · ${if (record.dualCell) "2S" else "Standard"} · ${record.screenOnSamples} screen-on samples", style = MaterialTheme.typography.bodySmall)
            PulseNote("Compare tests at similar battery level, temperature and screen activity. These results measure net battery power.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, CableTestMath.formatShareText(record.result(), tempUnit) + "\nSetup: ${record.charger} / ${record.cable}\nBattery: ${record.startLevel}% to ${record.endLevel}%")
                    }
                    runCatching { context.startActivity(Intent.createChooser(intent, "Share saved test")) }
                }) { Text("Share") }
                TextButton(onClick = { deleting = record }) { Text("Delete test") }
            }
        }
    }
    if (records.size > 10) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { page = current - 1 }, enabled = current > 0) { Text("Previous") }
        Text("${current + 1}/${lastPage + 1}")
        OutlinedButton(onClick = { page = current + 1 }, enabled = current < lastPage) { Text("Next") }
    }
    deleting?.let { target -> AlertDialog(
        onDismissRequest = { deleting = null }, title = { Text("Delete saved test?") },
        text = { Text("Remove the test from ${timestamp(target.completedAtWall)}? Charger profiles and charging sessions are kept.") },
        confirmButton = { TextButton(onClick = { delete(target.completedAtWall); deleting = null }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
    ) }
}
