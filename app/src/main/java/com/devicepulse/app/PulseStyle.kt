package com.devicepulse.app

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val PulseDark = darkColorScheme(
    primary = Color(0xFF9BD4A6),
    onPrimary = Color(0xFF003919),
    primaryContainer = Color(0xFF244E32),
    onPrimaryContainer = Color(0xFFD1F1D8),
    secondary = Color(0xFFB8CBB9),
    onSecondary = Color(0xFF263B2B),
    secondaryContainer = Color(0xFF344538),
    onSecondaryContainer = Color(0xFFD4E8D6),
    background = Color(0xFF131614),
    onBackground = Color(0xFFE9EEE9),
    surface = Color(0xFF131614),
    onSurface = Color(0xFFE9EEE9),
    surfaceVariant = Color(0xFF333B35),
    onSurfaceVariant = Color(0xFFB9C5BC),
    outline = Color(0xFF849087),
    outlineVariant = Color(0xFF2E3530),
    surfaceContainerLowest = Color(0xFF0E100E),
    surfaceContainerLow = Color(0xFF1A1F1B),
    surfaceContainer = Color(0xFF202521),
    surfaceContainerHigh = Color(0xFF2A302B),
    surfaceContainerHighest = Color(0xFF343B35)
)

internal val PulseLight = lightColorScheme(
    primary = Color(0xFF1E6E3B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F3DF),
    onPrimaryContainer = Color(0xFF0C3B1D),
    secondary = Color(0xFF4F6354),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1ECE4),
    onSecondaryContainer = Color(0xFF1C2E21),
    background = Color(0xFFF4F7F4),
    onBackground = Color(0xFF151E18),
    surface = Color(0xFFF4F7F4),
    onSurface = Color(0xFF151E18),
    surfaceVariant = Color(0xFFE5EBE6),
    onSurfaceVariant = Color(0xFF4D5C53),
    outline = Color(0xFF748178),
    outlineVariant = Color(0xFFDCE3DD),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFECF1ED),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFE7EDE8),
    surfaceContainerHighest = Color(0xFFDFE6E0)
)

internal val PulseShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

internal val PulseTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
        headlineMedium = t.headlineMedium.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
        headlineSmall = t.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = t.labelMedium.copy(letterSpacing = .15.sp),
        bodySmall = t.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp)
    )
}

@Composable
internal fun pulseColorScheme(isDark: Boolean, dynamicColor: Boolean, amoledDark: Boolean): ColorScheme {
    val context = LocalContext.current
    val base = if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (isDark) PulseDark else PulseLight
    }
    return if (isDark && amoledDark) {
        base.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0B0D0C),
            surfaceContainer = Color(0xFF111412),
            surfaceContainerHigh = Color(0xFF1A1E1C),
            surfaceContainerHighest = Color(0xFF232825)
        )
    } else {
        base
    }
}

