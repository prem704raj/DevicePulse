package com.devicepulse.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

class MonitorService : Service() {
    private val app get() = application as PulseApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var stopping = false
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var screenTransition = false
    private var powerTransition = false
    @Volatile private var lastReading: Reading? = null
    @Volatile private var lastPrefs: Preferences = Preferences()

    private val powerEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF -> screenTransition = true
                Intent.ACTION_POWER_CONNECTED -> powerTransition = true
                Intent.ACTION_POWER_DISCONNECTED -> {
                    powerTransition = true
                    stopAlarmNow()
                }
            }
            wake.trySend(Unit)
        }
    }

    private fun stopAlarmNow() {
        AlertNotifier.stopAlarm(app)
    }

    private var receiverRegistered = false

    private val idleDrainWatch = IdleDrainWatch()
    private val manager get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AlertNotifier.ensureChannels(this)
        receiverRegistered = runCatching {
            ContextCompat.registerReceiver(
                this,
                powerEvents,
                IntentFilter().apply {
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                    addAction(Intent.ACTION_BATTERY_CHANGED)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            true
        }.getOrDefault(false)
        scope.launch {
            app.settings.flow.collect { prefs ->
                if (!prefs.unusualDrainAlert) { idleDrainWatch.reset(); DrainNotifications.cancel(this@MonitorService) }
                lastPrefs = prefs
                AlertNotifier.reconcile(app, prefs, lastReading)
                wake.trySend(Unit)
            }
        }
    }

    private fun dynamicSmallIcon(r: Reading?, p: Preferences): IconCompat? = runCatching {
        val text = StatusBarIconText.label(r, p.statusIconMode, p.tempUnit) ?: return null
        val size = 64
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = when {
                text.length >= 4 -> 28f
                text.length == 3 -> 38f
                else -> 48f
            }
            textScaleX = if (text.length >= 3) 0.85f else 1f
        }
        val metrics = paint.fontMetrics
        val baseline = size / 2f - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(text, size / 2f, baseline, paint)
        IconCompat.createWithBitmap(bitmap)
    }.getOrNull()

    private fun notification(r: Reading? = null, p: Preferences = Preferences()): Notification {
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, MonitorService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = r?.let {
            val pct = it.level?.let { n -> "$n%" } ?: "Battery"
            val state = when (it.plug) {
                0 -> "Discharging"
                null -> "Monitoring"
                else -> "${statusName(it)} (${plugName(it.plug)})"
            }
            "$pct · $state"
        } ?: "Charge Monitor recording"
        val body = if (r == null) {
            "Starting live battery monitoring"
        } else {
            val suffix = Measurements.tempSuffix(p.tempUnit)
            val w = r.displayPowerW(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.1f W", it) }
            val ma = r.displayCurrentMa(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.0f mA", it) }
            val temp = r.displayTemp(p.tempUnit)?.let { String.format(Locale.getDefault(), "%.1f%s", it, suffix) }
            val eta = r.etaMs?.takeIf { r.plugged == true }?.let { "ETA ${duration(it)}" }
            listOfNotNull(w, ma, temp, eta).ifEmpty { listOf("Telemetry unavailable") }.joinToString(" · ")
        }
        val builder = NotificationCompat.Builder(this, "monitor")
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Stop", stop)
        if (r?.plugged == true && r.level != null) {
            builder.setProgress(100, r.level, false)
        }
        val icon = dynamicSmallIcon(r, p)
        if (icon != null) builder.setSmallIcon(icon) else builder.setSmallIcon(R.drawable.ic_pulse)
        return builder.build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP_ALARM") {
            stopAlarmNow()
            if (job == null) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == "STOP") {
            stopAlarmNow()
            stopRecording()
            return START_NOT_STICKY
        }
        if (job != null || stopping) return START_NOT_STICKY
        try {
            ServiceCompat.startForeground(
                this,
                10,
                notification(),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            )
        } catch (e: Exception) {
            app.serviceError.value = "Unable to start foreground monitoring: ${e.javaClass.simpleName}"
            stopSelf()
            return START_NOT_STICKY
        }
        app.monitoring.value = true
        app.serviceError.value = null
        PulseTileService.requestRefresh(this)
        var run = app.recorder.newRun()
        var calibration: Triple<String, Boolean, Boolean>? = null
        job = scope.launch {
            try {
                var nextPrune = 0L
                var nextWidget = 0L
                var nextBaseline = 0L
                var baselineDays = emptyList<Daily>()
                while (isActive) {
                    val p = app.settings.flow.first()
                    lastPrefs = p
                    val signature = Triple(p.currentUnitMode, p.invertCurrentSign, p.dualCellBattery)
                    if (calibration != null && calibration != signature) { run = app.recorder.newRun(); idleDrainWatch.reset() }
                    calibration = signature
                    val r = withContext(Dispatchers.IO) { app.source.read(p) }
                    lastReading = r
                    val screen = screenTransition
                    val power = powerTransition
                    screenTransition = false
                    powerTransition = false
                    app.recorder.record(r, run, p.intervalSec, screen, power)
                    if (p.unusualDrainAlert && r.elapsed >= nextBaseline) {
                        baselineDays = app.db.dao().days().first()
                        nextBaseline = r.elapsed + 3_600_000
                    }
                    idleDrainWatch.evaluate(r, baselineDays, p.unusualDrainAlert, screen || power)?.let { DrainNotifications.show(this@MonitorService, it, r, p) }

                    if (r.elapsed >= nextWidget) {
                        runCatching { WidgetData.publishAll(this@MonitorService, r, p, active = true) }
                        PulseTileService.requestRefresh(this@MonitorService)
                        nextWidget = r.elapsed + 60_000
                    }
                    if (r.elapsed >= nextPrune) {
                        app.recorder.prune(30)
                        nextPrune = r.elapsed + 3_600_000
                    }
                    if (r.plugged == false) {
                        stopAlarmNow()
                    }
                    val triggeredAlerts = app.alertGate.evaluate(r, p)
                    AlertNotifier.dispatch(app, r, p, triggeredAlerts)
                    if (AlertNotifier.notificationsAllowed(this@MonitorService)) {
                        runCatching { manager?.notify(10, notification(r, p)) }
                    }
                    withTimeoutOrNull(
                        if (r.plugged == true && r.screenOn) p.intervalSec * 1000L else maxOf(30, p.intervalSec) * 1000L
                    ) { wake.receive() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.serviceError.value = "Recording stopped: ${e.javaClass.simpleName}"
                stopRecording()
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopAlarmNow()
        stopRecording()
    }

    private fun stopRecording() {
        idleDrainWatch.reset()
        if (stopping) return
        stopping = true
        val running = job
        scope.launch {
            running?.cancelAndJoin()
            runCatching { app.recorder.stop() }
            app.monitoring.value = false
            PulseTileService.requestRefresh(this@MonitorService)
            runCatching {
                val p = app.settings.flow.first()
                lastPrefs = p
                val r = withContext(Dispatchers.IO) { app.source.read(p) }
                lastReading = r
                WidgetData.publishAll(this@MonitorService, r, p, active = false)
            }
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    override fun onDestroy() {
        stopAlarmNow()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(powerEvents) }
            receiverRegistered = false
        }
        wake.close()
        scope.cancel()
        app.monitoring.value = false
        runCatching { WidgetData.publishAll(applicationContext, lastReading, lastPrefs, active = false) }
        PulseTileService.requestRefresh(this)
        super.onDestroy()
    }
}

internal object AlertNotifier {
    fun ensureChannels(context: Context) {
        runCatching {
            val mgr = context.getSystemService(NotificationManager::class.java) ?: return
            mgr.createNotificationChannel(
                NotificationChannel("monitor", "Active monitoring", NotificationManager.IMPORTANCE_LOW)
            )
            mgr.createNotificationChannel(
                NotificationChannel("alerts", "Battery alerts", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    fun notificationsAllowed(context: Context): Boolean = runCatching {
        val mgr = context.getSystemService(NotificationManager::class.java)
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            mgr?.areNotificationsEnabled() == true
    }.getOrDefault(false)

    fun stopAlarm(app: PulseApp) {
        app.alarmPlayer.stop()
        app.activeAlarm.value = null
        runCatching {
            val mgr = app.getSystemService(NotificationManager::class.java)
            mgr?.cancel(20 + Alert.CHARGE.ordinal)
            mgr?.cancel(20 + Alert.FULL.ordinal)
        }
    }

    fun reconcile(app: PulseApp, p: Preferences, reading: Reading?) {
        val minute = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        val alarm = app.activeAlarm.value ?: return
        if (!AlarmPlaybackPolicy.shouldContinue(alarm, p, reading?.plugged, minute)) stopAlarm(app)
    }

    fun dispatch(app: PulseApp, r: Reading, p: Preferences, triggeredAlerts: List<Alert>) {
        reconcile(app, p, r)
        ensureChannels(app)
        triggeredAlerts.forEach { alert ->
            val isChargeAlarm = alert == Alert.CHARGE || alert == Alert.FULL
            if (isChargeAlarm && p.audibleChargeAlarm && r.plugged == true) {
                val alarmTitle = if (alert == Alert.FULL) "Charging complete (${r.level ?: 100}%)" else "Charge Target Reached (${r.level ?: p.chargeLimit}%)"
                val alarmBody = if (alert == Alert.FULL) {
                    "Unplug your charger or tap Stop Alarm to silence."
                } else {
                    "Battery reached ${r.level ?: p.chargeLimit}% (target ${p.chargeLimit}%). Unplug or tap Stop Alarm."
                }
                app.activeAlarm.value = ActiveAlarm(alarmTitle, alarmBody, r.level, type = alert)
                app.alarmPlayer.start(
                    vibrate = p.chargeAlarmVibrate,
                    fadeIn = p.alarmFadeIn,
                    soundUri = p.alarmSoundUri
                )
            }
        }
        if (!notificationsAllowed(app)) return
        runCatching {
            val mgr = app.getSystemService(NotificationManager::class.java) ?: return
            if (r.plugged == false) {
                mgr.cancel(20 + Alert.CHARGE.ordinal)
                mgr.cancel(20 + Alert.FULL.ordinal)
            }
            if (r.plugged == true) {
                mgr.cancel(20 + Alert.LOW_BATTERY.ordinal)
            }
            if (triggeredAlerts.isEmpty()) return
            val suffix = Measurements.tempSuffix(p.tempUnit)
            val curTemp = r.displayTemp(p.tempUnit)?.let { String.format(Locale.getDefault(), "%.1f%s", it, suffix) }
            val heatThresh = Measurements.displayTemp(p.heatLimit.toDouble(), p.tempUnit)?.let { String.format(Locale.getDefault(), "%.0f%s", it, suffix) }
            val coldThresh = Measurements.displayTemp(p.coldLimit.toDouble(), p.tempUnit)?.let { String.format(Locale.getDefault(), "%.0f%s", it, suffix) }
            val stopAlarmIntent = PendingIntent.getService(
                app,
                31,
                Intent(app, MonitorService::class.java).setAction("STOP_ALARM"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val openAppIntent = PendingIntent.getActivity(
                app,
                32,
                Intent(app, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            triggeredAlerts.forEach { alert ->
                val (title, body) = when (alert) {
                    Alert.CHARGE -> "Charge limit reached" to "Battery reached ${r.level}% (limit ${p.chargeLimit}%)"
                    Alert.HEAT -> "Battery temperature alert" to "Battery temperature is ${curTemp ?: "high"} (limit $heatThresh)"
                    Alert.LOW_BATTERY -> "Low battery alert" to "Battery dropped to ${r.level}% (limit ${p.lowBatteryLimit}%)"
                    Alert.COLD -> "Cold battery alert" to "Battery temperature is ${curTemp ?: "cold"} (limit $coldThresh)"
                    Alert.FULL -> "Battery full" to "Charging complete (100%)"
                }
                val isAudibleCharge = (alert == Alert.CHARGE || alert == Alert.FULL) && p.audibleChargeAlarm
                val builder = NotificationCompat.Builder(app, "alerts")
                    .setSmallIcon(R.drawable.ic_pulse)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setContentIntent(openAppIntent)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(if (isAudibleCharge) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
                    .setAutoCancel(!isAudibleCharge)
                if (isAudibleCharge) {
                    builder
                        .setOngoing(true)
                        .addAction(0, "Stop Alarm", stopAlarmIntent)
                }
                mgr.notify(20 + alert.ordinal, builder.build())
            }
        }
    }
}

internal object StatusBarIconText {
    fun label(r: Reading?, mode: String, tempUnit: String = "C"): String? {
        if (r == null) return null
        return when (mode) {
            "Percent" -> r.level?.toString()
            "Temp" -> r.displayTemp(tempUnit)?.let { "${it.roundToInt()}°" }
            else -> null
        }
    }
}
