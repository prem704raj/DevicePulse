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
import androidx.annotation.StringRes
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
                    if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
                        runCatching {
                            val builder = PictureInPictureParams.Builder()
                                .setAspectRatio(Rational(16, 10))
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                builder
                                    .setAutoEnterEnabled(false)
                                    .setSeamlessResizeEnabled(false)
                            }
                            enterPictureInPictureMode(builder.build())
                        }
                    }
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

private enum class Page(@param:StringRes val labelRes: Int, val symbol: String) {
    LIVE(R.string.tab_live, "home"),
    HISTORY(R.string.tab_history, "history"),
    CHARGERS(R.string.tab_chargers, "chargers"),
    TOOLS(R.string.tab_tools, "tools")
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
                "${r?.level?.let { "$it%" } ?: "—"} · ${r?.let(::statusName) ?: "Charge Monitor"}",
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
    val sparklineWatts by vm.sparklineWatts.collectAsStateWithLifecycle()
    val reviewTrigger by vm.reviewTrigger.collectAsStateWithLifecycle()
    val testOutcomes by vm.testOutcomes.collectAsStateWithLifecycle()
    val onboardingCompleted by vm.onboardingCompleted.collectAsStateWithLifecycle()
    val detail by vm.detailSamples.collectAsStateWithLifecycle()
    val active by vm.monitoring.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val activeAlarm by vm.activeAlarm.collectAsStateWithLifecycle()
    val rangeReport by vm.rangeReport.collectAsStateWithLifecycle()
    val cableTest by vm.cableTest.collectAsStateWithLifecycle()

    val pageState = rememberSaveableStateHolder()
    var page by rememberSaveable { mutableStateOf(Page.LIVE) }
    var diagnoseMode by rememberSaveable { mutableStateOf("Phone Health") }
    var selectedSession by rememberSaveable { mutableStateOf<Long?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showPermissionSetup by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.refreshHardware() }
    LaunchedEffect(selectedSession) { vm.choose(selectedSession) }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    fun notificationsEnabled(): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return runCatching {
            (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
                manager.areNotificationsEnabled() &&
                manager.getNotificationChannel("alerts")?.importance != NotificationManager.IMPORTANCE_NONE
        }.getOrDefault(false)
    }
    var notificationGranted by remember { mutableStateOf(notificationsEnabled()) }
    var unrestrictedBattery by remember { mutableStateOf(DeviceInspector.isBatteryUnrestricted(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !vm.monitoring.value) vm.stopActiveAlarm()
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationGranted = notificationsEnabled()
                unrestrictedBattery = DeviceInspector.isBatteryUnrestricted(context)
                vm.refreshUsageAccess()
                vm.refreshHardware()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val requestNotifications: () -> Unit = { showPermissionSetup = true }

    val isDark = when (p.theme) {
        "Dark" -> true
        "Light" -> false
        else -> isSystemInDarkTheme()
    }
    val activity = LocalActivity.current
    LaunchedEffect(reviewTrigger) {
        if (reviewTrigger > 0L) {
            activity?.let { InAppReviewHelper.maybeRequestReview(it) }
        }
    }
    SideEffect {
        activity?.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).apply {
                isAppearanceLightStatusBars = !isDark
                isAppearanceLightNavigationBars = !isDark
            }
        }
    }

