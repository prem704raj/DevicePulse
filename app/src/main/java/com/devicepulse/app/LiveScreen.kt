package com.devicepulse.app

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    sparklineWatts: List<Double>,
    activeAlarm: ActiveAlarm?,
    cableTest: CableTestState,
    active: Boolean,
    notificationGranted: Boolean,
    unrestrictedBattery: Boolean,
    error: String?,
    toggleRecording: () -> Unit,
    requestNotifications: () -> Unit,
    onStopAlarm: () -> Unit = {},
    onStartCableTest: () -> Unit = {},
    onCancelCableTest: () -> Unit = {},
    onSaveCableProfile: (String, String) -> Unit = { _, _ -> },
    onApplyCalibration: (String, Boolean) -> Unit = { _, _ -> },
    onOpenTools: () -> Unit = {},
    onOpenChargers: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenCharge: (Long) -> Unit = {},
    savePreferences: (Preferences) -> Unit = {},
    resetDischargeCycle: () -> Unit = {},
    resetMeter: () -> Unit = {},
    onEnablePartialHealth: () -> Unit = {},
    enterPip: () -> Unit = {}
) {
    val context = LocalContext.current
    var dismissBgBanner by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AnimatedVisibility(visible = activeAlarm != null) {
            activeAlarm?.let { alarm ->
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.large,
                    tonalElevation = 3.dp
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        PulseIcon("bell", Modifier.size(40.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                alarm.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                alarm.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Button(
                            onClick = onStopAlarm,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("stop_alarm_banner_button")
                        ) { Text(stringResource(R.string.btn_stop_alarm)) }
                    }
                }
            }
        }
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
                sparklineWatts = sparklineWatts,
                cableTest = cableTest,
                active = active,
                toggle = toggleRecording,
                onStartCableTest = onStartCableTest,
                onCancelCableTest = onCancelCableTest,
                onSaveCableProfile = onSaveCableProfile,
                onApplyCalibration = onApplyCalibration,
                onOpenTools = onOpenTools,
                onOpenChargers = onOpenChargers,
                onOpenSettings = onOpenSettings,
                onOpenCharge = onOpenCharge,
                savePreferences = savePreferences,
                resetCycle = resetDischargeCycle,
                resetMeter = resetMeter,
                onEnablePartialHealth = onEnablePartialHealth,
                enterPip = enterPip
            )
        }

    }
}

