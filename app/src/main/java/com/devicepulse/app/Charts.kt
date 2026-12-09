package com.devicepulse.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

internal data class ChartPoint(
    val wall: Long,
    val value: Double,
    val continuous: Boolean,
    val plugged: Boolean,
    val segment: Int = 0
)

internal object ChartSampler {
    /**
     * Downsamples dense time-series points using min-max bucket decimation so spikes/valleys
     * are preserved while capping Canvas draw operations around ~160 points.
     */
    fun downsample(points: List<Sample>, measure: (Sample) -> Double?, maxPoints: Int = 160): List<ChartPoint> {
        val raw = mutableListOf<ChartPoint>()
        var prev: Sample? = null
        var segment = 0
        for (s in points) {
            val v = measure(s)
            if (v != null && v.isFinite()) {
                val contiguous = prev?.let { s.follows(it) } ?: false
                if (!contiguous) segment++
                raw += ChartPoint(s.wall, v, contiguous, s.plug != null && s.plug != 0, segment)
                prev = s
            } else {
                prev = null
            }
        }
        if (raw.size <= maxPoints || maxPoints < 4) return raw
        val bucketCount = maxPoints / 2
        val result = ArrayList<ChartPoint>(maxPoints)
        for (b in 0 until bucketCount) {
            val start = b * raw.size / bucketCount
            val end = ((b + 1) * raw.size / bucketCount).coerceAtLeast(start + 1)
            val slice = raw.subList(start, end)
            val minIdx = slice.indices.minBy { slice[it].value }
            val maxIdx = slice.indices.maxBy { slice[it].value }
            if (minIdx == maxIdx) {
                result += slice[minIdx]
            } else if (minIdx < maxIdx) {
                result += slice[minIdx]
                result += slice[maxIdx]
            } else {
                result += slice[maxIdx]
                result += slice[minIdx]
            }
        }
        return result.mapIndexed { index, point ->
            point.copy(continuous = index > 0 && point.segment == result[index - 1].segment)
        }
    }

    fun nearestIndex(points: List<ChartPoint>, earliest: Long, span: Long, fractionX: Float): Int {
        if (points.isEmpty()) return 0
        val targetWall = earliest + (fractionX.coerceIn(0f, 1f) * span).toLong()
        return points.indices.minBy { abs(points[it].wall - targetWall) }
    }
}

