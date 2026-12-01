package com.devicepulse.app

import android.Manifest
import android.app.NotificationManager
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.BatteryManager as BM
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var inPipState by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PulseScreen(
                inPip = inPipState,
                enterPip = {
                    val params = PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 10))
                        .build()
                    runCatching { enterPictureInPictureMode(params) }
                }
            )
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipState = isInPictureInPictureMode
    }
}

internal fun num(value: Double?, unit: String, decimals: Int = 1): String =
    value?.let { String.format(Locale.getDefault(), "%.${decimals}f %s", it, unit) } ?: "Unavailable"

internal fun timestamp(t: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(t))

internal fun duration(ms: Long): String = "${ms / 3_600_000}h ${ms / 60_000 % 60}m ${ms / 1000 % 60}s"

internal fun plugName(p: Int?): String = when (p) {
    0 -> "Unplugged"
    BM.BATTERY_PLUGGED_AC -> "AC"
    BM.BATTERY_PLUGGED_USB -> "USB"
    BM.BATTERY_PLUGGED_WIRELESS -> "Wireless"
    8 -> "Dock"
    null -> "Unknown"
    else -> "External power"
}

internal fun statusName(r: Reading): String = when (r.status) {
    BM.BATTERY_STATUS_CHARGING -> "Charging"
    BM.BATTERY_STATUS_DISCHARGING -> "Discharging"
    BM.BATTERY_STATUS_FULL -> "Full"
    BM.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
    else -> "Unknown status"
}

internal fun healthName(h: Int?): String = when (h) {
    2 -> "Good"
    3 -> "Overheat"
    4 -> "Dead"
    5 -> "Over voltage"
    6 -> "Unspecified failure"
    7 -> "Cold"
    else -> "Unavailable"
}

internal fun thermalName(t: Int?): String = when (t) {
    0 -> "None"
    1 -> "Light"
    2 -> "Moderate"
    3 -> "Severe"
    4 -> "Critical"
    5 -> "Emergency"
    6 -> "Shutdown"
    else -> "Unavailable"
}

private enum class Page(val title: String, val symbol: String) {
    LIVE("Live", "home"),
    HISTORY("History", "history"),
    CHARGERS("Chargers", "chargers"),
    DEVICE("Device", "device")
}

@Composable
private fun MiniPipHud(r: Reading?, p: Preferences) {
    val suffix = Measurements.tempSuffix(p.tempUnit)
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                "${r?.level?.let { "$it%" } ?: "—"} · ${r?.let(::statusName) ?: "DevicePulse"}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                listOfNotNull(
                    r?.displayPowerW(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.1f W", it) },
                    r?.displayCurrentMa(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.0f mA", it) },
                    r?.displayTemp(p.tempUnit)?.let { String.format(Locale.getDefault(), "%.1f%s", it, suffix) }
                ).ifEmpty { listOf("Waiting for telemetry") }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun PulseScreen(
    vm: PulseViewModel = viewModel(),
    inPip: Boolean = false,
    enterPip: () -> Unit = {}
) {
    val reading by vm.readings.collectAsStateWithLifecycle()
    val p by vm.preferences.collectAsStateWithLifecycle()
    val samples by vm.samples.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val days by vm.days.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val attributed by vm.attributed.collectAsStateWithLifecycle()
    val dischargeCycle by vm.dischargeCycle.collectAsStateWithLifecycle()
    val liveMeter by vm.liveMeter.collectAsStateWithLifecycle()
    val detail by vm.detailSamples.collectAsStateWithLifecycle()
    val active by vm.monitoring.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    var page by rememberSaveable { mutableStateOf(Page.LIVE) }
    var selectedSession by rememberSaveable { mutableStateOf<Long?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(selectedSession) { vm.choose(selectedSession) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun notificationsEnabled(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled() &&
            manager.getNotificationChannel("alerts")?.importance != NotificationManager.IMPORTANCE_NONE
    }
    var notificationGranted by remember { mutableStateOf(notificationsEnabled()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationGranted = notificationsEnabled()
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) notificationGranted = notificationsEnabled()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }

    val isDark = when (p.theme) {
        "Dark" -> true
        "Light" -> false
        else -> isSystemInDarkTheme()
    }
    val activity = LocalActivity.current
    SideEffect {
        activity?.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    BackHandler(!showSettings && !inPip && (page != Page.LIVE || selectedSession != null)) {
        when {
            selectedSession != null -> selectedSession = null
            else -> page = Page.LIVE
        }
    }

    MaterialTheme(
        colorScheme = pulseColorScheme(isDark, p.dynamicColor, p.amoledDark),
        shapes = PulseShapes,
        typography = PulseTypography
    ) {
        if (inPip) {
            MiniPipHud(reading, p)
            return@MaterialTheme
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            PulseGlyph("bolt", Modifier.size(20.dp), MaterialTheme.colorScheme.onPrimary)
                        }
                        Text("DevicePulse", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        PulseStatus(if (active) "Recording" else "Offline", active)
                        IconButton(onClick = { showSettings = !showSettings }) {
                            PulseGlyph(
                                "settings",
                                Modifier.size(22.dp).semantics { contentDescription = "Settings" },
                                if (showSettings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            bottomBar = {
                if (!showSettings) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                        Page.entries.forEach { item ->
                            NavigationBarItem(
                                selected = item == page,
                                onClick = {
                                    page = item
                                    selectedSession = null
                                },
                                icon = {
                                    PulseGlyph(
                                        item.symbol,
                                        Modifier.size(22.dp).clearAndSetSemantics {},
                                        if (item == page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                label = { Text(item.title, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
                    if (showSettings) {
                        SettingsScreen(
                            vm = vm,
                            p = p,
                            active = active,
                            notificationGranted = notificationGranted,
                            onClose = { showSettings = false },
                            requestNotifications = requestNotifications
                        )
                    } else {
                        when (page) {
                            Page.LIVE -> LiveScreen(
                                reading = reading,
                                samples = samples,
                                sessions = sessions,
                                days = days,
                                preferences = p,
                                dischargeCycle = dischargeCycle,
                                liveMeter = liveMeter,
                                active = active,
                                notificationGranted = notificationGranted,
                                error = error,
                                toggleRecording = vm::toggle,
                                requestNotifications = requestNotifications,
                                resetDischargeCycle = vm::resetDischargeCycle,
                                resetMeter = vm::resetMeter,
                                onEnablePartialHealth = { vm.save(p.copy(partialCapacityMode = true)) },
                                enterPip = enterPip
                            )
                            Page.HISTORY -> HistoryScreen(
                                vm = vm,
                                samples = samples,
                                sessions = sessions,
                                days = days,
                                profiles = profiles,
                                detail = detail,
                                active = active,
                                dualCell = p.dualCellBattery,
                                partialCapacity = p.partialCapacityMode,
                                tempUnit = p.tempUnit,
                                selectedSessionId = selectedSession,
                                onSelectSession = { selectedSession = it },
                                deleteSession = vm::deleteSession,
                                openSettings = { showSettings = true }
                            )
                            Page.CHARGERS -> ChargersScreen(
                                profiles = profiles,
                                sessions = sessions,
                                attributed = attributed,
                                dualCell = p.dualCellBattery,
                                tempUnit = p.tempUnit,
                                addProfile = vm::addProfile,
                                deleteProfile = vm::deleteProfile,
                                attribute = vm::attribute
                            )
                            Page.DEVICE -> DeviceScreen(
                                vm = vm,
                                reading = reading,
                                sessions = sessions,
                                preferences = p
                            )
                        }
                    }
                }
            }
        }
    }
}
