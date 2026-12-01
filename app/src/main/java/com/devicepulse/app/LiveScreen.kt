package com.devicepulse.app

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
internal fun LiveScreen(
    reading: Reading?,
    samples: List<Sample>,
    sessions: List<Session>,
    days: List<Daily>?,
    preferences: Preferences,
    dischargeCycle: DischargeCycle?,
    liveMeter: LiveWindowStats?,
    active: Boolean,
    notificationGranted: Boolean,
    error: String?,
    toggleRecording: () -> Unit,
    requestNotifications: () -> Unit,
    resetDischargeCycle: () -> Unit = {},
    resetMeter: () -> Unit = {},
    onEnablePartialHealth: () -> Unit = {},
    enterPip: () -> Unit = {}
) {
    val context = LocalContext.current
    var dismissBgBanner by rememberSaveable { mutableStateOf(false) }
    val unrestricted = remember(context, active) { DeviceInspector.isBatteryUnrestricted(context) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (reading == null) {
            PulseCard {
                PulseSection("Reading battery telemetry")
                LinearProgressIndicator(Modifier.fillMaxWidth())
                RecordingCard(active, sessions.firstOrNull { it.endReason == null }, toggleRecording)
            }
        } else {
            Dashboard(
                r = reading,
                samples = samples,
                sessions = sessions,
                days = days,
                preferences = preferences,
                dischargeCycle = dischargeCycle,
                liveMeter = liveMeter,
                active = active,
                toggle = toggleRecording,
                resetCycle = resetDischargeCycle,
                resetMeter = resetMeter,
                onEnablePartialHealth = onEnablePartialHealth,
                enterPip = enterPip
            )
        }
        if (!notificationGranted) {
            PulseCard {
                Text(
                    "Notifications are off. Allow notifications to show live recording status and charge/temperature alerts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = requestNotifications) { Text("Allow notifications") }
            }
        }
        if (!unrestricted && !dismissBgBanner) {
            PulseCard {
                PulseSection(
                    "Keep background monitoring reliable",
                    subtitle = "Battery optimization may pause logging during deep sleep on some phones"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Check setting") }
                    TextButton(onClick = { dismissBgBanner = true }) { Text("Dismiss") }
                }
            }
        }
    }
}

@Composable
private fun RecordingCard(active: Boolean, activeSession: Session?, toggle: () -> Unit) {
    PulseCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PulseIcon(if (active) "bolt" else "history")
            Column(Modifier.weight(1f)) {
                Text(
                    if (active) "Recording active" else "Background monitoring",
                    style = MaterialTheme.typography.titleMedium
                )
                val subtitle = when {
                    active && activeSession != null ->
                        "Session: ${activeSession.startLevel?.let { "$it%" } ?: "—"} → ${activeSession.endLevel?.let { "$it%" } ?: "—"} · ${duration(activeSession.durationMs)}"
                    active -> "Logging battery & deep sleep locally"
                    else -> "Tap Start to record sessions & drain trends"
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (active) OutlinedButton(onClick = toggle) { Text("Stop") }
            else Button(onClick = toggle) { Text("Start") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Dashboard(
    r: Reading,
    samples: List<Sample>,
    sessions: List<Session>,
    days: List<Daily>?,
    preferences: Preferences,
    dischargeCycle: DischargeCycle?,
    liveMeter: LiveWindowStats?,
    active: Boolean,
    toggle: () -> Unit,
    resetCycle: () -> Unit,
    resetMeter: () -> Unit,
    onEnablePartialHealth: () -> Unit,
    enterPip: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val level = r.level
    val dual = preferences.dualCellBattery
    val unit = preferences.tempUnit
    val tempSuffix = Measurements.tempSuffix(unit)
    val designCapacityMah = preferences.designCapacityMah
    val activeSession = sessions.firstOrNull { it.endReason == null }
    var chartMetric by rememberSaveable { mutableStateOf("Level") }
    val livePower = r.displayPowerW(dual)
    val speedTier = Measurements.speedTier(livePower, r.plugged)

    PulseCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = enterPip,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) { Text("Mini window", style = MaterialTheme.typography.labelMedium) }
        }
        Column(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val ringSize = minOf(maxWidth, 168.dp)
                Box(Modifier.size(ringSize), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { (level ?: 0) / 100f },
                        modifier = Modifier.fillMaxSize().clearAndSetSemantics {
                            contentDescription = level?.let { "$it percent battery" } ?: "Battery level unavailable"
                        },
                        strokeWidth = 11.dp,
                        trackColor = colors.primaryContainer,
                        color = colors.primary,
                        strokeCap = StrokeCap.Round
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            level?.let { "$it%" } ?: "—",
                            style = MaterialTheme.typography.headlineLarge,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(statusName(r), style = MaterialTheme.typography.bodyMedium)
                            if (r.plugged == true) PulseGlyph("bolt", Modifier.size(16.dp))
                        }
                    }
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PulseStatus(plugName(r.plug), r.plugged == true)
                speedTier?.let { PulseStatus(it, true) }
                if (dual) PulseStatus("2S mode", true)
                r.chargingPolicy?.takeIf { it > 1 }?.let {
                    PulseStatus(BatterySource.chargingPolicyLabel(it), true)
                }
                if (r.plugged == true) {
                    val targetEta = ChargeTargetEstimator.etaToTargetMs(r.level, preferences.chargeLimit, activeSession, r.etaMs)
                    if (preferences.chargeAlert && preferences.chargeLimit < 100 && targetEta != null) {
                        PulseStatus("To ${preferences.chargeLimit}% in ${duration(targetEta)}", true)
                    }
                    r.etaMs?.let { PulseStatus("Full in ${duration(it)}", false) }
                }
            }
            if (r.plugged == true && activeSession != null) {
                val gained = activeSession.startLevel?.let { s -> level?.let { e -> "+${(e - s).coerceAtLeast(0)}%" } } ?: "Active"
                val avgW = activeSession.displayAvgW(dual)
                val offW = activeSession.displayScreenOffAvgW(dual)
                val wear = WearMath.sessionWearCycles(activeSession.startLevel, level)
                Text(
                    buildString {
                        append("Charging: $gained in ${duration(activeSession.durationMs)}")
                        avgW?.let { append(" · Avg ${num(it, "W")}") }
                        offW?.let { append(" (off ${num(it, "W")})") }
                        wear?.let { append(" · Est. wear ${String.format(Locale.getDefault(), "%.2f", it)} cyc") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primary
                )
            }
        }
    }

    MetricGrid(
        listOf(
            "Net power" to num(livePower, "W"),
            "Current" to num(r.displayCurrentMa(dual), "mA", 0),
            "Voltage" to num(r.voltageMv?.div(1000.0), "V", 2),
            "Temperature" to num(r.displayTemp(unit), tempSuffix)
        )
    )

    if (liveMeter != null) {
        PulseCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    PulseSection(
                        title = "Live cable meter",
                        subtitle = "Last ${liveMeter.samples * 2}s rolling min / avg / max for quick cable tests"
                    )
                }
                TextButton(
                    onClick = resetMeter,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) { Text("Reset", style = MaterialTheme.typography.labelSmall) }
            }
            MetricGrid(
                listOf(
                    "Power (Min / Avg / Max)" to "${String.format(Locale.getDefault(), "%.1f", liveMeter.minPowerW)} / ${String.format(Locale.getDefault(), "%.1f", liveMeter.avgPowerW)} / ${String.format(Locale.getDefault(), "%.1f", liveMeter.maxPowerW)} W",
                    "Current (Min / Avg / Max)" to "${String.format(Locale.getDefault(), "%.0f", liveMeter.minMa)} / ${String.format(Locale.getDefault(), "%.0f", liveMeter.avgMa)} / ${String.format(Locale.getDefault(), "%.0f", liveMeter.maxMa)} mA"
                )
            )
        }
    }

    RecordingCard(active, activeSession, toggle)

    if (r.inconsistentCurrent) {
        Text(
            "Reported current conflicts with unplugged state; net power is withheld.",
            color = colors.error,
            style = MaterialTheme.typography.bodySmall
        )
    }

    val today = days?.firstOrNull { it.day == DailyMath.day(r.wall) }
    val todayCombinedDrain = remember(today) {
        today?.let { d ->
            val ms = d.onMs + d.offMs
            val loss = d.onLoss + d.offLoss
            if (ms >= 900_000 && loss > 0.05) loss * 3_600_000.0 / ms else null
        }
    }

    if (r.plugged != true && dischargeCycle != null) {
        SinceLastChargeCard(dischargeCycle, r.level, dual, todayCombinedDrain, resetCycle)
    }

    val capacity = remember(sessions, preferences.partialCapacityMode, dual) {
        CapacityEstimator.estimate(sessions, partialMode = preferences.partialCapacityMode, dualCell = dual)
    }
    val trendPoints = remember(sessions, preferences.partialCapacityMode, dual) {
        CapacityEstimator.history(sessions, preferences.partialCapacityMode, dual)
    }
    val trackedCycles = remember(days) { days?.let(DailyMath::estimatedDischargeCycles) }
    PulseCard {
        PulseSection(
            title = "Today & Battery Health",
            subtitle = if (preferences.partialCapacityMode) "Partial >=20% health calibration" else "Observed drain & capacity estimate",
            infoText = "Battery-side power = current × voltage (not wall charger input). Drain rates require 15+ minutes of unplugged tracking. Health estimation requires 3+ qualifying charging sessions (>=${capacity.minGainPercent}% gain)."
        )
        val healthText = capacity.mah?.let { est ->
            val ratio = designCapacityMah?.let { " (${num(est / it * 100, "%", 0)})" }.orEmpty()
            "${num(est, "mAh", 0)}$ratio"
        } ?: "${capacity.eligibleSessions}/3 sessions"
        MetricGrid(
            listOf(
                "Screen-on drain" to num(today?.drainRate(true), "%/h"),
                "Screen-off drain" to num(today?.drainRate(false), "%/h"),
                "Deep sleep (off)" to num(today?.deepSleepPercent(), "%", 0),
                "Estimated capacity" to healthText
            )
        )
        if (capacity.mah == null) {
            LinearProgressIndicator(
                progress = { (capacity.eligibleSessions / 3f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp)
            )
            val remaining = (3 - capacity.eligibleSessions).coerceAtLeast(1)
            Text(
                "$remaining more qualifying >=${capacity.minGainPercent}% charge ${if (remaining == 1) "session" else "sessions"} needed for capacity estimation.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
            if (r.chargingPolicy == 4 && !preferences.partialCapacityMode) {
                OutlinedButton(onClick = onEnablePartialHealth, modifier = Modifier.fillMaxWidth()) {
                    Text("80% limit detected · Switch to Partial (>=20%) mode")
                }
            }
        }
        val detailsLine = buildString {
            r.cycleCount?.let { append("OS cycles: $it · ") }
            trackedCycles?.takeIf { it >= 0.05 }?.let { append("Logged drain cycles: ${String.format(Locale.getDefault(), "%.2f", it)} · ") }
            r.technology?.let { append("$it · ") }
            append("Condition: ${healthName(r.health)}")
        }
        Text(detailsLine, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }

    CapacityTrendCard(trendPoints, designCapacityMah)

    if (r.plugged == true && dischargeCycle != null) {
        SinceLastChargeCard(dischargeCycle, r.level, dual, todayCombinedDrain, resetCycle)
    }

    val recent = remember(samples, r.wall / 60_000) {
        samples.filter { it.wall in (r.wall - 86_400_000)..r.wall }.take(6000).reversed()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choices(listOf("Level", "Power", "Temp"), chartMetric) { chartMetric = it }
        when (chartMetric) {
            "Power" -> ChartCard("Net battery power · 24h", recent, { it.reading().displayPowerW(dual) }, "W")
            "Temp" -> ChartCard("Battery temperature · 24h", recent, { Measurements.displayTemp(it.temperatureC, unit) }, tempSuffix)
            else -> ChartCard("Battery level · 24h", recent, { it.level?.toDouble() }, "%", 0.0, 100.0)
        }
    }
    Text("Snapshot · ${timestamp(r.wall)}", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
}

@Composable
private fun SinceLastChargeCard(
    cycle: DischargeCycle,
    liveLevel: Int?,
    dualCell: Boolean,
    fallbackRate: Double?,
    onReset: () -> Unit
) {
    val shownEnd = if (cycle.active) liveLevel ?: cycle.endLevel else cycle.endLevel
    val estLeft = if (cycle.active) cycle.estimatedRemainingMs(liveLevel ?: cycle.endLevel, fallbackRate) else null
    PulseCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                PulseSection(
                    title = "Since last charge",
                    subtitle = "${cycle.startLevel?.let { "$it%" } ?: "—"} → ${shownEnd?.let { "$it%" } ?: "—"} · Started ${timestamp(cycle.startWall)}",
                    infoText = "Automatically resets every time a charging session finishes and you unplug."
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                PulseStatus(if (cycle.active) "Current" else "Previous", cycle.active)
                TextButton(
                    onClick = onReset,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) { Text("Reset", style = MaterialTheme.typography.labelSmall) }
            }
        }
        MetricGrid(
            listOf(
                "Screen-on time" to duration(cycle.screenOnMs),
                "Screen-off time" to duration(cycle.screenOffMs),
                "Deep sleep (off)" to num(cycle.deepSleepPercent(), "%", 0),
                "Drained energy" to num(cycle.displayEnergyWh(dualCell).takeIf { cycle.powerMs > 0 }, "Wh", 2),
                "Charge used" to num(cycle.displayChargeLossMah(dualCell).takeIf { cycle.powerMs > 0 || cycle.screenOnMs + cycle.screenOffMs > 0 }, "mAh", 0),
                "Est. time left" to (estLeft?.let(::duration) ?: if (cycle.active) "Needs >=15m data" else "Plugged")
            )
        )
    }
}
