package com.devicepulse.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

object WidgetData {
    fun freshness(sampleWall: Long?, now: Long): String = when {
        sampleWall == null -> "No reading"
        now < sampleWall || now - sampleWall > 120_000 -> "Last snapshot"
        else -> "Snapshot"
    }

    internal fun speedTierShort(r: Reading, p: Preferences): String = when (ChargingVerdictEngine.evaluate(r, p).tier) {
        ChargingVerdictTier.SUPER_FAST -> "Super Fast"
        ChargingVerdictTier.FAST -> "Fast"
        ChargingVerdictTier.NORMAL -> "Normal"
        ChargingVerdictTier.SLOW -> "Slow"
        ChargingVerdictTier.OVERHEAT -> "Hot"
        ChargingVerdictTier.HOLD -> "Paused"
        ChargingVerdictTier.FULL -> "Full"
        ChargingVerdictTier.UNPLUGGED -> "Discharging"
    }

    internal fun formatEtaText(r: Reading?, p: Preferences): String? {
        if (r == null || r.plugged != true) return null
        if (r.level == 100 || r.status == 5) return "Complete (${r.level ?: 100}%)"
        val eta = HybridEtaEstimator.estimate(r, p, activeSession = null)
        return eta.fullEtaMs?.let { "${HybridEtaEstimator.formatShort(it)} to 100%" }
    }