@Composable
internal fun PulseGlyph(
    name: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary
) {
    Canvas(modifier.defaultMinSize(minWidth = 24.dp, minHeight = 24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(x: Float, y: Float, u: Float, v: Float) =
                drawLine(color, Offset(x, y), Offset(u, v), 1.9f, StrokeCap.Round)

            fun path(vararg coords: Float, closed: Boolean = false, filled: Boolean = false) {
                val p = Path().apply {
                    moveTo(coords[0], coords[1])
                    for (i in 2 until coords.size step 2) lineTo(coords[i], coords[i + 1])
                    if (closed) close()
                }
                if (filled) drawPath(p, color) else drawPath(p, color, style = stroke)
            }

            fun rect(x: Float, y: Float, w: Float, h: Float, r: Float = 2f) =
                drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r), style = stroke)

            when (name) {
                "bolt" -> path(13f, 2f, 4f, 13f, 11f, 13f, 10f, 22f, 20f, 10f, 13f, 10f, closed = true, filled = true)
                "home" -> path(3f, 10f, 12f, 3f, 21f, 10f, 21f, 21f, 15f, 21f, 15f, 14f, 9f, 14f, 9f, 21f, 3f, 21f, closed = true)
                "history" -> {
                    line(5f, 20f, 5f, 13f)
                    line(12f, 20f, 12f, 8f)
                    line(19f, 20f, 19f, 3f)
                }
                "chargers" -> {
                    rect(7f, 7f, 10f, 9f, 2.5f)
                    line(9.5f, 3f, 9.5f, 7f)
                    line(14.5f, 3f, 14.5f, 7f)
                    line(12f, 16f, 12f, 21f)
                }
                "device" -> {
                    rect(6f, 2f, 12f, 20f, 3f)
                    line(10f, 18f, 14f, 18f)
                }
                "settings" -> {
                    drawCircle(color, 6.5f, Offset(12f, 12f), style = stroke)
                    drawCircle(color, 2.5f, Offset(12f, 12f), style = stroke)
                    for (i in 0 until 8) {
                        val a = i * Math.PI / 4
                        val x = kotlin.math.cos(a).toFloat()
                        val y = kotlin.math.sin(a).toFloat()
                        line(12 + x * 7.5f, 12 + y * 7.5f, 12 + x * 10f, 12 + y * 10f)
                    }
                }
                "battery" -> {
                    rect(3f, 7f, 17f, 10f)
                    line(22f, 10f, 22f, 14f)
                    line(6f, 12f, 14f, 12f)
                }
                "temp" -> {
                    rect(9f, 2f, 6f, 15f, 3f)
                    drawCircle(color, 4f, Offset(12f, 18f), style = stroke)
                    line(12f, 7f, 12f, 18f)
                }
                "clock" -> {
                    drawCircle(color, 9f, Offset(12f, 12f), style = stroke)
                    path(12f, 6f, 12f, 12f, 16f, 14f)
                }
                "chip" -> {
                    rect(5f, 5f, 14f, 14f)
                    rect(9f, 9f, 6f, 6f)
                    for (i in listOf(8f, 12f, 16f)) {
                        line(i, 2f, i, 5f)
                        line(i, 19f, i, 22f)
                        line(2f, i, 5f, i)
                        line(19f, i, 22f, i)
                    }
                }
                "storage" -> {
                    drawOval(color, Offset(4f, 3f), Size(16f, 6f), style = stroke)
                    line(4f, 6f, 4f, 18f)
                    line(20f, 6f, 20f, 18f)
                    drawArc(color, 0f, 180f, false, Offset(4f, 9f), Size(16f, 6f), style = stroke)
                    drawArc(color, 0f, 180f, false, Offset(4f, 15f), Size(16f, 6f), style = stroke)
                }
                "export" -> {
                    path(12f, 3f, 12f, 15f, 7f, 10f)
                    path(12f, 15f, 17f, 10f)
                    path(3f, 15f, 3f, 21f, 21f, 21f, 21f, 15f)
                }
                "shield" -> {
                    path(12f, 2f, 21f, 6f, 20f, 15f, 12f, 22f, 4f, 15f, 3f, 6f, closed = true)
                    path(8f, 12f, 11f, 15f, 16f, 9f)
                }
                "bell" -> {
                    path(5f, 17f, 7f, 14f, 7f, 8f, 9f, 5f, 15f, 5f, 17f, 8f, 17f, 14f, 19f, 17f, closed = true)
                    line(10f, 20f, 14f, 20f)
                }
                "arrow" -> path(9f, 5f, 16f, 12f, 9f, 19f)
                "sun" -> {
                    drawCircle(color, 5f, Offset(12f, 12f), style = stroke)
                    for (i in 0 until 8) {
                        val a = i * Math.PI / 4
                        val x = kotlin.math.cos(a).toFloat()
                        val y = kotlin.math.sin(a).toFloat()
                        line(12 + 8 * x, 12 + 8 * y, 12 + 10 * x, 12 + 10 * y)
                    }
                }
                "moon" -> {
                    drawArc(color, 50f, 270f, false, Offset(3f, 3f), Size(18f, 18f), style = stroke)
                    path(17.8f, 5.1f, 12f, 8f, 13f, 14f, 19f, 17f)
                }
                "camera" -> {
                    rect(3f, 6f, 18f, 14f, 3f)
                    drawCircle(color, 3.8f, Offset(12f, 13f), style = stroke)
                    path(8f, 6f, 9.5f, 3.5f, 14.5f, 3.5f, 16f, 6f)
                }
                "trash" -> {
                    line(4f, 6f, 20f, 6f)
                    path(9f, 6f, 9f, 3.5f, 15f, 3.5f, 15f, 6f)
                    path(6f, 6f, 7f, 20f, 17f, 20f, 18f, 6f)
                }
                else -> {
                    drawCircle(color, 9f, Offset(12f, 12f), style = stroke)
                    line(12f, 10f, 12f, 17f)
                    drawCircle(color, 1f, Offset(12f, 7f))
                }
            }
        }
    }
}