@Composable
internal fun ChartCard(
    title: String,
    points: List<Sample>,
    measure: (Sample) -> Double?,
    unit: String,
    fixedMin: Double? = null,
    fixedMax: Double? = null,
    infoText: String? = null
) {
    val decimated = remember(points, unit, measure) { ChartSampler.downsample(points, measure) }
    var scrubIndex by remember(points, unit) { mutableStateOf<Int?>(null) }
    val color = MaterialTheme.colorScheme.primary
    val guide = MaterialTheme.colorScheme.outlineVariant
    val scrim = MaterialTheme.colorScheme.surface

    PulseCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PulseSection(title = title, infoText = infoText)
            if (decimated.size < 2) {
                Box(
                    Modifier.fillMaxWidth().height(84.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Not enough recorded measurements yet.",
                        Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                return@Column
            }
            val minVal = decimated.minOf { it.value }
            val maxVal = decimated.maxOf { it.value }
            val low = fixedMin ?: minVal
            val high = (fixedMax ?: maxVal).coerceAtLeast(low + .01)
            val earliest = decimated.first().wall
            val latest = decimated.last().wall
            val span = (latest - earliest).coerceAtLeast(1L)
            val activeIdx = scrubIndex?.coerceIn(0, decimated.lastIndex)
            val activePoint = activeIdx?.let { decimated[it] }
            if (activePoint != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${num(activePoint.value, unit)} · ${timestamp(activePoint.wall)}${if (activePoint.plugged) " · Charging" else ""}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        TextButton(
                            onClick = { scrubIndex = null },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text("Clear", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            } else {
                Text(
                    "Range ${num(minVal, unit)} – ${num(maxVal, unit)} · Latest ${num(decimated.last().value, unit)} · Tap or drag to inspect",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    Modifier.height(140.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    (0..4).forEach { i ->
                        Text(
                            num(high - (high - low) * i / 4, unit, if (unit == "%") 0 else 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Canvas(
                    Modifier.weight(1f).height(140.dp)
                        .pointerInput(decimated) {
                            detectTapGestures { pos ->
                                if (size.width > 0) {
                                    val idx = ChartSampler.nearestIndex(decimated, earliest, span, pos.x / size.width)
                                    scrubIndex = if (scrubIndex == idx) null else idx
                                }
                            }
                        }
                        .pointerInput(decimated) {
                            detectHorizontalDragGestures(
                                onDragStart = { pos ->
                                    if (size.width > 0) scrubIndex = ChartSampler.nearestIndex(decimated, earliest, span, pos.x / size.width)
                                },
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    if (size.width > 0) scrubIndex = ChartSampler.nearestIndex(decimated, earliest, span, change.position.x / size.width)
                                }
                            )
                        }
                        .semantics {
                            contentDescription = "$title; range ${num(low, unit)} to ${num(high, unit)}; latest ${num(decimated.last().value, unit)}"
                        }
                ) {
                    if (size.minDimension <= 0f) return@Canvas
                    repeat(5) { i ->
                        val y = size.height * i / 4
                        drawLine(guide, Offset(0f, y), Offset(size.width, y), 1f)
                    }
                    fun pos(p: ChartPoint): Offset {
                        val x = ((p.wall - earliest).toDouble() / span * size.width).toFloat()
                        val y = (size.height * (1 - (p.value - low) / (high - low))).toFloat().coerceIn(0f, size.height)
                        return Offset(x, y)
                    }

                    val strokePath = Path()
                    val fillPath = Path()
                    val fillBrush = Brush.verticalGradient(
                        colors = listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0.0f)),
                        startY = 0f,
                        endY = size.height
                    )

                    var segmentOpen = false
                    var segStart = Offset.Zero
                    var segLast = Offset.Zero

                    decimated.forEachIndexed { idx, pt ->
                        val cur = pos(pt)
                        val joinPrev = idx > 0 && pt.continuous
                        if (unit == "%" && joinPrev && pt.plugged && decimated[idx - 1].plugged) {
                            val prevPos = pos(decimated[idx - 1])
                            drawRect(
                                color.copy(alpha = 0.08f),
                                Offset(prevPos.x, 0f),
                                Size((cur.x - prevPos.x).coerceAtLeast(0f), size.height)
                            )
                        }
                        if (!joinPrev) {
                            if (segmentOpen) {
                                fillPath.lineTo(segLast.x, size.height)
                                fillPath.lineTo(segStart.x, size.height)
                                fillPath.close()
                                drawPath(fillPath, fillBrush)
                                fillPath.rewind()
                            }
                            strokePath.moveTo(cur.x, cur.y)
                            fillPath.moveTo(cur.x, cur.y)
                            segStart = cur
                            segmentOpen = true
                        } else {
                            strokePath.lineTo(cur.x, cur.y)
                            fillPath.lineTo(cur.x, cur.y)
                        }
                        segLast = cur
                    }
                    if (segmentOpen) {
                        fillPath.lineTo(segLast.x, size.height)
                        fillPath.lineTo(segStart.x, size.height)
                        fillPath.close()
                        drawPath(fillPath, fillBrush)
                    }
                    drawPath(
                        strokePath,
                        color = color,
                        style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    if (activePoint != null) {
                        val ptPos = pos(activePoint)
                        drawLine(
                            color.copy(alpha = 0.55f),
                            Offset(ptPos.x, 0f),
                            Offset(ptPos.x, size.height),
                            strokeWidth = 2f
                        )
                        drawCircle(color = scrim, radius = 9f, center = ptPos)
                        drawCircle(color = color, radius = 6f, center = ptPos)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(timestamp(earliest), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(timestamp(latest), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun WattageCurveCard(samples: List<Sample>, dualCell: Boolean = false) {
    val buckets = remember(samples, dualCell) {
        samples.mapNotNull { s ->
            val pct = s.level ?: return@mapNotNull null
            val w = s.reading().displayPowerW(dualCell)?.takeIf { it > 0.0 } ?: return@mapNotNull null
            pct to w
        }.groupBy({ it.first }, { it.second })
            .toSortedMap()
            .map { (pct, ws) -> pct to ws.average() }
    }
    if (buckets.size < 2) return
    val color = MaterialTheme.colorScheme.primary
    val guide = MaterialTheme.colorScheme.outlineVariant
    val maxW = buckets.maxOf { it.second }.coerceAtLeast(1.0)
    val minPct = buckets.first().first
    val maxPct = buckets.last().first.coerceAtLeast(minPct + 1)

    PulseCard {
        PulseSection(
            title = "Charging wattage curve (W vs %)",
            subtitle = "Shows thermal tapering as the battery approaches full"
        )
        Canvas(
            Modifier.fillMaxWidth().height(120.dp).semantics {
                contentDescription = "Charging wattage curve from $minPct% to $maxPct%, peak ${num(maxW, "W")}"
            }
        ) {
            if (size.minDimension <= 0f) return@Canvas
            repeat(4) { i ->
                val y = size.height * i / 3
                drawLine(guide, Offset(0f, y), Offset(size.width, y), 1f)
            }
            val path = Path()
            buckets.forEachIndexed { idx, (pct, w) ->
                val x = ((pct - minPct).toFloat() / (maxPct - minPct) * size.width).coerceIn(0f, size.width)
                val y = (size.height * (1.0 - w / maxW)).toFloat().coerceIn(0f, size.height)
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = color, style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("$minPct%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Peak ${num(maxW, "W")}", style = MaterialTheme.typography.labelSmall, color = color)
            Text("$maxPct%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun DayBars(start: LocalDate, count: Int, days: List<Daily>) {
    val byDay = days.associateBy { it.day }
    val values = (0 until count).map { byDay[start.plusDays(it.toLong()).toEpochDay()] }
    val maxMs = values.maxOfOrNull { it?.observedMs ?: 0L }?.coerceAtLeast(1L) ?: 1L
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val missing = MaterialTheme.colorScheme.outlineVariant
    PulseCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PulseSection("Observed time by day", subtitle = "Primary: connected · Secondary: unplugged")
            Canvas(
                Modifier.fillMaxWidth().height(110.dp).semantics {
                    contentDescription = values.mapIndexed { i, d ->
                        "${start.plusDays(i.toLong())}: ${d?.let { duration(it.observedMs) } ?: "no data"}"
                    }.joinToString("; ")
                }
            ) {
                val step = size.width / count.coerceAtLeast(1)
                values.forEachIndexed { i, d ->
                    val x = i * step + step * .15f
                    if (d == null) {
                        drawLine(missing, Offset(x, size.height - 2), Offset(x + step * .7f, size.height - 2), 2f)
                    } else {
                        val h = d.observedMs.toFloat() / maxMs * size.height
                        val connected = d.pluggedMs.toFloat() / maxMs * size.height
                        drawRect(secondary.copy(alpha = 0.55f), Offset(x, size.height - h), Size(step * .7f, h))
                        drawRect(primary, Offset(x, size.height - connected), Size(step * .7f, connected))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(start.format(DateTimeFormatter.ofPattern("d MMM")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Max ${duration(maxMs)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun CapacityTrendCard(points: List<CapacityPoint>, designCapacity: Int? = null) {
    if (points.size < 2) return
    val color = MaterialTheme.colorScheme.primary
    val guide = MaterialTheme.colorScheme.outlineVariant
    val values = points.map { it.mah }
    val minMah = (values.min() * 0.96).coerceAtLeast(100.0)
    val maxMah = (values.max() * 1.04).coerceAtLeast(minMah + 50.0)
    PulseCard {
        PulseSection(
            title = "Estimated capacity trend (${points.size} sessions)",
            subtitle = "Latest ${num(points.last().mah, "mAh", 0)}${designCapacity?.let { " · ${num(points.last().mah / it * 100, "%", 0)} of $it mAh" }.orEmpty()}"
        )
        Canvas(
            Modifier.fillMaxWidth().height(110.dp).semantics {
                contentDescription = "Capacity trend across ${points.size} sessions, latest ${num(points.last().mah, "mAh", 0)}"
            }
        ) {
            if (size.minDimension <= 0f) return@Canvas
            repeat(4) { i ->
                val y = size.height * i / 3
                drawLine(guide, Offset(0f, y), Offset(size.width, y), 1f)
            }
            val path = Path()
            val span = (points.size - 1).coerceAtLeast(1)
            points.forEachIndexed { i, p ->
                val x = i.toFloat() / span * size.width
                val y = (size.height * (1.0 - (p.mah - minMah) / (maxMah - minMah))).toFloat().coerceIn(0f, size.height)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                drawCircle(color, radius = 5f, center = Offset(x, y))
            }
            drawPath(path, color = color, style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(timestamp(points.first().wall), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(timestamp(points.last().wall), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
