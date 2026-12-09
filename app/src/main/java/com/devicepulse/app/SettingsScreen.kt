package com.devicepulse.app

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun SettingsScreen(
    vm: PulseViewModel,
    p: Preferences,
    reading: Reading?,
    active: Boolean,
    notificationGranted: Boolean,
    unrestrictedBattery: Boolean,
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
    var showCalibrateDialog by rememberSaveable { mutableStateOf(false) }

    val state by vm.export.collectAsState()
    val jsonExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri, ExportOptions(ExportFormat.JSON, dualCellBattery = p.dualCellBattery))
    }
    val csvExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.export(uri, ExportOptions(ExportFormat.CSV, dualCellBattery = p.dualCellBattery))
    }
    val jsonRestore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.previewImport(uri)
    }
    val ringtonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val picked = result.data?.let {
                IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            }
            vm.save(p.copy(alarmSoundUri = picked?.toString()))
        }
    }

    val is24h = android.text.format.DateFormat.is24HourFormat(context)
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
        PulseHeading(
            stringResource(R.string.screen_settings_title),
            stringResource(R.string.screen_settings_subtitle)
        )

        PulseCard {
            PulseSection("Monitoring", subtitle = "Background recording & status bar")
            ToggleRow("Background recording", active, "Logs battery, charging speed & deep sleep") { vm.toggle() }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Charging sampling interval · ${p.intervalSec}s", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("5", "15", "30", "60"), p.intervalSec.toString()) {
                vm.save(p.copy(intervalSec = it.toIntOrNull() ?: p.intervalSec))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Status bar icon", style = MaterialTheme.typography.titleSmall)
            Choices(listOf("App", "Percent", "Temp"), p.statusIconMode) { vm.save(p.copy(statusIconMode = it)) }
            PulseNote("Shows live battery % or temp in the notification bar while recording. Screen-off sampling uses 30s+ intervals to save battery.")
        }

        PulseCard {
            PulseSection("Alarms & Quiet Hours", subtitle = "Charge alerts dismiss automatically when unplugged")
            ToggleRow("High charge alert · $draftCharge%", p.chargeAlert, "Remind to unplug while charging") {
                vm.save(p.copy(chargeAlert = it))
            }
            Choices(listOf("80% alert", "90% alert", "100% alert"), if (p.chargeAlert) "${p.chargeLimit}% alert" else "") { preset ->
                val target = preset.substringBefore('%').toInt()
                draftCharge = target
                vm.save(p.copy(chargeLimit = target, chargeAlert = true))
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
            ToggleRow(
                "Audible charge alarm (ring continuously)",
                p.audibleChargeAlarm,
                "Plays alarm sound until you tap Stop Alarm or unplug the charger"
            ) {
                vm.save(p.copy(audibleChargeAlarm = it))
            }
            ToggleRow(
                "Alarm vibration",
                p.chargeAlarmVibrate,
                "Vibrate continuously alongside the audible charge alarm"
            ) {
                vm.save(p.copy(chargeAlarmVibrate = it))
            }
            ToggleRow(
                stringResource(R.string.alarm_fade_in_title),
                p.alarmFadeIn,
                stringResource(R.string.alarm_fade_in_subtitle)
            ) {
                vm.save(p.copy(alarmFadeIn = it))
            }
            val defaultAlarmLabel = stringResource(R.string.alarm_sound_default)
            val currentToneTitle = remember(p.alarmSoundUri, defaultAlarmLabel) {
                ChargeAlarmPlayer.resolveSoundTitle(context, p.alarmSoundUri, defaultAlarmLabel)
            }
            val alarmSoundTitle = stringResource(R.string.alarm_sound_title)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(alarmSoundTitle, style = MaterialTheme.typography.titleSmall)
                    Text(
                        currentToneTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (p.alarmSoundUri != null) {
                    TextButton(
                        onClick = { vm.save(p.copy(alarmSoundUri = null)) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("reset_alarm_sound_button")
                    ) { Text(stringResource(R.string.btn_reset)) }
                }
                OutlinedButton(
                    onClick = {
                        val existing = p.alarmSoundUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, alarmSoundTitle)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            putExtra(
                                RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                            )
                            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existing)
                        }
                        runCatching { ringtonePicker.launch(intent) }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("pick_alarm_sound_button")
                ) { Text(stringResource(R.string.alarm_sound_pick)) }
            }
            val activeAlarm by vm.activeAlarm.collectAsState()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        vm.testChargeAlarm(
                            vibrate = p.chargeAlarmVibrate,
                            fadeIn = p.alarmFadeIn,
                            soundUri = p.alarmSoundUri
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("test_alarm_button")
                ) { Text(stringResource(R.string.alarm_test_button)) }
                if (activeAlarm != null) {
                    Button(
                        onClick = vm::stopActiveAlarm,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("settings_stop_alarm_button")
                    ) { Text(stringResource(R.string.btn_stop_alarm)) }
                }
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
            ToggleRow("Unusual idle drain", p.unusualDrainAlert, "Learn your normal idle use, then quietly warn about sustained higher drain. Requires monitoring and several recorded days; respects quiet hours.") {
                vm.save(p.copy(unusualDrainAlert = it))
            }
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
                        runCatching {
                            TimePickerDialog(
                                context,
                                { _, h, m -> vm.save(p.copy(quietStartMin = h * 60 + m)) },
                                p.quietStartMin / 60,
                                p.quietStartMin % 60,
                                is24h
                            ).show()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Start: ${QuietHours.formatMinutes(p.quietStartMin)}") }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            TimePickerDialog(
                                context,
                                { _, h, m -> vm.save(p.copy(quietEndMin = h * 60 + m)) },
                                p.quietEndMin / 60,
                                p.quietEndMin % 60,
                                is24h
                            ).show()
                        }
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
            Choices(listOf("4000", "5000", "5500", "6000", "7000", "8000"), design) { preset ->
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
            ToggleRow(
                "Silicon-carbon battery (report note)",
                p.siliconCarbonBattery,
                "Manual report label only; does not alter sensor measurements."
            ) {
                vm.save(p.copy(siliconCarbonBattery = it))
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
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("OEM current sensor unit", style = MaterialTheme.typography.titleSmall)
            val currentUnitChoice = when (p.currentUnitMode) {
                "uA" -> "Force µA"
                "mA" -> "Force mA"
                else -> "Auto"
            }
            Choices(listOf("Auto", "Force µA", "Force mA"), currentUnitChoice) { chosen ->
                val mode = when (chosen) {
                    "Force µA" -> "uA"
                    "Force mA" -> "mA"
                    else -> "Auto"
                }
                vm.applyCurrentCalibration(mode, p.invertCurrentSign)
            }
            ToggleRow(
                "Invert current polarity",
                p.invertCurrentSign,
                "Flip +/- sign for OEM kernels that report negative current while charging"
            ) {
                vm.applyCurrentCalibration(p.currentUnitMode, it)
            }
            OutlinedButton(
                onClick = { showCalibrateDialog = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_calibrate_current_button")
            ) { Text("Calibrate Current (Auto-Check)") }
            PulseNote("Auto preserves Android’s documented µA units. Low magnitude does not identify an OEM unit. Only select Force mA or invert polarity after checking your device’s sensor behavior.")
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
                onClick = { runCatching { jsonExport.launch("ChargeMonitor-backup-${LocalDate.now()}.json") } },
                enabled = !state.running,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save JSON Backup") }
            OutlinedButton(
                onClick = { runCatching { csvExport.launch("ChargeMonitor-sessions-${LocalDate.now()}.csv") } },
                enabled = !state.running,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Export Sessions (CSV)") }
            OutlinedButton(
                onClick = { runCatching { jsonRestore.launch(arrayOf("application/json", "text/plain", "*/*")) } },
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
            val usageGranted by vm.rangeReport.collectAsState()
            PulseSection(
                "Permissions & Privacy",
                subtitle = "Charge Monitor v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
            )
            Text("Notifications: ${if (notificationGranted) "Allowed" else "Disabled"}")
            Text("Background battery restriction: ${if (unrestrictedBattery) "Unrestricted" else "Standard / Optimized"}")
            Text("Usage Access: ${if (usageGranted.usageAccessGranted) "Allowed" else "Not enabled"}")
            OutlinedButton(onClick = requestNotifications, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("permission_setup_button")) { Text("Review feature permissions") }
            PrivacyNotice()
        }
    }

    val pendingRestore by vm.pendingRestore.collectAsState()
    pendingRestore?.let { pending ->
        var includeSettings by remember(pending) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = vm::dismissRestore, title = { Text("Review backup before restoring") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pending.preview.counts.forEach { (table, count) -> Text("${if (table == "discharge_history") "Between-charge periods" else table.replace('_', ' ')}: $count") }
                Text("History is merged without deleting local records. Exact duplicates are skipped. For overlapping days, the summary with more recorded coverage is kept.", style = MaterialTheme.typography.bodySmall)
                if (pending.preview.hasSettings) ToggleRow("Restore settings and self-test results", includeSettings) { includeSettings = it }
                Text("Custom ringtone access must be selected again on this device.", style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { Button(onClick = { vm.confirmRestore(includeSettings) }, enabled = !active) { Text("Restore") } },
            dismissButton = { TextButton(onClick = vm::dismissRestore) { Text("Cancel") } }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear local history?") },
            text = { Text("Delete all recorded battery samples, charging sessions, between-charge periods, saved tests, and summaries? Saved chargers and settings stay intact.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    vm.clearHistory()
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }

    if (showCalibrateDialog) {
        val hint = remember(reading?.rawCurrent, reading?.plug, reading?.status, reading?.level, reading?.scaleObservation, p) {
            CurrentCalibration.detectMismatch(
                rawCurrent = reading?.rawCurrent,
                plug = reading?.plug,
                status = reading?.status,
                preferences = p,
                level = reading?.level,
                observation = reading?.scaleObservation ?: CurrentScaleObservation()
            )
        }
        AlertDialog(
            onDismissRequest = { showCalibrateDialog = false },
            title = { Text("Current Sensor Calibration") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Raw sensor: ${reading?.rawCurrent?.toString() ?: "Unavailable"} · Plug: ${plugName(reading?.plug)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Calibrated: ${num(reading?.displayCurrentMa(p.dualCellBattery), "mA", 0)} · ${num(reading?.displayPowerW(p.dualCellBattery), "W")}",
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (hint != null) {
                        Text(hint.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                        Text(hint.detail, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            "No mismatch rule was triggered. This does not independently verify the unit or polarity setting.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                if (hint != null) {
                    Button(
                        onClick = {
                            vm.applyCurrentCalibration(hint.suggestedUnitMode, hint.suggestedInvertSign)
                            showCalibrateDialog = false
                        }
                    ) { Text(if (hint.suggestedUnitMode == "mA") "Use mA override" else "Invert polarity") }
                } else {
                    TextButton(onClick = { showCalibrateDialog = false }) { Text("Done") }
                }
            },
            dismissButton = {
                if (p.currentUnitMode != "Auto" || p.invertCurrentSign) {
                    TextButton(
                        onClick = {
                            vm.applyCurrentCalibration("Auto", false)
                            showCalibrateDialog = false
                        }
                    ) { Text("Reset to Auto") }
                } else if (hint != null) {
                    TextButton(onClick = { showCalibrateDialog = false }) { Text("Cancel") }
                }
            }
        )
    }
}
