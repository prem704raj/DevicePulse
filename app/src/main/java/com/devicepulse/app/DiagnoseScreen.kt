package com.devicepulse.app

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiagnoseScreen(
    vm: PulseViewModel,
    reading: Reading?,
    days: List<Daily>?,
    sessions: List<Session>,
    profiles: List<ChargerProfile>,
    attributed: List<Session>,
    dischargeCycle: DischargeCycle?,
    liveMeter: LiveWindowStats?,
    preferences: Preferences,
    outcomes: Map<HardwareTestId, HardwareTestOutcome>,
    initialMode: String = "Phone Health",
    onOpenLive: () -> Unit,
    onOpenChargers: () -> Unit
) {
    val context = LocalContext.current
    val hw by vm.hardware.collectAsState()
    LaunchedEffect(Unit) { vm.refreshHardware() }

    val scrollState = rememberScrollState()
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    LaunchedEffect(initialMode) { mode = initialMode }
    var selectedSymptom by remember { mutableStateOf<SymptomCheckResult?>(null) }
    var activeTest by rememberSaveable { mutableStateOf<HardwareTestId?>(null) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val today = remember(days, reading?.wall) {
        val dayKey = DailyMath.day(reading?.wall ?: System.currentTimeMillis())
        days?.firstOrNull { it.day == dayKey }
    }
    val symptoms = remember(reading, hw, today, dischargeCycle, liveMeter, sessions, preferences) {
        SymptomTroubleshooter.evaluateAll(
            reading = reading,
            hardware = hw,
            today = today,
            dischargeCycle = dischargeCycle,
            liveMeter = liveMeter,
            sessions = sessions,
            preferences = preferences
        )
    }
    val capacity = remember(sessions, preferences.partialCapacityMode, preferences.dualCellBattery) {
        CapacityEstimator.estimate(sessions, preferences.partialCapacityMode, preferences.dualCellBattery)
    }
    val bestCharger = remember(profiles, attributed, preferences.dualCellBattery) {
        listOf(1, 2, 4)
            .flatMap { plug -> Comparisons.benchmark(profiles, attributed, plug, strictStandard = true, dualCell = preferences.dualCellBattery) }
            .filter { it.medianW != null }
            .maxByOrNull { it.medianW ?: -1.0 }
    }

    val healthySymptoms = symptoms.count { it.severity == SymptomSeverity.GOOD }
    val issueSymptoms = symptoms.count { it.severity == SymptomSeverity.ISSUE }
    val passedTests = HardwareTestId.entries.count { outcomes[it]?.status == TestStatus.PASSED }
    val issueTests = HardwareTestId.entries.count { outcomes[it]?.status == TestStatus.ISSUE }

    fun openSystemSettings(action: String, fallbackLabel: String) {
        notice = null
        if (runCatching { context.startActivity(Intent(action)) }.isFailure) {
            notice = "Open Android Settings → $fallbackLabel manually."
        }
    }

    fun shareCertificate() {
        notice = null
        val report = DiagnosticCertificate.buildReport(
            hw = hw,
            reading = reading,
            capacity = capacity,
            bestCharger = bestCharger,
            symptoms = symptoms,
            outcomes = outcomes,
            preferences = preferences
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Charge Monitor Self-Test Report — ${hw?.model ?: "Android"}")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share Self-Test Report")) }
            .onFailure { notice = "Unable to open share menu on this device." }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(scrollState).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                PulseHeading(
                    stringResource(R.string.screen_tools_title),
                    stringResource(R.string.screen_tools_subtitle)
                )
            }
            TextButton(onClick = { vm.refreshHardware() }) { Text(stringResource(R.string.btn_refresh)) }
        }

        Choices(
            options = listOf("Phone Health", "Device Specs"),
            current = mode,
            change = { mode = it }
        )

        notice?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        if (mode == "Device Specs") {
            DeviceSpecsBody(
                vm = vm,
                reading = reading,
                sessions = sessions,
                preferences = preferences,
                showHeading = false
            )
        } else {
            PulseCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PulseIcon("diagnose", Modifier.size(44.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            when {
                                issueSymptoms > 0 || issueTests > 0 -> "Attention recommended"
                                healthySymptoms >= 4 && passedTests == HardwareTestId.entries.size -> "Self-checks completed"
                                else -> "Offline diagnostic readiness"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "$healthySymptoms/${symptoms.size} checks healthy · $passedTests/${HardwareTestId.entries.size} user-assisted tests passed",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PulseStatus("Temp ${num(reading?.displayTemp(preferences.tempUnit), Measurements.tempSuffix(preferences.tempUnit))}", (reading?.temperatureC ?: 0.0) < 38.0)
                    PulseStatus("Thermal ${thermalName(reading?.thermal)}", (reading?.thermal ?: 0) == 0)
                    hw?.let {
                        val freeGb = it.storageAvailBytes / 1073741824.0
                        PulseStatus("Storage ${num(freeGb, "GiB")} free", it.storageTotalBytes > 0 && it.storageAvailBytes * 100 / it.storageTotalBytes >= 15)
                    }
                    PulseStatus("Local checks", true)
                }
                Button(
                    onClick = ::shareCertificate,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("share_certificate_button")
                ) {
                    Text("Share Offline Self-Test Report")
                }
            }

            PulseSection(
                title = "Solve a Mobile Problem",
                subtitle = "Tap any symptom for observed indicators & suggested next steps",
                infoText = "Evaluates live battery power, bypass/80%-cap state, thermal throttling, deep-sleep drain, RAM/storage pressure, and estimated capacity and reported cycle counts completely offline."
            )

            PulseCard {
                symptoms.forEachIndexed { idx, item ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SymptomRow(item) { selectedSymptom = item }
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    PulseSection(
                        title = "Hardware Self-Tests",
                        subtitle = "Zero extra permissions · Used-phone & repair check"
                    )
                }
                if (outcomes.values.any { it.status != TestStatus.UNTESTED }) {
                    TextButton(
                        onClick = { confirmReset = true },
                        modifier = Modifier.testTag("reset_hardware_tests_button")
                    ) { Text("Reset") }
                }
            }

            PulseCard {
                HardwareTestId.entries.forEachIndexed { idx, id ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val outcome = outcomes[id] ?: HardwareTestOutcome()
                    HardwareTestRow(id = id, outcome = outcome) { activeTest = id }
                }
            }

            PulseNote("Hardware checks run locally without internet, camera, microphone or location permissions. Sensor listeners stop immediately when you close a test.")
        }
    }

    selectedSymptom?.let { item ->
        AlertDialog(
            onDismissRequest = { selectedSymptom = null },
            title = { Text(item.title) },
            text = {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SeverityPill(item.severity)
                    Text(item.headline, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (item.metrics.isNotEmpty()) {
                        MetricGrid(item.metrics)
                    }
                    if (item.findings.isNotEmpty()) {
                        Text("What Charge Monitor sees", style = MaterialTheme.typography.labelLarge)
                        item.findings.forEach { f ->
                            Text("• $f", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (item.recommendations.isNotEmpty()) {
                        Text("Recommended next steps", style = MaterialTheme.typography.labelLarge)
                        item.recommendations.forEach { rec ->
                            Text("• $rec", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                val action = item.action
                val label = item.actionLabel
                if (action != null && label != null) {
                    Button(onClick = {
                        selectedSymptom = null
                        when (action) {
                            SymptomAction.OPEN_LIVE_METER -> onOpenLive()
                            SymptomAction.OPEN_CHARGERS -> onOpenChargers()
                            SymptomAction.OPEN_BATTERY_SETTINGS -> openSystemSettings("android.intent.action.POWER_USAGE_SUMMARY", "Battery usage")
                            SymptomAction.OPEN_STORAGE_SETTINGS -> openSystemSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage")
                            SymptomAction.RUN_HARDWARE_TESTS -> activeTest = HardwareTestId.TOUCHSCREEN
                        }
                    }) { Text(label) }
                } else {
                    TextButton(onClick = { selectedSymptom = null }) { Text("Done") }
                }
            },
            dismissButton = {
                if (item.action != null) {
                    TextButton(onClick = { selectedSymptom = null }) { Text("Close") }
                }
            }
        )
    }

    activeTest?.let { testId ->
        HardwareTestHost(
            activeTest = testId,
            reading = reading,
            dualCell = preferences.dualCellBattery,
            onComplete = { id, status, summary ->
                vm.recordTestOutcome(id, status, summary)
                activeTest = null
            },
            onDismiss = { activeTest = null }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset hardware self-tests?") },
            text = { Text("Clear saved Pass/Issue results for all 6 hardware self-tests? Your battery history and charger profiles stay untouched.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.clearTestOutcomes()
                    confirmReset = false
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SymptomRow(item: SymptomCheckResult, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(vertical = 6.dp)
            .testTag("symptom_${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PulseIcon(item.icon, tint = severityTint(item.severity))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(item.headline, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SeverityPill(item.severity)
    }
}

@Composable
private fun HardwareTestRow(
    id: HardwareTestId,
    outcome: HardwareTestOutcome,
    onClick: () -> Unit
) {
    val tint = when (outcome.status) {
        TestStatus.PASSED -> MaterialTheme.colorScheme.primary
        TestStatus.ISSUE -> MaterialTheme.colorScheme.error
        TestStatus.UNTESTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(vertical = 6.dp)
            .testTag("hw_test_${id.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PulseIcon(id.icon, tint = tint)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(id.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                outcome.summary ?: id.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            outcome.checkedAtWall?.let {
                Text("Checked ${timestamp(it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        PulseTintedStatus(outcome.status.label, tint)
    }
}

@Composable
private fun severityTint(severity: SymptomSeverity) = when (severity) {
    SymptomSeverity.GOOD -> MaterialTheme.colorScheme.primary
    SymptomSeverity.ATTENTION -> MaterialTheme.colorScheme.tertiary
    SymptomSeverity.ISSUE -> MaterialTheme.colorScheme.error
    SymptomSeverity.NEEDS_DATA -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun SeverityPill(severity: SymptomSeverity) {
    PulseTintedStatus(severity.label, severityTint(severity))
}