    internal fun formatSummary(r: Reading?, p: Preferences): Pair<String, String> {
        val suffix = Measurements.tempSuffix(p.tempUnit)
        val powerCompact = r?.displayPowerW(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.1fW", it) }
        val power = powerCompact ?: "Power —"
        val current = r?.displayCurrentMa(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.0f mA", it) }
        val temp = r?.displayTemp(p.tempUnit)?.let { String.format(Locale.getDefault(), "%.1f%s", it, suffix) } ?: "Temp —"

        if (r != null && r.plugged == true) {
            val tier = speedTierShort(r, p)
            val etaText = formatEtaText(r, p)
            val metrics = listOfNotNull(
                tier,
                powerCompact,
                etaText ?: current,
                temp
            ).joinToString(" · ")
            val compact = listOfNotNull(tier, powerCompact ?: plugName(r.plug)).joinToString(" · ")
            return metrics to compact
        }

        val state = if (r?.plug == 0) "Discharging" else ""
        val metrics = listOfNotNull(state.takeIf { it.isNotEmpty() }, power, current, temp).joinToString(" · ")
        val compact = listOfNotNull(power, temp).joinToString(" · ")
        return metrics to compact
    }

    internal fun formatCompactSub(r: Reading?, p: Preferences): String = when {
        r == null || r.plug == null -> "Tap to inspect"
        r.plugged == true -> formatEtaText(r, p) ?: "Charging · ${plugName(r.plug)}"
        else -> {
            val suffix = Measurements.tempSuffix(p.tempUnit)
            val temp = r.displayTemp(p.tempUnit)?.let { String.format(Locale.getDefault(), "%.1f%s", it, suffix) }
            listOfNotNull("Discharging", temp).joinToString(" · ")
        }
    }

    internal fun applyTheme(
        views: RemoteViews,
        theme: String,
        rootId: Int,
        primaryIds: IntArray,
        secondaryIds: IntArray,
        accentIds: IntArray = intArrayOf()
    ) {
        val bg = when (theme) {
            "Light" -> R.drawable.widget_bg_light
            "Transparent" -> R.drawable.widget_bg_transparent
            else -> R.drawable.widget_bg_dark
        }
        views.setInt(rootId, "setBackgroundResource", bg)
        val primaryColor = if (theme == "Light") Color.parseColor("#151E18") else Color.WHITE
        val secondaryColor = if (theme == "Light") Color.parseColor("#4D5C53") else Color.parseColor("#B9C5BC")
        val accentColor = if (theme == "Light") Color.parseColor("#1E6E3B") else Color.parseColor("#9BD4A6")
        primaryIds.forEach { views.setTextColor(it, primaryColor) }
        secondaryIds.forEach { views.setTextColor(it, secondaryColor) }
        accentIds.forEach { views.setTextColor(it, accentColor) }
    }

    internal fun publishAll(
        context: Context,
        r: Reading?,
        p: Preferences = Preferences(),
        active: Boolean = false
    ) {
        BatteryWidget.publish(context, r, null, p, active)
        CompactBatteryWidget.publish(context, r, null, p)
        TinyBatteryWidget.publish(context, r, null, p)
    }

    internal fun openMainPendingIntent(context: Context, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    internal fun asyncRefreshAll(provider: AppWidgetProvider, context: Context) {
        val pending = provider.goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching {
                    val app = context.applicationContext as? PulseApp
                    val prefs = runCatching { app?.settings?.flow?.first() }.getOrNull() ?: Preferences()
                    val active = app?.monitoring?.value == true
                    val reading = runCatching { (app?.source ?: BatterySource(context)).read(prefs) }.getOrNull()
                    publishAll(context, reading, prefs, active)
                }
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}

class BatteryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetData.asyncRefreshAll(this, context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == REFRESH) {
            WidgetData.asyncRefreshAll(this, context)
        } else {
            super.onReceive(context, intent)
        }
    }

    companion object {
        private val REFRESH = "${BuildConfig.APPLICATION_ID}.WIDGET_REFRESH"

        fun publish(
            context: Context,
            r: Reading?,
            ids: IntArray? = null,
            p: Preferences = Preferences(),
            active: Boolean = false
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val targets = ids ?: manager.getAppWidgetIds(ComponentName(context, BatteryWidget::class.java))
            if (targets.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.battery_widget)
            views.setTextViewText(R.id.widget_level, r?.level?.let { "$it%" } ?: "—")
            val (metrics, _) = WidgetData.formatSummary(r, p)
            views.setTextViewText(R.id.widget_metrics, metrics)
            val label = WidgetData.freshness(r?.wall, System.currentTimeMillis())
            views.setTextViewText(
                R.id.widget_time,
                r?.let { "$label: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.wall)) } ?: label
            )
            views.setTextViewText(R.id.widget_toggle, if (active) "Stop live" else "Start live")
            val toggleIntent = if (active) {
                PendingIntent.getService(
                    context,
                    33,
                    Intent(context, MonitorService::class.java).setAction("STOP"),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            } else {
                PendingIntent.getForegroundService(
                    context,
                    33,
                    Intent(context, MonitorService::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            }
            views.setOnClickPendingIntent(R.id.widget_toggle, toggleIntent)
            views.setOnClickPendingIntent(R.id.widget_root, WidgetData.openMainPendingIntent(context, 30))
            views.setOnClickPendingIntent(
                R.id.widget_refresh,
                PendingIntent.getBroadcast(
                    context,
                    31,
                    Intent(context, BatteryWidget::class.java).setAction(REFRESH),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
            WidgetData.applyTheme(
                views,
                p.widgetTheme,
                R.id.widget_root,
                intArrayOf(R.id.widget_level, R.id.widget_metrics),
                intArrayOf(R.id.widget_time),
                intArrayOf(R.id.widget_title_label, R.id.widget_toggle, R.id.widget_refresh)
            )
            runCatching { manager.updateAppWidget(targets, views) }
        }
    }
}

class CompactBatteryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetData.asyncRefreshAll(this, context)
    }

    companion object {
        fun publish(context: Context, r: Reading?, ids: IntArray? = null, p: Preferences = Preferences()) {
            val manager = AppWidgetManager.getInstance(context)
            val targets = ids ?: manager.getAppWidgetIds(ComponentName(context, CompactBatteryWidget::class.java))
            if (targets.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.compact_battery_widget)
            views.setTextViewText(R.id.compact_widget_level, r?.level?.let { "$it%" } ?: "—")
            val (_, compact) = WidgetData.formatSummary(r, p)
            views.setTextViewText(R.id.compact_widget_metrics, compact)
            views.setTextViewText(R.id.compact_widget_sub, WidgetData.formatCompactSub(r, p) + " · Snapshot")
            views.setOnClickPendingIntent(R.id.compact_widget_root, WidgetData.openMainPendingIntent(context, 32))
            WidgetData.applyTheme(
                views,
                p.widgetTheme,
                R.id.compact_widget_root,
                intArrayOf(R.id.compact_widget_level),
                intArrayOf(R.id.compact_widget_sub),
                intArrayOf(R.id.compact_widget_metrics)
            )
            runCatching { manager.updateAppWidget(targets, views) }
        }
    }
}

class TinyBatteryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetData.asyncRefreshAll(this, context)
    }

    companion object {
        fun publish(context: Context, r: Reading?, ids: IntArray? = null, p: Preferences = Preferences()) {
            val manager = AppWidgetManager.getInstance(context)
            val targets = ids ?: manager.getAppWidgetIds(ComponentName(context, TinyBatteryWidget::class.java))
            if (targets.isEmpty()) return
            val views = RemoteViews(context.packageName, R.layout.tiny_battery_widget)
            views.setTextViewText(R.id.tiny_widget_level, r?.level?.let { "$it%" } ?: "—")
            val sub = r?.displayPowerW(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.1fW", it) }
                ?: r?.displayTemp(p.tempUnit)?.let { String.format(Locale.getDefault(), "%.0f%s", it, Measurements.tempSuffix(p.tempUnit)) }
                ?: "Ready"
            views.setTextViewText(R.id.tiny_widget_sub, "$sub · Snapshot")
            views.setOnClickPendingIntent(R.id.tiny_widget_root, WidgetData.openMainPendingIntent(context, 34))
            WidgetData.applyTheme(
                views,
                p.widgetTheme,
                R.id.tiny_widget_root,
                intArrayOf(R.id.tiny_widget_level),
                intArrayOf(),
                intArrayOf(R.id.tiny_widget_sub)
            )
            runCatching { manager.updateAppWidget(targets, views) }
        }
    }
}