@Composable
private fun RecordingCard(
    active: Boolean,
    activeSession: Session?,
    toggle: () -> Unit,
    chargeAlarmEnabled: Boolean = true,
    chargeLimit: Int = 80
) {
    PulseCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PulseIcon(if (active) "bolt" else "bell")
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    when {
                        active && chargeAlarmEnabled -> "Monitoring & $chargeLimit% Alarm Armed"
                        active -> "Background Monitoring Active"
                        chargeAlarmEnabled -> "Alarm Active Only While App Open"
                        else -> "Background Monitoring Off"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                val subtitle = when {
                    active && activeSession != null ->
                        "Session: ${activeSession.startLevel?.let { "$it%" } ?: "—"} → ${activeSession.endLevel?.let { "$it%" } ?: "—"} · ${duration(activeSession.durationMs)}"
                    active -> "Monitoring continues in the background when Android allows it"
                    chargeAlarmEnabled -> "Tap Start to arm background alarm & log charging sessions"
                    else -> "Tap Start to record charging speed & battery drain history"
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (active) {
                OutlinedButton(
                    onClick = toggle,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("live_monitoring_toggle_button")
                ) { Text(stringResource(R.string.btn_stop)) }
            } else {
                Button(
                    onClick = toggle,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("live_monitoring_toggle_button")
                ) { Text(stringResource(R.string.btn_start)) }
            }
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
    sparklineWatts: List<Double>,
    cableTest: CableTestState,
    active: Boolean,
    toggle: () -> Unit,
    onStartCableTest: () -> Unit,
    onCancelCableTest: () -> Unit,
    onSaveCableProfile: (String, String) -> Unit,
    onApplyCalibration: (String, Boolean) -> Unit,
    onOpenTools: () -> Unit,
    onOpenChargers: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCharge: (Long) -> Unit,
    savePreferences: (Preferences) -> Unit,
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
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var chartMetric by rememberSaveable { mutableStateOf("Level") }
    val livePower = r.displayPowerW(dual)
    val chargingMode = r.chargingStateMode(dual)
    val ringStatusText = when (chargingMode) {
        ChargingStateMode.BYPASS_OR_HOLD -> "Bypass / Hold"
        ChargingStateMode.OS_CAP_HOLD -> "80% Cap Hold"
        else -> statusName(r)
    }
    val capacity = remember(sessions, preferences.partialCapacityMode, dual) {
        CapacityEstimator.estimate(sessions, partialMode = preferences.partialCapacityMode, dualCell = dual)
    }
    val verdict = remember(r, preferences) { ChargingVerdictEngine.evaluate(r, preferences) }
    val eta = remember(r, preferences, activeSession, capacity.mah) {
        HybridEtaEstimator.estimate(r, preferences, activeSession, capacity.mah)
    }

    // 1. Instant Fast / Normal / Slow Charging Verdict Banner
    val (verdictBg, verdictFg) = when (verdict.tier) {
        ChargingVerdictTier.SUPER_FAST, ChargingVerdictTier.FAST, ChargingVerdictTier.FULL ->
            colors.primaryContainer to colors.onPrimaryContainer
        ChargingVerdictTier.NORMAL ->
            colors.tertiaryContainer to colors.onTertiaryContainer
        ChargingVerdictTier.SLOW, ChargingVerdictTier.OVERHEAT ->
            colors.errorContainer to colors.onErrorContainer
        ChargingVerdictTier.HOLD ->
            colors.secondaryContainer to colors.onSecondaryContainer
        ChargingVerdictTier.UNPLUGGED ->
            colors.surfaceContainerHigh to colors.onSurface
    }
    Surface(
        Modifier.fillMaxWidth().testTag("charging_verdict_banner"),
        color = verdictBg,
        shape = MaterialTheme.shapes.large
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(verdictFg.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                PulseGlyph(
                    if (verdict.tier == ChargingVerdictTier.UNPLUGGED) "battery" else "bolt",
                    Modifier.size(22.dp),
                    color = verdictFg
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    verdict.badge,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = verdictFg
                )
                Text(
                    verdict.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = verdictFg.copy(alpha = 0.85f)
                )
            }
        }
    }

    val hasAnyChargeAlarm = preferences.chargeAlert || preferences.fullAlert
    var dismissedPlugArmPrompt by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(r.plugged) {
        if (r.plugged != true) dismissedPlugArmPrompt = false
    }

    // 1b. Above-the-fold Start/Stop Monitoring + Background Alarm Control
    RecordingCard(
        active = active,
        activeSession = activeSession,
        toggle = toggle,
        chargeAlarmEnabled = hasAnyChargeAlarm,
        chargeLimit = if (preferences.chargeAlert) preferences.chargeLimit else 100
    )

    // 1c. Quick-Arm Prompt when plugged in while app is open & background monitoring is off
    PulseCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val alarmArmedLabel = when {
                preferences.chargeAlert && preferences.fullAlert ->
                    "Alarm: ${preferences.chargeLimit}% & 100%"
                preferences.chargeAlert -> "Alarm: ${preferences.chargeLimit}%"
                preferences.fullAlert -> "Alarm: 100%"
                else -> "Charge alarm off"
            }
            val alarmScopeSuffix = when {
                !hasAnyChargeAlarm -> ""
                active -> " · BG Armed"
                else -> " · App Open"
            }
            FilledTonalButton(
                onClick = onOpenSettings,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("live_alarm_chip")
            ) {
                PulseGlyph("bell", Modifier.size(15.dp), colors.primary)
                Spacer(Modifier.width(6.dp))
                Text(
                    alarmArmedLabel + alarmScopeSuffix,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = enterPip,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(stringResource(R.string.btn_mini_window), style = MaterialTheme.typography.labelMedium) }
        }
        QuickChargeTargets(preferences, active, savePreferences)
        Column(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val ringColor = when {
                (r.temperatureC ?: 0.0) >= preferences.heatLimit -> colors.error
                chargingMode == ChargingStateMode.BYPASS_OR_HOLD || chargingMode == ChargingStateMode.OS_CAP_HOLD -> colors.secondary
                r.plugged != true -> colors.secondary
                (level ?: 100) <= preferences.lowBatteryLimit -> colors.tertiary
                else -> colors.primary
            }
            val gaugeEtaPrimary = when {
                r.plugged != true -> null
                level == 100 || r.status == 5 -> "Charge complete (${level ?: 100}%)"
                eta.fullEtaMs != null -> "${HybridEtaEstimator.formatShort(eta.fullEtaMs)} to 100%"
                else -> if (chargingMode == ChargingStateMode.OS_CAP_HOLD || chargingMode == ChargingStateMode.BYPASS_OR_HOLD) "Charging paused" else "Estimating ETA…"
            }
            val gaugeEtaSecondary = if (
                r.plugged == true &&
                preferences.chargeAlert &&
                eta.targetLevel < 100 &&
                (level ?: 0) < eta.targetLevel &&
                eta.targetEtaMs != null
            ) {
                "${HybridEtaEstimator.formatShort(eta.targetEtaMs)} to ${eta.targetLevel}%"
            } else null
            val etaSourceCaption = if (r.plugged == true && eta.fullEtaMs != null && level != 100 && r.status != 5) {
                if (eta.fromSystemApi) stringResource(R.string.eta_source_system) else stringResource(R.string.eta_source_live)
            } else null

            ChargingSpeedArcGauge(
                level = level,
                livePowerW = livePower,
                plugged = r.plugged == true,
                ringStatusText = ringStatusText,
                verdictBadge = verdict.badge,
                ringColor = ringColor,
                etaPrimaryText = gaugeEtaPrimary,
                etaSecondaryText = gaugeEtaSecondary,
                etaSourceCaption = etaSourceCaption
            )

            BatteryFeatureMath.finishTime(r.wall, eta.fullEtaMs,
                r.plugged == true && level != 100 && r.status != 5 && r.status != 3 && chargingMode != ChargingStateMode.OS_CAP_HOLD && chargingMode != ChargingStateMode.BYPASS_OR_HOLD,
                android.text.format.DateFormat.is24HourFormat(androidx.compose.ui.platform.LocalContext.current))?.let {
                Text(it, style = MaterialTheme.typography.titleMedium, color = colors.primary)
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PulseStatus(plugName(r.plug), r.plugged == true)
                if (dual) PulseStatus("2S mode", true)
                if (preferences.siliconCarbonBattery) PulseStatus("Si-C", true)
                r.chargingPolicy?.takeIf { it > 1 }?.let {
                    PulseStatus(BatterySource.chargingPolicyLabel(it), true)
                }
            }
            if (r.plugged == true && activeSession != null) {
                val gained = activeSession.startLevel?.let { s -> level?.let { e -> "+${(e - s).coerceAtLeast(0)}%" } } ?: "Active"
                val avgW = activeSession.displayAvgW(dual)
                val offW = activeSession.displayScreenOffAvgW(dual)
                val wear = ChargeThroughput.cycles(activeSession.startLevel, level)
                Text(
                    buildString {
                        append("Charging: $gained in ${duration(activeSession.durationMs)}")
                        avgW?.let { append(" · Avg ${num(it, "W")}") }
                        offW?.let { append(" (off ${num(it, "W")})") }
                        wear?.let { append(" · Added ${String.format(Locale.getDefault(), "%.2f", it)} charge cycles") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primary
                )
            }
        }
    }

    if (r.plugged == false) {
        BatteryTimeLeftCard(r, days)
        val lastCharge = remember(sessions, r.wall / 60_000) { EverydayBatteryMath.latestCharge(sessions, r.wall) }
        lastCharge?.let { LastChargeRecapCard(it, unit) { onOpenCharge(it.id) } }
    }

    // 2. Real-Time 60s Live Wattage Sparkline & Charger Class Hint
    if (r.plugged == true) LiveWattageSparklineCard(
        samplesW = sparklineWatts,
        livePowerW = livePower,
        plugged = r.plugged == true
    )

    if (r.plugged == true) {
    // 3. One-Tap Quick Check Summary Card (Battery Health · Charge Speed & Range)
    MetricGrid(listOf(
        "Net power" to num(livePower, "W"),
        "Current" to num(r.displayCurrentMa(dual), "mA", 0),
        "Voltage" to num(r.voltageMv?.div(1000.0), "V", 2),
        "Temperature" to num(r.displayTemp(unit), tempSuffix)
    ))
    PulseNote("Battery-side sensor reading. Adapter rating and charging protocol are unknown. ETA is an estimate and changes as charging tapers.")
    OutlinedButton(onClick = onOpenChargers, modifier = Modifier.fillMaxWidth()) { Text("Test or compare a charger") }
    }

    TextButton(onClick = { showDetails = !showDetails }, modifier = Modifier.fillMaxWidth()) {
        Text(if (showDetails) "Hide battery details" else "Show battery health, drain & charts")
    }
    AnimatedVisibility(visible = showDetails) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    if (r.plugged != true) MetricGrid(listOf(
        "Net power" to num(livePower, "W"),
        "Current" to num(r.displayCurrentMa(dual), "mA", 0),
        "Voltage" to num(r.voltageMv?.div(1000.0), "V", 2),
        "Temperature" to num(r.displayTemp(unit), tempSuffix)
    ))
    QuickCheckSummaryCard(
        reading = r,
        verdict = verdict,
        capacity = capacity,
        designCapacityMah = designCapacityMah,
        onOpenHealth = onOpenTools,
        onOpenSpeedAndRange = onOpenChargers
    )

    val calibrationHint = remember(r.rawCurrent, r.plug, r.status, r.level, r.scaleObservation, preferences) {
        CurrentCalibration.detectMismatch(
            rawCurrent = r.rawCurrent,
            plug = r.plug,
            status = r.status,
            preferences = preferences,
            level = r.level,
            observation = r.scaleObservation
        )
    }
    var dismissedCalibration by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(calibrationHint?.title) {
        if (calibrationHint == null) dismissedCalibration = false
    }
    if (calibrationHint != null && !dismissedCalibration) {
        Surface(
            Modifier.fillMaxWidth().testTag("current_calibration_hint_card"),
            color = colors.errorContainer,
            shape = MaterialTheme.shapes.large
        ) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    calibrationHint.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onErrorContainer
                )
                Text(
                    calibrationHint.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onErrorContainer
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onOpenSettings()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError
                        ),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("live_calibrate_current_button")
                    ) { Text("Review sensor setting") }
                    OutlinedButton(
                        onClick = { dismissedCalibration = true },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Dismiss") }
                }
            }
        }
    } else if (r.inconsistentCurrent) {
        Text(
            "Reported current conflicts with unplugged state; net power is withheld. Use Settings → Battery Setup → Calibrate Current if your phone reports inverted polarity.",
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
            val remaining = (3 - capacity.eligibleSessions).coerceAtLeast(0)
            Text(
                "${capacity.progressText}. Requires >=${capacity.minGainPercent}% gain and good sensor coverage.",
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
    }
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
                "Charge used" to num(cycle.displayChargeLossMah(dualCell).takeIf { cycle.powerMs > 0 || cycle.screenOnMs + cycle.screenOffMs > 0 }, "mAh", 0)
            )
        )
    }
}

