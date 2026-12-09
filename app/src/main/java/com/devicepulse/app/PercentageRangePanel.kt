package com.devicepulse.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

private val RANGE_PRESETS = listOf(
    100 to 90,
    100 to 1,
    1 to 100,
    1 to 49,
    43 to 57
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PercentageRangePanel(
    report: BatteryRangeReport,
    monitoringActive: Boolean,
    tempUnit: String,
    onSelectRange: (Int, Int) -> Unit,
    onSwapRange: () -> Unit,
    onStartMonitoring: () -> Unit,
    onRefreshUsageAccess: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val isDrain = report.direction == RangeDirection.DISCHARGE
    val accent = if (isDrain) colors.tertiary else colors.primary

    var fromDraft by remember(report.fromPct) { mutableIntStateOf(report.fromPct) }
    var toDraft by remember(report.toPct) { mutableIntStateOf(report.toPct) }

    PulseCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                PulseSection(
                    title = "Battery % Range & App Impact",
                    subtitle = if (isDrain) {
                        "Time taken to drop ${report.fromPct}% → ${report.toPct}% & top draining apps"
                    } else {
                        "Time taken to charge ${report.fromPct}% → ${report.toPct}% & active apps"
                    },
                    infoText = "Pick any From% and To% (1–100%). When From > To, analyzes battery drain; when From < To, analyzes charging speed. Optional Usage Access estimates which apps were most active during that exact window."
                )
            }
            PulseStatus(if (isDrain) "Drain" else "Charge", !isDrain)
        }

        // Quick preset chips
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RANGE_PRESETS.forEach { (f, t) ->
                val selected = report.fromPct == f && report.toPct == t
                FilterChip(
                    selected = selected,
                    onClick = { onSelectRange(f, t) },
                    label = { Text("$f% → $t%", style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier.testTag("range_preset_${f}_$t")
                )
            }
        }

        // Custom From % / To % selector
        Surface(
            Modifier.fillMaxWidth(),
            color = colors.surfaceContainerLow,
            shape = MaterialTheme.shapes.medium
        ) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "${fromDraft}% → ${toDraft}% (${kotlin.math.abs(fromDraft - toDraft)}% ${if (fromDraft > toDraft) "drop" else "gain"})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    FilledTonalButton(
                        onClick = onSwapRange,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("range_swap_button")
                    ) {
                        Text("Swap ⇄", style = MaterialTheme.typography.labelMedium)
                    }
                }

                RangePercentSliderRow(
                    label = "From",
                    value = fromDraft,
                    testPrefix = "range_from",
                    onChange = { next ->
                        val adjusted = if (next == toDraft) (if (next < 100) next + 1 else next - 1) else next
                        fromDraft = adjusted
                        onSelectRange(adjusted, toDraft)
                    }
                )

                RangePercentSliderRow(
                    label = "To",
                    value = toDraft,
                    testPrefix = "range_to",
                    onChange = { next ->
                        val adjusted = if (next == fromDraft) (if (next > 1) next - 1 else next + 1) else next
                        toDraft = adjusted
                        onSelectRange(fromDraft, adjusted)
                    }
                )
            }
        }

        val match = report.match
        if (match != null) {
            val tempSuffix = Measurements.tempSuffix(tempUnit)
            val maxTempDisp = Measurements.displayTemp(match.maxTempC, tempUnit)
            Surface(
                Modifier.fillMaxWidth(),
                color = accent.copy(alpha = 0.10f),
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                if (isDrain) "Measured drain time" else "Measured charge time",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant
                            )
                            Text(
                                HybridEtaEstimator.formatShort(match.durationMs),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                        PulseStatus("Measured", true)
                    }
                    Text(
                        "${timestamp(match.startWall)} → ${timestamp(match.endWall)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            MetricGrid(
                listOf(
                    (if (isDrain) "Drain rate" else "Charge rate") to num(match.ratePctPerHour, "%/h"),
                    "Per 10% step" to num(match.minutesPer10Pct, "min", 1),
                    "Screen on / off" to "${HybridEtaEstimator.formatShort(match.screenOnMs)} / ${HybridEtaEstimator.formatShort(match.screenOffMs)}",
                    (if (isDrain) "Avg draw · Max temp" else "Avg power · Max temp") to
                        "${num(match.avgPowerW, "W")} · ${num(maxTempDisp, tempSuffix)}"
                )
            )

            HorizontalDivider(color = colors.outlineVariant)

            // Per-App attribution section
            Text(
                if (isDrain) "Apps active during drain (${match.fromPct}% → ${match.toPct}%)"
                else "Active apps during charge (${match.fromPct}% → ${match.toPct}%)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            if (!report.usageAccessGranted) PulseNote("Foreground app time is unavailable without Usage Access. You can review feature permissions in Settings.") else if (report.loadingApps) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(
                    "Inspecting active apps in this window…",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            } else if (report.appUsages.isEmpty()) {
                Text(
                    "No foreground app activity was reported by Android during this exact window (phone was mostly idle or screen off).",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { AppUsageInspector.openSystemBatteryUsage(context) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("open_system_battery_empty")
                ) {
                    Text("Open Android System Battery Usage")
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.appUsages.forEach { appUsage ->
                        AppUsageRow(appUsage = appUsage, accent = accent)
                    }
                    PulseNote("Bars show share of observed foreground time, not battery consumption. Background app activity is not attributed.")
                }
            }
        } else {
            // No exact recorded transition yet
            Surface(
                Modifier.fillMaxWidth(),
                color = colors.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "No recorded ${report.fromPct}% → ${report.toPct}% transition yet",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    val spanText = if (report.recordedMinLevel != null && report.recordedMaxLevel != null) {
                        "Your local history currently spans ${report.recordedMinLevel}%–${report.recordedMaxLevel}%. Pick a range inside this span or keep background monitoring on."
                    } else {
                        "Turn on background monitoring so every battery % change is logged locally for exact timing and app impact."
                    }
                    Text(spanText, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)

                    report.projectedDurationMs?.let { projMs ->
                        Surface(
                            Modifier.fillMaxWidth(),
                            color = accent.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "Projected time: ~${HybridEtaEstimator.formatShort(projMs)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accent
                                )
                                report.projectionSource?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!monitoringActive) {
                            Button(
                                onClick = onStartMonitoring,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("range_start_monitoring_button")
                            ) { Text("Start Monitoring") }
                        }

                    }
                }
            }
        }
    }
}

