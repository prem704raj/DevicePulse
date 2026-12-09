package com.devicepulse.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun formatProfileName(p: ChargerProfile): String =
    if (p.cable.isBlank()) p.charger else "${p.charger} / ${p.cable}"

@Composable
internal fun HistoryScreen(
    vm: PulseViewModel,
    samples: List<Sample>,
    sessions: List<Session>,
    days: List<Daily>?,
    profiles: List<ChargerProfile>,
    detail: SessionDetail,
    active: Boolean,
    dualCell: Boolean = false,
    partialCapacity: Boolean = false,
    tempUnit: String = "C",
    selectedSessionId: Long?,
    onSelectSession: (Long?) -> Unit,
    deleteSession: (Long) -> Unit = {},
    openSettings: () -> Unit
) {
    val dischargePeriods by vm.dischargeHistory.collectAsState()
    val currentDischarge by vm.dischargeCycle.collectAsState()
    val overnight by vm.overnightReport.collectAsState()
    val ordered = remember(samples) { samples.reversed() }
    val session = sessions.firstOrNull { it.id == selectedSessionId }
    var tab by rememberSaveable { mutableStateOf("Summary") }
    var plugFilter by rememberSaveable { mutableStateOf("All") }
    var deleting by remember { mutableStateOf<Session?>(null) }
    val listState = rememberLazyListState()
    val tempSuffix = Measurements.tempSuffix(tempUnit)
    LaunchedEffect(selectedSessionId, tab) { listState.scrollToItem(0) }

    val filteredSessions = remember(sessions, plugFilter) {
        when (plugFilter) {
            "AC" -> sessions.filter { it.plug == 1 }
            "USB" -> sessions.filter { it.plug == 2 }
            "Wireless" -> sessions.filter { it.plug == 4 }
            else -> sessions
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (session != null) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onSelectSession(null) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to history")
                    }
                    Text("Charging session", style = MaterialTheme.typography.headlineSmall)
                }
            }
            item {
                SessionCard(
                    s = session,
                    active = active,
                    dualCell = dualCell,
                    partialCapacity = partialCapacity,
                    tempUnit = tempUnit,
                    onDelete = if (session.endReason != null) ({ deleting = session }) else null
                )
            }
            val filtered = detail.samples?.takeIf { detail.id == session.id }?.filter { it.sessionId == session.id }?.reversed()
            item { SessionAttribution(session, profiles) { vm.attribute(session.id, it) } }
            if (filtered == null) {
                item {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Loading retained session samples…")
                }
            } else {
                item { WattageCurveCard(filtered, dualCell) }
                item { ChartCard("Session battery level", filtered, { it.level?.toDouble() }, "%", 0.0, 100.0) }
                item { ChartCard("Session power", filtered, { it.reading().displayPowerW(dualCell) }, "W") }
                item { ChartCard("Session temperature", filtered, { Measurements.displayTemp(it.temperatureC, tempUnit) }, tempSuffix) }
                item { ChartCard("Session current", filtered, { it.reading().displayCurrentMa(dualCell) }, "mA") }
                item { ChartCard("Session voltage", filtered, { it.reading().voltageMv?.div(1000.0) }, "V") }
            }
        } else {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        PulseHeading("History", "Battery trends & charging sessions")
                    }
                    TextButton(onClick = openSettings) { Text("Backup") }
                }
                Spacer(Modifier.height(8.dp))
                Choices(listOf("Summary", "Sessions", "Between charges"), tab) { tab = it }
            }
            if (tab == "Sessions") {
                item {
                    Choices(listOf("All", "AC", "USB", "Wireless"), plugFilter) { plugFilter = it }
                    Spacer(Modifier.height(6.dp))
                    PulseSection("Charging sessions", subtitle = "${filteredSessions.size} shown")
                    if (filteredSessions.isEmpty()) {
                        PulseCard { Text("No matching sessions recorded yet.") }
                    }
                }
                items(filteredSessions, key = { "session-${it.id}" }) { s ->
                    val label = profiles.firstOrNull { it.id == s.profileId }?.let(::formatProfileName)
                    SessionCard(
                        s = s,
                        active = active,
                        dualCell = dualCell,
                        partialCapacity = partialCapacity,
                        tempUnit = tempUnit,
                        profileLabel = label,
                        open = { onSelectSession(s.id) },
                        onDelete = if (s.endReason != null) ({ deleting = s }) else null
                    )
                }
            } else if (tab == "Between charges") {
                item {
                    PulseSection("Between charges", subtitle = "Recorded unplugged periods · up to 1,000 saved")
                    currentDischarge?.takeIf { it.active }?.let { DischargeHistoryCard(DischargeRecord.from(it, "Current period")) }
                    if (dischargePeriods.isEmpty()) PulseNote("Completed periods appear after you unplug, record battery use, then charge again. Gaps are shown as partial coverage.")
                }
                items(dischargePeriods, key = { "discharge-${it.startWall}" }) { DischargeHistoryCard(it) }
            } else {
                item { WeeklySummaryCard(sessions, days.orEmpty()) }
                item { OvernightReportCard(overnight) }
                item {
                    if (days == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Loading history…")
                    } else {
                        AnalyticsPanel(days, ordered, sessions, dualCell, partialCapacity, tempUnit, onSelectSession)
                    }
                }
            }
        }
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete session?") },
            text = {
                Text("Remove this ${plugName(target.plug)} charge (${target.startLevel ?: "—"}% → ${target.endLevel ?: "—"}%)? Removing noisy sessions keeps health & charger stats accurate.")
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteSession(target.id)
                    deleting = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SessionCard(
    s: Session,
    active: Boolean,
    dualCell: Boolean = false,
    partialCapacity: Boolean = false,
    tempUnit: String = "C",
    profileLabel: String? = null,
    open: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val offAvg = s.displayScreenOffAvgW(dualCell)
    val offPeak = s.displayScreenOffPeakW(dualCell)
    val wear = remember(s.startLevel, s.endLevel) { ChargeThroughput.cycles(s.startLevel, s.endLevel) }
    val wearLabel = wear?.let { "charge throughput" }
    val tempSuffix = Measurements.tempSuffix(tempUnit)

    PulseCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PulseIcon("bolt")
                Column(Modifier.weight(1f)) {
                    Text(
                        "${s.startLevel?.let { "$it%" } ?: "—"} → ${s.endLevel?.let { "$it%" } ?: "—"}",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "${plugName(s.plug)} · ${s.endReason ?: if (active) "Recording" else "Interrupted"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text("${timestamp(s.startWall)} → ${timestamp(s.endWall)}", style = MaterialTheme.typography.bodySmall)
            val exclusion = CapacityEstimator.exclusionReason(s, partialCapacity, dualCell)
            Text("Battery health reading", style = MaterialTheme.typography.titleSmall)
            Text(if (open == null) exclusion ?: "Suitable for capacity estimation. The estimate uses up to 10 recent suitable charges and needs at least 3 consistent readings." else if (exclusion == null) "Suitable reading · open for details" else "Not used · open this charge to see why", style = MaterialTheme.typography.bodySmall)

            if (profileLabel != null || (wear != null && wearLabel != null)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    profileLabel?.let { PulseStatus("Setup: $it", true) }
                    if (wear != null && wearLabel != null) {
                        PulseStatus("${String.format(Locale.getDefault(), "%.2f", wear)} cycles · $wearLabel", wear <= 0.30)
                    }
                }
            }
            MetricGrid(
                listOfNotNull(
                    "Duration" to duration(s.durationMs),
                    "Avg net power" to num(s.displayAvgW(dualCell), "W"),
                    "Peak power" to num(s.displayPeakW(dualCell), "W"),
                    "Max temp" to num(Measurements.displayTemp(s.maxTemp, tempUnit), tempSuffix),
                    "Net energy" to num(s.displayEnergyWh(dualCell), "Wh", 2),
                    "Charge added" to num(s.displayChargeAddedMah(dualCell), "mAh", 0),
                    offAvg?.let { "Screen-off avg" to num(it, "W") },
                    offPeak?.let { "Screen-off peak" to num(it, "W") }
                )
            )
            if (open == null) {
                Text(
                    "Temperature range: ${num(Measurements.displayTemp(s.minTemp, tempUnit), tempSuffix)} – ${num(Measurements.displayTemp(s.maxTemp, tempUnit), tempSuffix)}",
                    style = MaterialTheme.typography.bodySmall
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("Delete noisy session") }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = open) { Text("Inspect session & charts →") }
                    if (onDelete != null) {
                        IconButton(onClick = onDelete) {
                            PulseGlyph("trash", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsPanel(
    days: List<Daily>,
    samples: List<Sample>,
    sessions: List<Session>,
    dualCell: Boolean,
    partialCapacity: Boolean,
    tempUnit: String,
    open: (Long?) -> Unit
) {
    var range by rememberSaveable { mutableStateOf("7 days") }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var chartKind by rememberSaveable { mutableStateOf("Level") }
    val count = when (range) {
        "Day" -> 1
        "30 days" -> 30
        else -> 7
    }
    val end = LocalDate.now().minusDays(offset.toLong() * count)
    val start = end.minusDays(count.toLong() - 1)
    val selected = days.filter { it.day in start.toEpochDay()..end.toEpochDay() }
    val first = start.toEpochDay()
    val last = end.toEpochDay()
    val visibleSamples = remember(samples, first, last) { samples.filter { DailyMath.day(it.wall) in first..last } }
    val visibleSessions = remember(sessions, first, last) { sessions.filter { DailyMath.day(it.startWall) in first..last } }
    val total = DailyMath.total(selected)
    val tempSuffix = Measurements.tempSuffix(tempUnit)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PulseCard {
            Choices(listOf("Day", "7 days", "30 days"), range) { range = it; offset = 0 }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    onClick = { offset++ },
                    enabled = offset < 729 / count,
                    modifier = Modifier.semantics { contentDescription = "Previous period" }
                ) { Text("‹") }
                Text(
                    if (count == 1) end.format(DateTimeFormatter.ofPattern("EEE, d MMM uuuu"))
                    else "${start.format(DateTimeFormatter.ofPattern("d MMM"))} – ${end.format(DateTimeFormatter.ofPattern("d MMM uuuu"))}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center
                )
                TextButton(
                    onClick = { offset-- },
                    enabled = offset > 0,
                    modifier = Modifier.semantics { contentDescription = "Next period" }
                ) { Text("›") }
            }
        }
        if (selected.isEmpty()) {
            PulseCard {
                PulseSection("No recorded data for this period")
                Text("Start recording on Live to capture charging sessions, deep sleep, and drain history.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            PulseCard {
                PulseSection(
                    "Period summary",
                    subtitle = "${selected.size} of $count days · ${duration(total.observedMs)} observed"
                )
                MetricGrid(
                    listOf(
                        "Connected time" to duration(total.pluggedMs),
                        "Unplugged time" to duration(total.unpluggedMs),
                        "Charged energy" to num(total.pluggedEnergyWh.takeIf { total.powerMs > 0 }, "Wh", 2),
                        "Discharged energy" to num(total.drainEnergyWh.takeIf { total.drainPowerMs > 0 }, "Wh", 2)
                    )
                )
                Text(
                    "Level ${total.minLevel?.let { "$it%" } ?: "—"}–${total.maxLevel?.let { "$it%" } ?: "—"} · ${total.starts} charge starts",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            PulseCard {
                PulseSection(
                    "Drain & Deep Sleep",
                    infoText = "Screen-on/off rates use matching unplugged intervals (>=15 min coverage). Deep sleep shows CPU sleep share while screen is off."
                )
                MetricGrid(
                    listOf(
                        "Screen-on drain" to num(total.drainRate(true), "%/h"),
                        "Screen-off drain" to num(total.drainRate(false), "%/h"),
                        "Deep sleep (off)" to num(total.deepSleepPercent(), "%", 0),
                        "Peak temperature" to num(Measurements.displayTemp(total.maxTemp, tempUnit), tempSuffix)
                    )
                )
            }
            Choices(listOf("Level", "Power", "Temp"), chartKind) { chartKind = it }
            when (chartKind) {
                "Power" -> ChartCard("Net battery power", visibleSamples, { it.reading().displayPowerW(dualCell) }, "W")
                "Temp" -> ChartCard("Battery temperature", visibleSamples, { Measurements.displayTemp(it.reading().temperatureC, tempUnit) }, tempSuffix)
                else -> ChartCard("Battery level", visibleSamples, { it.reading().level?.toDouble() }, "%", 0.0, 100.0)
            }
            DayBars(start, count, selected)
            val capacityTrend = remember(sessions, partialCapacity, dualCell) {
                CapacityEstimator.history(sessions, partialMode = partialCapacity, dualCell = dualCell)
            }
            CapacityTrendCard(capacityTrend)
            if (visibleSessions.isNotEmpty()) {
                PulseSection("Sessions in period", subtitle = "${visibleSessions.size} recorded")
                visibleSessions.take(5).forEach { s ->
                    PulseCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PulseIcon("bolt")
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${s.startLevel?.let { "$it%" } ?: "—"} → ${s.endLevel?.let { "$it%" } ?: "—"}",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text("${plugName(s.plug)} · ${duration(s.durationMs)}", style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { open(s.id) }) { Text("Details") }
                        }
                    }
                }
            }
            PulseSection("Daily breakdown")
            selected.sortedByDescending { it.day }.forEach { day ->
                PulseCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(LocalDate.ofEpochDay(day.day).format(DateTimeFormatter.ofPattern("EEE, d MMM uuuu")), style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Observed ${duration(day.observedMs)} · Deep sleep ${num(day.deepSleepPercent(), "%", 0)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            "On drain ${num(day.drainRate(true), "%/h")} · Off drain ${num(day.drainRate(false), "%/h")} · Charged ${num(day.pluggedEnergyWh.takeIf { day.powerMs > 0 }, "Wh", 2)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
