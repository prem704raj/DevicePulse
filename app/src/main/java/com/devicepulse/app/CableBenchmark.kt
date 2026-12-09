package com.devicepulse.app

import android.content.Intent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class CableTestResult(
    val peakW: Double,
    val avgW: Double,
    val minW: Double,
    val stabilityPct: Int,
    val startTempC: Double?,
    val endTempC: Double?,
    val tempDeltaC: Double?,
    val avgMa: Double?,
    val plug: Int?,
    val sampleCount: Int,
    val completedAtWall: Long,
    val verdictLabel: String
)

data class CableTestState(
    val running: Boolean = false,
    val elapsedSec: Int = 0,
    val totalSec: Int = 15,
    val livePowerW: Double? = null,
    val liveSamples: Int = 0,
    val result: CableTestResult? = null,
    val message: String? = null
)

object CableTestMath {
    fun summarize(
        readings: List<Reading>,
        dualCell: Boolean,
        completedAtWall: Long = System.currentTimeMillis()
    ): CableTestResult? {
        // A short test needs sustained sensor coverage; a single good sample cannot establish stability.
        if (readings.size < 12 || readings.last().elapsed - readings.first().elapsed < 12_000L) return null
        if (readings.any { it.plugged != true || it.plug != readings.first().plug }) return null
        if (readings.zipWithNext().any { (a, b) -> !Measurements.contiguous(a, b, 3_000L) }) return null
        val series = readings.mapNotNull { it.displayPowerW(dualCell)?.takeIf { w -> w.isFinite() && w >= 0.0 } }
        if (series.size < 12 || series.size.toDouble() / readings.size < 0.75 || series.average() < 0.25) return null
        val peak = series.max()
        val min = series.min()
        val avg = series.average()

        val stability = run {
            val variance = series.sumOf { (it - avg) * (it - avg) } / series.size
            val stdDev = sqrt(variance)
            val cv = (stdDev / avg).coerceIn(0.0, 1.0)
            ((1.0 - cv) * 100.0).roundToInt().coerceIn(0, 100)
        }

        val temps = readings.mapNotNull { it.temperatureC }
        val startTemp = temps.firstOrNull()
        val endTemp = temps.lastOrNull()
        val tempDelta = if (startTemp != null && endTemp != null) endTemp - startTemp else null
        val currents = readings.mapNotNull { it.displayCurrentMa(dualCell)?.takeIf { ma -> ma >= 0.0 } }
        val avgMa = currents.takeIf { it.isNotEmpty() }?.average()
        val plug = readings.lastOrNull()?.plug

        val verdict = when {
            peak >= 25.0 -> "Super Fast"
            peak >= 15.0 -> "Fast"
            peak >= 7.5 -> "Normal"
            peak >= 0.5 -> "Slow"
            else -> "Hold / Trickle"
        }

        return CableTestResult(
            peakW = peak,
            avgW = avg,
            minW = min,
            stabilityPct = stability,
            startTempC = startTemp,
            endTempC = endTemp,
            tempDeltaC = tempDelta,
            avgMa = avgMa,
            plug = plug,
            sampleCount = series.size,
            completedAtWall = completedAtWall,
            verdictLabel = verdict
        )
    }

    fun suggestedChargerName(result: CableTestResult): String {
        val source = when (result.plug) {
            1 -> "AC"
            2 -> "USB"
            4 -> "Wireless"
            else -> "Charger"
        }
        val watts = result.peakW.roundToInt().coerceAtLeast(1)
        return "$source ${watts}W Setup"
    }

    fun formatTempDelta(deltaC: Double?, tempUnit: String): String {
        if (deltaC == null) return "Unavailable"
        val scaled = if (tempUnit == "F") deltaC * 9.0 / 5.0 else deltaC
        val sign = if (scaled >= 0.05) "+" else ""
        return String.format(Locale.getDefault(), "%s%.1f%s", sign, scaled, Measurements.tempSuffix(tempUnit))
    }