@Composable
private fun RangePercentSliderRow(
    label: String,
    value: Int,
    testPrefix: String,
    onChange: (Int) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "$label $value%",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(72.dp)
        )
        FilledTonalIconButton(
            onClick = { if (value > 1) onChange(value - 1) },
            modifier = Modifier.size(48.dp).testTag("${testPrefix}_minus")
                .semantics { contentDescription = "Decrease $label percentage" }
        ) {
            Text("−", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(1, 100)) },
            valueRange = 1f..100f,
            modifier = Modifier.weight(1f).testTag("${testPrefix}_slider")
        )
        FilledTonalIconButton(
            onClick = { if (value < 100) onChange(value + 1) },
            modifier = Modifier.size(48.dp).testTag("${testPrefix}_plus")
                .semantics { contentDescription = "Increase $label percentage" }
        ) {
            Text("+", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AppUsageRow(
    appUsage: AppRangeUsage,
    accent: androidx.compose.ui.graphics.Color
) {
    val colors = MaterialTheme.colorScheme
    val barColor = if (appUsage.isSystemBucket) colors.secondary else accent
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                appUsage.appLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                HybridEtaEstimator.formatShort(appUsage.foregroundMs),
                style = MaterialTheme.typography.labelMedium,
                color = barColor,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.surfaceVariant)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(appUsage.shareRatio.coerceIn(0.04f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(4.dp))
                    .background(barColor)
            )
        }
    }
}