@Composable
private fun QuickCheckSummaryCard(
    reading: Reading,
    verdict: ChargingVerdict,
    capacity: CapacityResult,
    designCapacityMah: Int?,
    onOpenHealth: () -> Unit,
    onOpenSpeedAndRange: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val healthValue = when {
        capacity.mah != null && designCapacityMah != null && designCapacityMah > 0 ->
            "${((capacity.mah / designCapacityMah) * 100.0).toInt().coerceIn(1, 120)}%"
        capacity.mah != null -> "${capacity.mah.toInt()} mAh"
        else -> healthName(reading.health)
    }
    val healthGood = reading.health == null || reading.health == 2
    val speedShort = when (verdict.tier) {
        ChargingVerdictTier.SUPER_FAST -> "Super Fast"
        ChargingVerdictTier.FAST -> "Fast"
        ChargingVerdictTier.NORMAL -> "Normal"
        ChargingVerdictTier.SLOW -> "Slow"
        ChargingVerdictTier.HOLD -> "80% Hold"
        ChargingVerdictTier.FULL -> "Full"
        ChargingVerdictTier.OVERHEAT -> "Hot!"
        ChargingVerdictTier.UNPLUGGED -> "Range Lab"
    }
    val speedAccent = when (verdict.tier) {
        ChargingVerdictTier.SUPER_FAST, ChargingVerdictTier.FAST, ChargingVerdictTier.FULL -> colors.primary
        ChargingVerdictTier.NORMAL, ChargingVerdictTier.UNPLUGGED -> colors.secondary
        ChargingVerdictTier.SLOW, ChargingVerdictTier.OVERHEAT -> colors.error
        ChargingVerdictTier.HOLD -> colors.secondary
    }

    PulseCard {
        PulseSection(
            title = stringResource(R.string.quick_check_title),
            subtitle = stringResource(R.string.quick_check_subtitle)
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QuickCheckTile(
                title = stringResource(R.string.quick_check_health),
                value = healthValue,
                symbol = "diagnose",
                accent = if (healthGood) colors.primary else colors.error,
                tag = "quick_check_health",
                onClick = onOpenHealth,
                modifier = Modifier.weight(1f)
            )
            QuickCheckTile(
                title = stringResource(R.string.quick_check_speed),
                value = speedShort,
                symbol = "chargers",
                accent = speedAccent,
                tag = "quick_check_speed",
                onClick = onOpenSpeedAndRange,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuickCheckTile(
    title: String,
    value: String,
    symbol: String,
    accent: androidx.compose.ui.graphics.Color,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 82.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag(tag),
        color = accent.copy(alpha = 0.11f),
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                PulseGlyph(symbol, Modifier.size(16.dp), color = accent)
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
