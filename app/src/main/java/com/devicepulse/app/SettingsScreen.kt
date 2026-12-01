package com.devicepulse.app

import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun SettingsScreen(
    vm: PulseViewModel,
    p: Preferences,
    active: Boolean,
    notificationGranted: Boolean,
    onClose: () -> Unit,
    requestNotifications: () -> Unit
) {
    val context = LocalContext.current
    var design by rememberSaveable(p.designCapacityMah) { mutableStateOf(p.designCapacityMah?.toString() ?: "") }
    var draftCharge by remember(p.chargeLimit) { mutableIntStateOf(p.chargeLimit) }
    var draftLow by remember(p.lowBatteryLimit) { mutableIntStateOf(p.lowBatteryLimit) }
    var draftHeat by remember(p.heatLimit) { mutableIntStateOf(p.heatLimit) }
    var draftCold by remember(p.coldLimit) { mutableIntStateOf(p.coldLimit) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    val state by vm.export.collectAsState()
    val jsonExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri, ExportOptions(ExportFormat.JSON))
    }
    val csvExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.export(uri, ExportOptions(ExportFormat.CSV))
    }
    val jsonRestore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }

    val is24h = android.text.format.DateFormat.is24HourFormat(context)
    val unrestricted = remember(context) { DeviceInspector.isBatteryUnrestricted(context) }
    val tempSuffix = Measurements.tempSuffix(p.tempUnit)
    fun fmtThresh(tempC: Int): String {
        val v = Measurements.displayTemp(tempC.toDouble(), p.tempUnit) ?: tempC.toDouble()
        return "${String.format(Locale.getDefault(), "%.0f", v)}$tempSuffix"
    }

    BackHandler { onClose() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TextButton(onClick = onClose) { Text("← Back to app") }
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        PulseCard {
            PulseSection("Monitoring", subtitle = "Background recording & status bar")
            ToggleRow("Background recording", active, "Logs battery, charging speed & deep sleep") { vm.toggle() }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Charging sampling interval · ${p.intervalSec}s", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("5", "15", "30", "60"), p.intervalSec.toString()) { vm.save(p.copy(intervalSec = it.toInt())) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Status bar icon", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("App", "Percent", "Temp"), p.statusIconMode) { vm.save(p.copy(statusIconMode = it)) }
            PulseNote("Shows live battery % or temp in the notification bar while recording. Screen-off sampling uses 30s+ intervals to save battery.")
        }

        PulseCard {
            PulseSection("Alarms & Quiet Hours", subtitle = "Charge alerts dismiss automatically when unplugged")
            if (!notificationGranted) {
                PulseNote("Notifications are currently disabled.")
                OutlinedButton(onClick = requestNotifications) { Text("Allow notifications") }
            }
            ToggleRow("High charge alert · $draftCharge%", p.chargeAlert, "Remind to unplug while charging") {
                vm.save(p.copy(chargeAlert = it))
            }
            Slider(
                value = draftCharge.toFloat(),
                onValueChange = { draftCharge = it.roundToInt().coerceIn(50, 100) },
                onValueChangeFinished = { vm.save(p.copy(chargeLimit = draftCharge)) },
                valueRange = 50f..100f
            )
            ToggleRow("Repeat charge alert every 60s", p.repeatChargeAlert, "Keeps reminding at threshold until unplugged") {
                vm.save(p.copy(repeatChargeAlert = it))
            }
            ToggleRow("100% Full charge alert", p.fullAlert, "Notify when Android reports charging complete") {
                vm.save(p.copy(fullAlert = it))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow("Low battery alert · $draftLow%", p.lowBatteryAlert, "Warn before deep discharge") {
                vm.save(p.copy(lowBatteryAlert = it))
            }
            Slider(
                value = draftLow.toFloat(),
                onValueChange = { draftLow = it.roundToInt().coerceIn(5, 40) },
                onValueChangeFinished = { vm.save(p.copy(lowBatteryLimit = draftLow)) },
                valueRange = 5f..40f
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow("High temperature alert · ${fmtThresh(draftHeat)}", p.heatAlert, "Warn when battery runs hot") {
                vm.save(p.copy(heatAlert = it))
            }
            Slider(
                value = draftHeat.toFloat(),
                onValueChange = { draftHeat = it.roundToInt().coerceIn(30, 55) },
                onValueChangeFinished = { vm.save(p.copy(heatLimit = draftHeat)) },
                valueRange = 30f..55f
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow("Cold battery alert · ${fmtThresh(draftCold)}", p.coldAlert, "Warn before cold charging") {
                vm.save(p.copy(coldAlert = it))
            }
            Slider(
                value = draftCold.toFloat(),
                onValueChange = { draftCold = it.roundToInt().coerceIn(0, 15) },
                onValueChangeFinished = { vm.save(p.copy(coldLimit = draftCold)) },
                valueRange = 0f..15f
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow(
                "Quiet hours",
                p.quietHoursEnabled,
                "Silence alerts from ${QuietHours.formatMinutes(p.quietStartMin)} to ${QuietHours.formatMinutes(p.quietEndMin)}"
            ) {
                vm.save(p.copy(quietHoursEnabled = it))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, h, m -> vm.save(p.copy(quietStartMin = h * 60 + m)) },
                            p.quietStartMin / 60,
                            p.quietStartMin % 60,
                            is24h
                        ).show()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Start: ${QuietHours.formatMinutes(p.quietStartMin)}") }
                OutlinedButton(
                    onClick = {
                        TimePickerDialog(
                            context,
                            { _, h, m -> vm.save(p.copy(quietEndMin = h * 60 + m)) },
                            p.quietEndMin / 60,
                            p.quietEndMin % 60,
                            is24h
                        ).show()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("End: ${QuietHours.formatMinutes(p.quietEndMin)}") }
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .putExtra(Settings.EXTRA_CHANNEL_ID, "alerts")
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Sound, vibration & pop-up style") }
        }

        PulseCard {
            PulseSection("Battery Setup", subtitle = "Rated capacity & calibration")
            Text("Common presets (mAh)", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("4000", "4500", "5000", "5500", "6000"), design) { preset ->
                design = preset
                vm.save(p.copy(designCapacityMah = preset.toIntOrNull()))
            }
            OutlinedTextField(
                value = design,
                onValueChange = { design = it.filter(Char::isDigit).take(5) },
                label = { Text("Design capacity (mAh)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = design.isNotEmpty() && design.toIntOrNull()?.let { it in 500..40000 } != true
            )
            Button(
                onClick = { vm.save(p.copy(designCapacityMah = design.toIntOrNull())) },
                enabled = design.isEmpty() || design.toIntOrNull()?.let { it in 500..40000 } == true
            ) { Text("Save capacity") }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow(
                "Dual-cell (2S) battery",
                p.dualCellBattery,
                "Double reported mAh & single-cell mA on dual-cell phones; preserves pack Watts above 5.5 V"
            ) {
                vm.save(p.copy(dualCellBattery = it))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Health calibration mode", style = MaterialTheme.typography.titleSmall)
            Choices(
                listOf("Standard (≥40%)", "Partial (≥20%)"),
                if (p.partialCapacityMode) "Partial (≥20%)" else "Standard (≥40%)"
            ) { choice ->
                vm.save(p.copy(partialCapacityMode = choice.startsWith("Partial")))
            }
            PulseNote("Use Partial (>=20%) mode if Android's 80% charging limit caps your sessions.")
        }

        PulseCard {
            PulseSection("Units, Theme & Widgets")
            Text("Temperature unit", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("Celsius (°C)", "Fahrenheit (°F)"), if (p.tempUnit == "F") "Fahrenheit (°F)" else "Celsius (°C)") {
                vm.save(p.copy(tempUnit = if (it.contains("F")) "F" else "C"))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Home widget style", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("Dark", "Light", "Transparent"), p.widgetTheme) {
                vm.save(p.copy(widgetTheme = it))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("App theme", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("System", "Light", "Dark"), p.theme) { vm.save(p.copy(theme = it)) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ToggleRow("Material You dynamic color", p.dynamicColor, "Match wallpaper accent colors") {
                    vm.save(p.copy(dynamicColor = it))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ToggleRow("AMOLED pure black", p.amoledDark, "True #000000 background in dark mode") {
                vm.save(p.copy(amoledDark = it))
            }
        }

        PulseCard {
            PulseSection("Backup & History", subtitle = "Restorable JSON backup & session spreadsheet")
            Button(
                onClick = { jsonExport.launch("DevicePulse-backup-${LocalDate.now()}.json") },
                enabled = !state.running,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save JSON Backup") }
            OutlinedButton(
                onClick = { csvExport.launch("DevicePulse-sessions-${LocalDate.now()}.csv") },
                enabled = !state.running,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Export Sessions (CSV)") }
            OutlinedButton(
                onClick = { jsonRestore.launch(arrayOf("application/json", "text/plain", "*/*")) },
                enabled = !state.running && !active,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Restore from JSON Backup") }
            OutlinedButton(
                onClick = { confirmClear = true },
                enabled = !active && !state.running,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Clear local history") }
            if (active) Text("Stop background recording before restoring or clearing history.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.running) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedButton(onClick = vm::cancelExport) { Text("Cancel") }
            }
            state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
        }

        PulseCard {
            PulseSection("Permissions & Privacy", subtitle = "DevicePulse ${BuildConfig.VERSION_NAME}")
            Text("Notifications: ${if (notificationGranted) "Allowed" else "Disabled"}")
            OutlinedButton(onClick = requestNotifications, modifier = Modifier.fillMaxWidth()) { Text("Manage notifications") }
            Text("Background battery restriction: ${if (unrestricted) "Unrestricted" else "Standard / Optimized"}")
            OutlinedButton(
                onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Open battery optimization settings") }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PrivacyNotice()
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear local history?") },
            text = { Text("Delete all recorded battery samples, charging sessions, and summaries? Saved chargers and settings stay intact.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearHistory()
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}