    fun formatShareText(result: CableTestResult, tempUnit: String): String {
        val delta = formatTempDelta(result.tempDeltaC, tempUnit)
        val avgCurrent = result.avgMa?.let { String.format(Locale.getDefault(), "%.0f mA", it) } ?: "Unavailable"
        return buildString {
            appendLine("Charge Monitor — 15s Cable & Charger Test")
            appendLine("Verdict: ${result.verdictLabel} (${plugName(result.plug)})")
            appendLine("Peak Power: ${String.format(Locale.getDefault(), "%.1f W", result.peakW)}")
            appendLine("Avg Power: ${String.format(Locale.getDefault(), "%.1f W", result.avgW)}")
            appendLine("Avg Current: $avgCurrent")
            appendLine("Stability: ${result.stabilityPct}%")
            appendLine("Temp Change: $delta")
            append("Samples: ${result.sampleCount} · Measured 100% offline")
        }
    }
}

data class ChargerClassHint(
    val badge: String,
    val detail: String
)

object ChargerClassEstimator {
    fun estimate(powerW: Double?, plugged: Boolean?): ChargerClassHint? {
        if (plugged != true || powerW == null || powerW <= 0.3) return null
        return ChargerClassHint(
            badge = "Observed ${String.format(Locale.getDefault(), "%.1f", powerW)} W",
            detail = "Net battery power; adapter rating and PD/QC/PPS protocol are not identified."
        )
    }
}

