package com.devicepulse.app

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val PulseDark = darkColorScheme(
    primary = Color(0xFF4ADE80),
    onPrimary = Color(0xFF04391A),
    primaryContainer = Color(0xFF14532D),
    onPrimaryContainer = Color(0xFFDCFCE7),
    secondary = Color(0xFF2DD4BF),
    onSecondary = Color(0xFF042F2E),
    secondaryContainer = Color(0xFF134E4A),
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    tertiaryContainer = Color(0xFF78350F),
    onTertiaryContainer = Color(0xFFFEF3C7),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    background = Color(0xFF0B160F),
    onBackground = Color(0xFFECFDF3),
    surface = Color(0xFF0E1D14),
    onSurface = Color(0xFFECFDF3),
    surfaceVariant = Color(0xFF1D3526),
    onSurfaceVariant = Color(0xFFA7D3B7),
    outline = Color(0xFF4C8061),
    outlineVariant = Color(0xFF1F3D2B),
    surfaceContainerLowest = Color(0xFF07100A),
    surfaceContainerLow = Color(0xFF122419),
    surfaceContainer = Color(0xFF162B1E),
    surfaceContainerHigh = Color(0xFF1E3928),
    surfaceContainerHighest = Color(0xFF274833)
)

internal val PulseLight = lightColorScheme(
    primary = Color(0xFF15803D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDF3E5),
    onPrimaryContainer = Color(0xFF064E3B),
    secondary = Color(0xFF0F766E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF115E59),
    tertiary = Color(0xFF92400E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF78350F),
    error = Color(0xFFDC2626),
    onError = Color.White,
    background = Color(0xFFF6F8F7),
    onBackground = Color(0xFF0D2818),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0D2818),
    surfaceVariant = Color(0xFFE7ECEA),
    onSurfaceVariant = Color(0xFF485A52),
    outline = Color(0xFF718078),
    outlineVariant = Color(0xFFD5DEDA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F4F2),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFE8EFEB),
    surfaceContainerHighest = Color(0xFFDFE8E2)
)

internal val PulseShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

internal val PulseTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
        headlineMedium = t.headlineMedium.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
        headlineSmall = t.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = t.labelMedium.copy(letterSpacing = .15.sp, fontWeight = FontWeight.SemiBold),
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
            surfaceContainerLow = Color(0xFF0A140E),
            surfaceContainer = Color(0xFF0F1D14),
            surfaceContainerHigh = Color(0xFF162A1D),
            surfaceContainerHighest = Color(0xFF1E3727)
        )
    } else {
        base
    }
}

@Composable
internal fun iconAccentColor(name: String): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (name) {
        "home", "battery" -> if (isDark) Color(0xFF4ADE80) else Color(0xFF15803D)
        "history" -> if (isDark) Color(0xFF2DD4BF) else Color(0xFF0F766E)
        "chargers", "bolt", "bell", "vibrate" -> if (isDark) Color(0xFFFBBF24) else Color(0xFF92400E)
        "diagnose", "touch" -> if (isDark) Color(0xFF34D399) else Color(0xFF059669)
        "tools", "device", "storage" -> if (isDark) Color(0xFF60A5FA) else Color(0xFF2563EB)
        "settings" -> if (isDark) Color(0xFF86EFAC) else Color(0xFF15803D)
        "temp" -> if (isDark) Color(0xFFFB923C) else Color(0xFFEA580C)
        "clock", "export", "sensor", "camera" -> if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
        "chip", "speaker" -> if (isDark) Color(0xFFA78BFA) else Color(0xFF7C3AED)
        "sun" -> if (isDark) Color(0xFFFACC15) else Color(0xFFCA8A04)
        "moon" -> if (isDark) Color(0xFF818CF8) else Color(0xFF4F46E5)
        "trash" -> if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
        else -> MaterialTheme.colorScheme.primary
    }
}

