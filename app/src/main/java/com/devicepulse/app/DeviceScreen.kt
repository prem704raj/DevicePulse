package com.devicepulse.app

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun DeviceScreen(
    vm: PulseViewModel,
    reading: Reading?,
    sessions: List<Session> = emptyList(),
    preferences: Preferences = Preferences()
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        DeviceSpecsBody(vm = vm, reading = reading, sessions = sessions, preferences = preferences, showHeading = true)
    }
}

@Composable
internal fun DeviceSpecsBody(
    vm: PulseViewModel,
    reading: Reading?,
    sessions: List<Session> = emptyList(),
    preferences: Preferences = Preferences(),
    showHeading: Boolean = false
) {
    val context = LocalContext.current
    val hwState by vm.hardware.collectAsState()
    LaunchedEffect(Unit) { vm.refreshHardware() }
    var shortcutNotice by remember { mutableStateOf<String?>(null) }

    fun openSystemSettings(action: String, fallbackLabel: String) {
        shortcutNotice = null
        if (runCatching { context.startActivity(Intent(action)) }.isFailure) {
            shortcutNotice = "Open Android Settings → $fallbackLabel manually."
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                if (showHeading) {
                    PulseHeading("Device", "Model, RAM, storage, display & battery hardware")
                } else {
                    PulseSection("Device Specifications", subtitle = "Model, RAM, storage, display & battery hardware")
                }
            }
            val currentHw = hwState
            if (currentHw != null) {
                TextButton(onClick = {
                    val cap = CapacityEstimator.estimate(
                        sessions,
                        partialMode = preferences.partialCapacityMode,
                        dualCell = preferences.dualCellBattery
                    )
                    val report = DeviceInspector.formatShareReport(currentHw, reading, cap, preferences.dualCellBattery)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Charge Monitor Report — ${currentHw.model}")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share summary")) }
                        .onFailure { shortcutNotice = "Unable to open share menu on this device." }
                }) { Text("Share") }
            }
            if (showHeading) {
                TextButton(onClick = { vm.refreshHardware() }) { Text("Refresh") }
            }
        }
        shortcutNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

        val hw = hwState
        if (hw == null) {
            PulseCard {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Loading device summary…")
            }
            return
        }

        PulseCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PulseIcon("device", Modifier.size(48.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(hw.model, style = MaterialTheme.typography.headlineSmall)
                    Text("${hw.manufacturer} · ${hw.soc}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PulseStatus("Android ${hw.androidRelease}", true)
                        PulseStatus("${hw.cpuCores} cores", false)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PulseSection("System & Uptime") }
            TextButton(onClick = { openSystemSettings(Settings.ACTION_DEVICE_INFO_SETTINGS, "About phone") }) { Text("About phone →") }
        }
        DetailRows(
            listOf(
                "Android version" to "${hw.androidRelease} · API ${hw.apiLevel}",
                "Security patch" to hw.securityPatch,
                "Processor / Hardware" to "${hw.soc} (${hw.hardware})",
                "Active uptime" to duration(hw.uptimeMs),
                "Deep sleep (boot)" to duration(hw.deepSleepMs)
            )
        )

        PulseSection("Memory & Storage")
        val ramUsedRatio = if (hw.ramTotalBytes > 0) ((hw.ramTotalBytes - hw.ramAvailBytes).toFloat() / hw.ramTotalBytes).coerceIn(0f, 1f) else 0f
        val storageUsedRatio = if (hw.storageTotalBytes > 0) ((hw.storageTotalBytes - hw.storageAvailBytes).toFloat() / hw.storageTotalBytes).coerceIn(0f, 1f) else 0f
        PulseCard {
            Text("RAM: ${num(hw.ramAvailBytes / 1073741824.0, "GiB")} free of ${num(hw.ramTotalBytes / 1073741824.0, "GiB")}", style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { ramUsedRatio }, modifier = Modifier.fillMaxWidth().height(7.dp))
            Row(
                Modifier.fillMaxWidth().clickable { openSystemSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage") },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Internal Storage: ${num(hw.storageAvailBytes / 1073741824.0, "GiB")} free of ${num(hw.storageTotalBytes / 1073741824.0, "GiB")}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium
                )
                PulseGlyph("arrow", Modifier.size(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LinearProgressIndicator(progress = { storageUsedRatio }, modifier = Modifier.fillMaxWidth().height(7.dp))
        }

        PulseSection("Battery & Thermal")
        DetailRows(
            listOfNotNull(
                "Battery condition" to healthName(reading?.health),
                "Thermal status" to thermalName(reading?.thermal),
                reading?.technology?.let { "Technology" to it },
                reading?.cycleCount?.let { "OS cycles" to it.toString() },
                reading?.chargingPolicy?.takeIf { it > 1 }?.let { "Charging policy" to BatterySource.chargingPolicyLabel(it) }
            )
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { openSystemSettings("android.intent.action.POWER_USAGE_SUMMARY", "Battery usage") },
                modifier = Modifier.weight(1f)
            ) { Text("OS Battery usage") }
            OutlinedButton(
                onClick = { openSystemSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS, "Battery Saver") },
                modifier = Modifier.weight(1f)
            ) { Text("Battery Saver") }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PulseSection("Display") }
            TextButton(onClick = { openSystemSettings(Settings.ACTION_DISPLAY_SETTINGS, "Display") }) { Text("Display →") }
        }
        DetailRows(
            listOfNotNull(
                "Resolution" to "${hw.widthPx} × ${hw.heightPx} (${hw.densityDpi} dpi)",
                "Refresh rate" to if (hw.refreshRateHz > 0f) "${hw.refreshRateHz.roundToInt()} Hz" else "Unavailable",
                hw.supportedRefreshRatesHz.takeIf { it.size > 1 }?.let { "Supported modes" to it.joinToString(" / ") { m -> "${m}Hz" } },
                hw.hdrSupported?.let { "HDR formats" to it }
            )
        )
    }
}