@Composable
internal fun LiveWattageSparklineCard(
    samplesW: List<Double>,
    livePowerW: Double?,
    plugged: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val classHint = remember(livePowerW, plugged) { ChargerClassEstimator.estimate(livePowerW, plugged) }
    val accent = when {
        !plugged -> colors.secondary
        (livePowerW ?: 0.0) >= 15.0 -> colors.primary
        (livePowerW ?: 0.0) >= 7.5 -> colors.tertiary
        else -> colors.error
    }

    PulseCard(modifier = modifier.testTag("live_wattage_sparkline_card")) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.live_sparkline_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    classHint?.detail ?: if (plugged) {
                        "Measuring real-time battery-side net wattage"
                    } else {
                        "Real-time battery-side net power draw (last 60s)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            PulseTintedStatus(
                label = classHint?.badge ?: if (plugged) "Measuring" else stringResource(R.string.status_discharging),
                tint = accent
            )
        }

        if (samplesW.size >= 2) {
            val minW = samplesW.min()
            val maxW = samplesW.max()
            val curW = samplesW.last()
            val gridColor = colors.outlineVariant.copy(alpha = 0.7f)

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(66.dp)
                    .clearAndSetSemantics {
                        contentDescription = "60-second live power sparkline, now ${String.format(Locale.getDefault(), "%.1f", curW)} watts"
                    }
            ) {
                val padTop = 8f
                val padBottom = 8f
                val padX = 6f
                val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                val usableH = (size.height - padTop - padBottom).coerceAtLeast(1f)
                val span = (maxW - minW).coerceAtLeast(1.0)
                val lo = minW - span * 0.12
                val hi = maxW + span * 0.12
                val denom = (hi - lo).coerceAtLeast(1.0)

                // Subtle horizontal reference lines
                listOf(0f, 0.5f, 1f).forEach { frac ->
                    val y = padTop + usableH * frac
                    drawLine(
                        color = gridColor,
                        start = Offset(padX, y),
                        end = Offset(size.width - padX, y),
                        strokeWidth = 1f
                    )
                }

                val stepX = usableW / (samplesW.size - 1).coerceAtLeast(1)
                val points = samplesW.mapIndexed { idx, v ->
                    val x = padX + idx * stepX
                    val yFrac = ((v - lo) / denom).toFloat().coerceIn(0f, 1f)
                    val y = padTop + usableH * (1f - yFrac)
                    Offset(x, y)
                }

                val linePath = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    for (i in 1 until points.size) {
                        val prev = points[i - 1]
                        val curr = points[i]
                        val midX = (prev.x + curr.x) / 2f
                        cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                    }
                }
                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(points.last().x, size.height - padBottom)
                    lineTo(points.first().x, size.height - padBottom)
                    close()
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(accent.copy(alpha = 0.28f), Color.Transparent),
                        startY = padTop,
                        endY = size.height - padBottom
                    )
                )
                drawPath(
                    path = linePath,
                    color = accent,
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                val tip = points.last()
                drawCircle(color = accent.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = tip)
                drawCircle(color = accent, radius = 4.dp.toPx(), center = tip)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Min ${String.format(Locale.getDefault(), "%.1f W", minW)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Text(
                    "Now ${String.format(Locale.getDefault(), "%.1f W", curW)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                Text(
                    "Peak ${String.format(Locale.getDefault(), "%.1f W", maxW)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        } else {
            Text(
                stringResource(R.string.live_sparkline_waiting),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }

        if (plugged) {
            PulseNote(stringResource(R.string.live_protocol_note))
        }
    }
}

@Composable
internal fun ChargingSpeedArcGauge(
    level: Int?,
    livePowerW: Double?,
    plugged: Boolean,
    ringStatusText: String,
    verdictBadge: String,
    ringColor: Color,
    etaPrimaryText: String?,
    etaSecondaryText: String?,
    etaSourceCaption: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val levelFraction by animateFloatAsState(
        targetValue = ((level ?: 0) / 100f).coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessLow),
        label = "battery_level_arc"
    )
    val speedCapW = remember(livePowerW) {
        val w = abs(livePowerW ?: 0.0)
        when {
            w > 65.0 -> 100.0
            w > 45.0 -> 65.0
            w > 30.0 -> 45.0
            else -> 30.0
        }
    }
    val targetPowerFraction = if (plugged && (livePowerW ?: 0.0) > 0.1) {
        ((livePowerW ?: 0.0) / speedCapW).toFloat().coerceIn(0.04f, 1f)
    } else 0f
    val powerFraction by animateFloatAsState(
        targetValue = targetPowerFraction,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 180f),
        label = "charging_power_arc"
    )

    val pulseTransition = rememberInfiniteTransition(label = "gauge_glow")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.08f,
        targetValue = if (plugged) 0.20f else 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "gauge_glow_alpha"
    )

    val powerDisplay = livePowerW?.let { String.format(Locale.getDefault(), "%.1f W", it) } ?: "— W"
    val semanticDesc = buildString {
        append(level?.let { "$it percent battery" } ?: "Battery level unavailable")
        append(", ")
        append(powerDisplay)
        append(", ")
        append(verdictBadge)
        if (!etaPrimaryText.isNullOrBlank()) {
            append(", ")
            append(etaPrimaryText)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("charging_speed_arc_gauge")
            .clearAndSetSemantics { contentDescription = semanticDesc },
        contentAlignment = Alignment.Center
    ) {
        val gaugeSize = minOf(maxWidth, (234 * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)).dp)
        val trackColor = ringColor.copy(alpha = 0.15f)
        val tickColor = colors.onSurfaceVariant.copy(alpha = 0.26f)
        val innerTrackColor = colors.secondary.copy(alpha = 0.14f)

        Box(
            Modifier.size(gaugeSize),
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val startAngle = 140f
                val maxSweep = 260f
                val outerStroke = size.minDimension * 0.068f
                val innerStroke = size.minDimension * 0.036f
                val outerInset = outerStroke / 2f + size.minDimension * 0.055f
                val outerDiameter = size.minDimension - outerInset * 2f
                val outerTopLeft = Offset((size.width - outerDiameter) / 2f, (size.height - outerDiameter) / 2f)
                val outerArcSize = Size(outerDiameter, outerDiameter)
                val center = Offset(size.width / 2f, size.height / 2f)

                // Soft radial halo behind active gauge
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ringColor.copy(alpha = pulseAlpha), Color.Transparent),
                        center = center,
                        radius = size.minDimension * 0.48f
                    ),
                    radius = size.minDimension * 0.48f,
                    center = center
                )

                // Precision dial ticks around outer rim
                val tickCount = 20
                val tickOuterR = size.minDimension / 2f - 2f
                val tickInnerR = tickOuterR - size.minDimension * 0.028f
                for (i in 0..tickCount) {
                    val fraction = i.toFloat() / tickCount
                    val angleDeg = startAngle + maxSweep * fraction
                    val rad = angleDeg * PI / 180.0
                    val isMajor = i % 5 == 0
                    val innerR = if (isMajor) tickInnerR - 3f else tickInnerR
                    val start = Offset(
                        center.x + (cos(rad) * innerR).toFloat(),
                        center.y + (sin(rad) * innerR).toFloat()
                    )
                    val end = Offset(
                        center.x + (cos(rad) * tickOuterR).toFloat(),
                        center.y + (sin(rad) * tickOuterR).toFloat()
                    )
                    drawLine(
                        color = if (fraction <= levelFraction) ringColor.copy(alpha = 0.65f) else tickColor,
                        start = start,
                        end = end,
                        strokeWidth = if (isMajor) 2.5f else 1.5f,
                        cap = StrokeCap.Round
                    )
                }

                // Outer battery % track
                drawArc(
                    color = trackColor,
                    startAngle = startAngle,
                    sweepAngle = maxSweep,
                    useCenter = false,
                    topLeft = outerTopLeft,
                    size = outerArcSize,
                    style = Stroke(width = outerStroke, cap = StrokeCap.Round)
                )

                // Outer battery % active arc
                val levelSweep = (maxSweep * levelFraction).coerceAtLeast(if ((level ?: 0) > 0) 4f else 0f)
                if (levelSweep > 0f) {
                    drawArc(
                        color = ringColor,
                        startAngle = startAngle,
                        sweepAngle = levelSweep,
                        useCenter = false,
                        topLeft = outerTopLeft,
                        size = outerArcSize,
                        style = Stroke(width = outerStroke, cap = StrokeCap.Round)
                    )
                }

                // Inner charging speed (Watts) arc when plugged in
                val innerInset = outerInset + outerStroke * 0.92f
                val innerDiameter = size.minDimension - innerInset * 2f
                val innerTopLeft = Offset((size.width - innerDiameter) / 2f, (size.height - innerDiameter) / 2f)
                val innerArcSize = Size(innerDiameter, innerDiameter)
                drawArc(
                    color = innerTrackColor,
                    startAngle = startAngle,
                    sweepAngle = maxSweep,
                    useCenter = false,
                    topLeft = innerTopLeft,
                    size = innerArcSize,
                    style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                )
                if (powerFraction > 0f) {
                    val powerSweep = maxSweep * powerFraction
                    drawArc(
                        color = ringColor.copy(alpha = 0.9f),
                        startAngle = startAngle,
                        sweepAngle = powerSweep,
                        useCenter = false,
                        topLeft = innerTopLeft,
                        size = innerArcSize,
                        style = Stroke(width = innerStroke, cap = StrokeCap.Round)
                    )
                    // Tip dot on live speed arc
                    val tipAngleRad = (startAngle + powerSweep) * PI / 180.0
                    val innerR = innerDiameter / 2f
                    val tipOffset = Offset(
                        center.x + (cos(tipAngleRad) * innerR).toFloat(),
                        center.y + (sin(tipAngleRad) * innerR).toFloat()
                    )
                    drawCircle(
                        color = ringColor,
                        radius = innerStroke * 0.72f,
                        center = tipOffset
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (plugged) {
                        PulseGlyph("bolt", Modifier.size(16.dp), color = ringColor)
                    }
                    Text(
                        text = powerDisplay,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = ringColor,
                        maxLines = 1
                    )
                }
                Text(
                    text = level?.let { "$it%" } ?: "—",
                    style = MaterialTheme.typography.headlineLarge,
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 1
                )
                Text(
                    text = ringStatusText,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!etaPrimaryText.isNullOrBlank()) {
                    Surface(
                        color = ringColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = etaPrimaryText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = ringColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
                if (!etaSecondaryText.isNullOrBlank()) {
                    Text(
                        text = etaSecondaryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
    if (!etaSourceCaption.isNullOrBlank()) {
        Text(
            text = etaSourceCaption,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
internal fun CableTestCard(
    state: CableTestState,
    plugged: Boolean,
    tempUnit: String,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onSaveProfile: (charger: String, cable: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var draftCharger by rememberSaveable { mutableStateOf("") }
    var draftCable by rememberSaveable { mutableStateOf("") }
    var savedNotice by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state.result?.completedAtWall) {
        savedNotice = null
    }

    PulseCard(modifier = modifier.testTag("cable_test_card")) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PulseIcon("chargers", Modifier.size(38.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(R.string.cable_test_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.cable_test_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
            state.result?.let { res ->
                if (!state.running) {
                    PulseStatus(res.verdictLabel, res.peakW >= 15.0)
                }
            }
        }

        PulseNote("Measures current conditions, not maximum adapter capability. Prefer a cool phone at 20–60% charge and similar screen activity when comparing setups.")
        if (state.running) {
            val remaining = (state.totalSec - state.elapsedSec).coerceAtLeast(0)
            val progress = (state.elapsedSec.toFloat() / state.totalSec.coerceAtLeast(1)).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "${remaining}s left · Live ${num(state.livePowerW, "W")} (${state.liveSamples} samples)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("cancel_cable_test_button")
                ) { Text(stringResource(R.string.btn_stop)) }
            }
        } else {
            state.result?.let { res ->
                MetricGrid(
                    listOf(
                        "Peak power" to String.format(Locale.getDefault(), "%.1f W", res.peakW),
                        "Avg power" to String.format(Locale.getDefault(), "%.1f W", res.avgW),
                        "Stability" to "${res.stabilityPct}%",
                        "Temp change" to CableTestMath.formatTempDelta(res.tempDeltaC, tempUnit)
                    )
                )
                savedNotice?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = colors.primary)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            draftCharger = CableTestMath.suggestedChargerName(res)
                            draftCable = ""
                            showSaveDialog = true
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("save_cable_profile_button")
                    ) { Text(stringResource(R.string.cable_test_save_profile)) }
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "15s Cable & Charger Test Result")
                                putExtra(Intent.EXTRA_TEXT, CableTestMath.formatShareText(res, tempUnit))
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Share 15s Test Result")) }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("share_cable_test_button")
                    ) { Text(stringResource(R.string.btn_share)) }
                }
                OutlinedButton(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("start_cable_test_button")
                ) { Text(stringResource(R.string.cable_test_run_again)) }
            } ?: run {
                Button(
                    onClick = onStart,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("start_cable_test_button")
                ) {
                    Text(if (plugged) stringResource(R.string.cable_test_start) else stringResource(R.string.cable_test_plug_prompt))
                }
            }
        }

        state.message?.let { msg ->
            Text(
                msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (state.result == null && !state.running) colors.error else colors.onSurfaceVariant
            )
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Tested Charger Profile") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Save this charger & cable setup to Chargers Lab so you can compare it across full charging sessions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = draftCharger,
                        onValueChange = { draftCharger = it.take(80) },
                        label = { Text("Charger / adapter name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftCable,
                        onValueChange = { draftCable = it.take(80) },
                        label = { Text("Cable (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = draftCharger.trim()
                        if (name.isNotEmpty()) {
                            onSaveProfile(name, draftCable.trim())
                            savedNotice = null
                            showSaveDialog = false
                        }
                    },
                    enabled = draftCharger.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }
}