    BackHandler(!showSettings && !inPip && (page != Page.LIVE)) {
        if (page == Page.HISTORY && selectedSession != null) {
            selectedSession = null
        } else {
            page = Page.LIVE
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
                if (page == Page.LIVE && !showSettings) {
                    val topBrush = Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            MaterialTheme.colorScheme.background
                        )
                    )
                    Box(Modifier.fillMaxWidth().background(topBrush)) {
                        Row(
                            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DevicePulseAppLogo()
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (active) stringResource(R.string.status_recording) else stringResource(R.string.status_offline),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val settingsDesc = stringResource(R.string.btn_settings)
                            FilledTonalIconButton(
                                onClick = { showSettings = !showSettings },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = if (showSettings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = if (showSettings) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            ) {
                                PulseGlyph(
                                    "settings",
                                    Modifier.size(22.dp).semantics { contentDescription = settingsDesc },
                                    if (showSettings) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                    Page.entries.forEach { item ->
                        val selected = !showSettings && item == page
                        val tabAccent = iconAccentColor(item.symbol)
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                showSettings = false
                                page = item
                            },
                            icon = {
                                PulseGlyph(
                                    item.symbol,
                                    Modifier.size(23.dp).clearAndSetSemantics {},
                                    if (selected) tabAccent else tabAccent.copy(alpha = 0.68f)
                                )
                            },
                            label = {
                                Text(
                                    stringResource(item.labelRes),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = tabAccent.copy(alpha = 0.18f),
                                selectedTextColor = tabAccent,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        ) { pad ->
            val bgBrush = Brush.verticalGradient(
                colors = listOf(
                    MaterialTheme.colorScheme.background,
                    MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f),
                    MaterialTheme.colorScheme.background
                )
            )
            Box(
                Modifier.fillMaxSize().background(bgBrush).padding(pad).consumeWindowInsets(pad),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.widthIn(max = 900.dp).fillMaxSize()) {
                    if (showSettings) {
                        SettingsScreen(
                            vm = vm,
                            p = p,
                            reading = reading,
                            active = active,
                            notificationGranted = notificationGranted,
                            unrestrictedBattery = unrestrictedBattery,
                            onClose = { showSettings = false },
                            requestNotifications = requestNotifications
                        )
                    } else {
                        pageState.SaveableStateProvider(page.name) {
                        when (page) {
                            Page.LIVE -> LiveScreen(
                                reading = reading,
                                samples = samples,
                                sessions = sessions,
                                days = days,
                                preferences = p,
                                dischargeCycle = dischargeCycle,
                                liveMeter = liveMeter,
                                sparklineWatts = sparklineWatts,
                                activeAlarm = activeAlarm,
                                cableTest = cableTest,
                                active = active,
                                notificationGranted = notificationGranted,
                                unrestrictedBattery = unrestrictedBattery,
                                error = error,
                                toggleRecording = vm::toggle,
                                requestNotifications = requestNotifications,
                                onStopAlarm = vm::stopActiveAlarm,
                                onStartCableTest = vm::startCableTest,
                                onCancelCableTest = vm::cancelCableTest,
                                onSaveCableProfile = vm::saveTestedProfile,
                                onApplyCalibration = vm::applyCurrentCalibration,
                                onOpenTools = {
                                    diagnoseMode = "Phone Health"
                                    page = Page.TOOLS
                                },
                                onOpenChargers = { page = Page.CHARGERS },
                                onOpenSettings = { showSettings = true },
                                onOpenCharge = { id -> selectedSession = id; page = Page.HISTORY },
                                savePreferences = vm::save,
                                resetDischargeCycle = vm::resetDischargeCycle,
                                resetMeter = vm::resetMeter,
                                onEnablePartialHealth = { vm.save(p.copy(partialCapacityMode = true)) },
                                enterPip = enterPip
                            )
                            Page.HISTORY -> HistoryScreen(
                                vm = vm, samples = samples, sessions = sessions, days = days,
                                profiles = profiles, detail = detail, active = active,
                                dualCell = p.dualCellBattery, partialCapacity = p.partialCapacityMode,
                                tempUnit = p.tempUnit, selectedSessionId = selectedSession,
                                onSelectSession = { selectedSession = it }, deleteSession = vm::deleteSession,
                                openSettings = { showSettings = true }
                            )
                            Page.CHARGERS -> ChargersScreen(
                                vm = vm,
                                samples = samples,
                                days = days,
                                detail = detail,
                                profiles = profiles,
                                sessions = sessions,
                                attributed = attributed,
                                rangeReport = rangeReport,
                                cableTest = cableTest,
                                plugged = reading?.plugged == true,
                                monitoringActive = active,
                                dualCell = p.dualCellBattery,
                                partialCapacity = p.partialCapacityMode,
                                tempUnit = p.tempUnit,
                                selectedSessionId = selectedSession,
                                onSelectSession = { selectedSession = it },
                                deleteSession = vm::deleteSession,
                                openSettings = { showSettings = true },
                                onStartCableTest = vm::startCableTest,
                                onCancelCableTest = vm::cancelCableTest,
                                onSelectRange = vm::updateRangeSelection,
                                onSwapRange = vm::swapRangeSelection,
                                onStartMonitoring = vm::toggle,
                                onRefreshUsageAccess = vm::refreshUsageAccess,
                                addProfile = vm::addProfile,
                                deleteProfile = vm::deleteProfile,
                                attribute = vm::attribute
                            )
                            Page.TOOLS -> DiagnoseScreen(
                                vm = vm,
                                reading = reading,
                                days = days,
                                sessions = sessions,
                                profiles = profiles,
                                attributed = attributed,
                                dischargeCycle = dischargeCycle,
                                liveMeter = liveMeter,
                                preferences = p,
                                outcomes = testOutcomes,
                                initialMode = diagnoseMode,
                                onOpenLive = { page = Page.LIVE },
                                onOpenChargers = { page = Page.CHARGERS }
                            )
                        }
                        }
                    }
                }
            }
        }

        if (onboardingCompleted == false || showPermissionSetup) {
            PermissionSetupDialog(onDone = {
                showPermissionSetup = false
                vm.completeOnboarding()
                notificationGranted = notificationsEnabled()
                unrestrictedBattery = DeviceInspector.isBatteryUnrestricted(context)
                vm.refreshUsageAccess()
            })
        }
    }
}