@Composable
internal fun PulseIcon(
    name: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    Box(
        modifier.defaultMinSize(minWidth = 38.dp, minHeight = 38.dp)
            .background(tint.copy(alpha = .13f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        PulseGlyph(name, Modifier.size(22.dp), color = tint)
    }
}

@Composable
internal fun PulseHeading(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().semantics { heading() }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PulseSection(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    infoText: String? = null
) {
    var showInfo by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (infoText != null) {
            IconButton(onClick = { showInfo = true }, modifier = Modifier.size(36.dp)) {
                PulseGlyph("info", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (showInfo && infoText != null) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(title) },
            text = { Text(infoText, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text("Got it") } }
        )
    }
}

@Composable
internal fun PulseCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun PulseNote(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        PulseGlyph("info", Modifier.size(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PulseStatus(label: String, highlight: Boolean = false) {
    val tint = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(color = tint.copy(alpha = .14f), shape = RoundedCornerShape(24.dp)) {
        Text(
            label,
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = tint
        )
    }
}

@Composable
internal fun PulseMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    highlight: Boolean = false
) {
    Column(
        modifier.padding(vertical = 8.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val unavailable = value == "Unavailable" || value == "No history" || value == "—"
        Text(
            value,
            style = if (unavailable) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = when {
                unavailable -> MaterialTheme.colorScheme.onSurfaceVariant
                highlight -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            },
            textAlign = TextAlign.Center
        )
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (sub != null) {
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun MetricGrid(metrics: List<Pair<String, String>>) {
    BoxWithConstraints {
        val effective = maxWidth.value / LocalDensity.current.fontScale
        val columns = if (effective >= 660) 3 else if (effective >= 260) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            metrics.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (label, value) ->
                        Surface(
                            Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium
                        ) {
                            PulseMetric(label, value, Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp))
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun DetailRows(rows: List<Pair<String, String>>) {
    PulseCard {
        rows.forEachIndexed { i, (label, value) ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 34.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PulseGlyph(metricIcon(label), Modifier.size(18.dp))
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
internal fun MenuRow(title: String, subtitle: String, icon: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PulseIcon(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PulseGlyph("arrow", Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun Choices(options: List<String>, current: String, change: (String) -> Unit) {
    BoxWithConstraints {
        val effective = maxWidth.value / LocalDensity.current.fontScale
        val columns = when {
            options.all { it.length <= 4 } && effective >= options.size * 52 -> options.size
            options.size <= 3 && effective >= 265 -> options.size
            options.size == 4 && options.all { it.length <= 8 } && effective >= 320 -> 4
            effective >= 500 -> minOf(4, options.size)
            effective >= 235 -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.chunked(columns).forEach { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { option ->
                        FilterChip(
                            selected = option == current,
                            onClick = { change(option) },
                            label = {
                                Text(
                                    option,
                                    Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            },
                            modifier = Modifier.weight(1f),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        )
                    }
                    repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
internal fun ToggleRow(label: String, checked: Boolean, subtitle: String? = null, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = change,
            modifier = Modifier.semantics { contentDescription = label }
        )
    }
}

internal fun metricIcon(label: String): String {
    val s = label.lowercase()
    return when {
        "temp" in s || "thermal" in s -> "temp"
        "time" in s || "duration" in s || "uptime" in s || "sleep" in s || "est." in s -> "clock"
        "screen-on" in s || "screen on" in s -> "sun"
        "screen-off" in s || "screen off" in s -> "moon"
        "storage" in s || "retention" in s -> "storage"
        "ram" in s || "soc" in s || "abi" in s || "cpu" in s || "gpu" in s || "vulkan" in s || "core" in s -> "chip"
        "camera" in s -> "camera"
        "power" in s || "current" in s || "energy" in s || "voltage" in s || "watt" in s || "avg" in s || "peak" in s -> "bolt"
        "level" in s || "charge" in s || "capacity" in s || "battery" in s || "cycle" in s || "policy" in s || "used" in s -> "battery"
        "display" in s || "model" in s || "android" in s || "refresh" in s || "hdr" in s -> "device"
        else -> "history"
    }
}
