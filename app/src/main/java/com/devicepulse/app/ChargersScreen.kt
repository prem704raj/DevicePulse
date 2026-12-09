package com.devicepulse.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription

private fun setupDisplayName(p: ChargerProfile): String =
    if (p.cable.isBlank()) p.charger else "${p.charger} / ${p.cable}"

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ChargersScreen(
    vm: PulseViewModel,
    samples: List<Sample>,
    days: List<Daily>?,
    detail: SessionDetail,
    profiles: List<ChargerProfile>,
    sessions: List<Session>,
    attributed: List<Session>,
    rangeReport: BatteryRangeReport,
    cableTest: CableTestState,
    plugged: Boolean,
    monitoringActive: Boolean,
    dualCell: Boolean = false,
    partialCapacity: Boolean = false,
    tempUnit: String = "C",
    selectedSessionId: Long?,
    onSelectSession: (Long?) -> Unit,
    deleteSession: (Long) -> Unit,
    openSettings: () -> Unit,
    onStartCableTest: () -> Unit,
    onCancelCableTest: () -> Unit,
    onSelectRange: (Int, Int) -> Unit,
    onSwapRange: () -> Unit,
    onStartMonitoring: () -> Unit,
    onRefreshUsageAccess: () -> Unit,
    addProfile: (String, String) -> Unit,
    deleteProfile: (Long) -> Unit,
    attribute: (Long, Long?) -> Unit
) {
    val cableHistory by vm.cableHistory.collectAsState()
    var section by rememberSaveable { mutableStateOf("Tests & Setups") }
    LaunchedEffect(Unit) { if (section !in listOf("Tests & Setups", "% Range")) section = "Tests & Setups" }
    var charger by rememberSaveable { mutableStateOf("") }
    var cable by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("AC") }
    var adding by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<ChargerProfile?>(null) }
    var taggingSession by remember { mutableStateOf<Session?>(null) }

    val plug = when (source) {
        "USB" -> 2
        "Wireless" -> 4
        else -> 1
    }
    val comparisons = remember(profiles, attributed, plug, dualCell) {
        Comparisons.benchmark(profiles, attributed, plug, strictStandard = true, dualCell = dualCell)
            .sortedByDescending { it.medianW ?: -1.0 }
    }
    val untaggedRecent = remember(sessions, profiles) {
        if (profiles.isEmpty()) emptyList()
        else sessions.filter { it.profileId == null && it.endReason != null && it.endReason != "Interrupted" && it.durationMs >= 300_000 }.take(3)
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    PulseHeading(
                        stringResource(R.string.screen_chargers_title),
                        stringResource(R.string.screen_chargers_subtitle)
                    )
                }
                if (section == "Tests & Setups") {
                    Button(onClick = { adding = true }) { Text("+ Add") }
                }
            }
            Choices(
                options = listOf("Tests & Setups", "% Range"),
                current = section,
                change = {
                    section = it
                }
            )
        }

        run {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (section == "Tests & Setups") {
                CableTestCard(
                    state = cableTest,
                    plugged = plugged,
                    tempUnit = tempUnit,
                    onStart = onStartCableTest,
                    onCancel = onCancelCableTest,
                    onSaveProfile = vm::saveTestedProfile
                )

                }
                if (section == "% Range") {
                PercentageRangePanel(
                    report = rangeReport,
                    monitoringActive = monitoringActive,
                    tempUnit = tempUnit,
                    onSelectRange = onSelectRange,
                    onSwapRange = onSwapRange,
                    onStartMonitoring = onStartMonitoring,
                    onRefreshUsageAccess = onRefreshUsageAccess
                )

                }
                if (section == "Tests & Setups") {
                CableTestHistoryPanel(cableHistory, tempUnit, vm::deleteCableTest)
        if (untaggedRecent.isNotEmpty()) {
            PulseCard {
                PulseSection(
                    "Tag recent charges",
                    subtitle = "Assign completed charges to benchmark your adapters"
                )
                untaggedRecent.forEach { s ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${plugName(s.plug)} · ${s.startLevel ?: "—"}% → ${s.endLevel ?: "—"}%",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "${timestamp(s.startWall)} · ${duration(s.durationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = { taggingSession = s }) { Text("Assign") }
                    }
                }
            }
        }

        PulseCard {
            PulseSection(
                "Saved chargers (${profiles.size})",
                infoText = "Save each adapter, power bank, or wireless pad you want to compare. Deleting a setup keeps your charging history intact."
            )
            if (profiles.isEmpty()) {
                Text(
                    "No chargers saved yet. Tap + Add (for example, '65W USB-PD' or 'Car Charger') to compare real speeds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                profiles.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PulseIcon("chargers")
                        Column(Modifier.weight(1f)) {
                            Text(p.charger, style = MaterialTheme.typography.titleMedium)
                            val count = attributed.count { it.profileId == p.id }
                            val meta = listOfNotNull(p.cable.takeIf { it.isNotBlank() }, "$count tagged ${if (count == 1) "charge" else "charges"}").joinToString(" · ")
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { deleting = p }) {
                            PulseGlyph("trash", Modifier.size(18.dp).semantics { contentDescription = "Delete ${p.charger}" }, MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        Choices(listOf("AC", "USB", "Wireless"), source) { source = it }

        PulseCard {
            PulseSection(
                "Speed & thermal leaderboard",
                subtitle = "$source · Comparable charges (10–30% → 70–90%, >=10 min)",
                infoText = "Compares at least two uninterrupted charges per setup, starting at 10–30% and ending at 70–90%, with at least 80% sensor coverage and recorded temperature between 10°C and 45°C."
            )
            val maxW = comparisons.mapNotNull { it.medianW }.maxOrNull()?.coerceAtLeast(.01) ?: 1.0
            if (comparisons.isEmpty()) {
                Text("Add a charger above to compare speeds.", style = MaterialTheme.typography.bodySmall)
            } else {
                comparisons.forEachIndexed { idx, c ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(setupDisplayName(c.profile), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            PulseStatus(
                                if (c.count == 1) "1 charge · prelim" else "${c.count} charges",
                                c.medianW != null
                            )
                        }
                        val w = c.medianW
                        if (w == null) {
                            Text(
                                "Assign two comparable completed charges (10–30% to 70–90%, at least 10 minutes) to compare this setup.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LinearProgressIndicator(
                                    progress = { (w / maxW).toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.weight(1f).height(8.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(num(w, "W"), style = MaterialTheme.typography.labelMedium)
                            }
                            Text(
                                buildString {
                                    val tempSuffix = Measurements.tempSuffix(tempUnit)
                                    val dispTemp = Measurements.displayTemp(c.medianTemp, tempUnit)
                                    append("Peak ${num(c.peakW, "W")}")
                                    c.medianScreenOffW?.let { append(" · Off-screen ${num(it, "W")}") }
                                    append(" · ${num(c.medianMinutesPer10, "min", 1)} per +10% · Max ${num(dispTemp, tempSuffix)}")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
                }
            }
        }
    }

    if (adding) {
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add charger") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = charger,
                        onValueChange = { charger = it.take(80) },
                        label = { Text("Charger / Power Bank / Pad") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cable,
                        onValueChange = { cable = it.take(80) },
                        label = { Text("Cable (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("65W USB-PD", "Original", "Wireless Pad").forEach { preset ->
                            SuggestionChip(onClick = { if (charger.isBlank()) charger = preset }, label = { Text(preset) })
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        addProfile(charger, cable)
                        charger = ""
                        cable = ""
                        adding = false
                    },
                    enabled = charger.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
        )
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove charger?") },
            text = { Text("Delete '${setupDisplayName(target)}'? Recorded charging sessions will remain in History as unassigned.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteProfile(target.id)
                    deleting = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }

    taggingSession?.let { s ->
        AlertDialog(
            onDismissRequest = { taggingSession = null },
            title = { Text("Assign charger") },
            text = {
                Column(Modifier.heightIn(max = 320.dp).fillMaxWidth()) {
                    LazyColumn {
                        items(profiles.size) { i ->
                            val p = profiles[i]
                            TextButton(
                                onClick = {
                                    attribute(s.id, p.id)
                                    taggingSession = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(setupDisplayName(p), Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { taggingSession = null }) { Text("Cancel") } }
        )
    }
}

@Composable
internal fun SessionAttribution(session: Session, profiles: List<ChargerProfile>, assign: (Long?) -> Unit) {
    var expanded by rememberSaveable(session.id) { mutableStateOf(false) }
    val name = profiles.firstOrNull { it.id == session.profileId }?.let(::setupDisplayName) ?: "Unassigned"
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Charger setup", style = MaterialTheme.typography.titleMedium)
            Text(name, style = MaterialTheme.typography.bodyMedium)
            if (session.endReason == null) {
                Text("Assignment unlocks once the session finishes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                OutlinedButton(onClick = { expanded = true }) { Text("Choose charger") }
                if (expanded) {
                    AlertDialog(
                        onDismissRequest = { expanded = false },
                        title = { Text("Assign charger") },
                        text = {
                            Column(Modifier.heightIn(max = 320.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { assign(null); expanded = false }) { Text("Unassigned") }
                                LazyColumn {
                                    items(profiles.size) { i ->
                                        val p = profiles[i]
                                        TextButton(onClick = { assign(p.id); expanded = false }) {
                                            Text(setupDisplayName(p))
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { expanded = false }) { Text("Close") } }
                    )
                }
            }
        }
    }
}