private fun pulseVector(name: String): ImageVector = when (name) {
    "bolt" -> Icons.Rounded.Bolt
    "home" -> Icons.Rounded.BatteryChargingFull
    "history" -> Icons.Rounded.QueryStats
    "chargers" -> Icons.Rounded.EvStation
    "diagnose", "tools" -> Icons.Rounded.HealthAndSafety
    "device" -> Icons.Rounded.Smartphone
    "settings" -> Icons.Rounded.Tune
    "battery" -> Icons.Rounded.BatteryFull
    "temp" -> Icons.Rounded.Thermostat
    "clock" -> Icons.Rounded.Schedule
    "chip" -> Icons.Rounded.Memory
    "storage" -> Icons.Rounded.Storage
    "export" -> Icons.Rounded.IosShare
    "bell" -> Icons.Rounded.NotificationsActive
    "arrow" -> Icons.AutoMirrored.Rounded.KeyboardArrowRight
    "sun" -> Icons.Rounded.WbSunny
    "moon" -> Icons.Rounded.Bedtime
    "camera" -> Icons.Rounded.PhotoCamera
    "trash" -> Icons.Rounded.DeleteOutline
    "touch" -> Icons.Rounded.TouchApp
    "sensor" -> Icons.Rounded.Explore
    "speaker" -> Icons.AutoMirrored.Rounded.VolumeUp
    "vibrate" -> Icons.Rounded.Vibration
    else -> Icons.Rounded.Info
}

@Composable
internal fun DevicePulseAppLogo(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = R.drawable.ic_app_brand_mark),
        contentDescription = "Charge Monitor logo",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
    )
}

@Composable
internal fun PulseGlyph(
    name: String,
    modifier: Modifier = Modifier,
    color: Color = iconAccentColor(name)
) {
    Icon(
        imageVector = pulseVector(name),
        contentDescription = null,
        tint = color,
        modifier = modifier.defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
    )
}

@Composable
internal fun PulseIcon(
    name: String,
    modifier: Modifier = Modifier,
    tint: Color = iconAccentColor(name)
) {
    val brush = Brush.linearGradient(
        colors = listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.10f))
    )
    Box(
        modifier
            .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(brush)
            .border(1.dp, tint.copy(alpha = 0.22f), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center
    ) {
        PulseGlyph(name, Modifier.size(22.dp), color = tint)
    }
}

@Composable
internal fun PulseHeading(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().semantics { heading() }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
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
            IconButton(onClick = { showInfo = true }, modifier = Modifier.size(48.dp)) {
                PulseGlyph("info", Modifier.size(18.dp).semantics { contentDescription = "About $title" }, MaterialTheme.colorScheme.primary)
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun PulseNote(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        PulseGlyph("info", Modifier.size(16.dp), MaterialTheme.colorScheme.primary)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PulseStatus(label: String, highlight: Boolean = false) {
    val tint = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    PulseTintedStatus(label, tint)
}

@Composable
internal fun PulseTintedStatus(label: String, tint: Color) {
    Surface(
        color = tint.copy(alpha = .15f),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(0.75.dp, tint.copy(alpha = 0.25f))
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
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
    val iconName = metricIcon(label)
    val accent = iconAccentColor(iconName)
    Column(
        modifier.padding(vertical = 9.dp, horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val unavailable = value == "Unavailable" || value == "No history" || value == "—"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PulseGlyph(iconName, Modifier.size(14.dp), color = accent)
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
        Text(
            value,
            style = if (unavailable) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = when {
                unavailable -> MaterialTheme.colorScheme.onSurfaceVariant
                highlight -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            },
            textAlign = TextAlign.Center
        )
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
                        val accent = iconAccentColor(metricIcon(label))
                        Surface(
                            Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.22f))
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
            val iconName = metricIcon(label)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PulseGlyph(iconName, Modifier.size(19.dp), color = iconAccentColor(iconName))
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
            }
        }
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
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            border = BorderStroke(
                                1.dp,
                                if (option == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            ),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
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
        "time" in s || "duration" in s || "uptime" in s || "sleep" in s || "est." in s || "reboot" in s -> "clock"
        "screen-on" in s || "screen on" in s -> "sun"
        "screen-off" in s || "screen off" in s -> "moon"
        "storage" in s || "retention" in s -> "storage"
        "ram" in s || "soc" in s || "abi" in s || "cpu" in s || "gpu" in s || "vulkan" in s || "core" in s -> "chip"
        "camera" in s -> "camera"
        "power" in s || "current" in s || "energy" in s || "voltage" in s || "watt" in s || "avg" in s || "peak" in s -> "bolt"
        "level" in s || "charge" in s || "capacity" in s || "battery" in s || "cycle" in s || "policy" in s || "used" in s || "health" in s || "state" in s -> "battery"
        "display" in s || "model" in s || "android" in s || "refresh" in s || "hdr" in s -> "device"
        else -> "history"
    }
}
