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

    internal fun formatSummary(r: Reading?, p: Preferences): Pair<String, String> {
        val state = when (r?.plug) {
            0 -> "Discharging"
            null -> ""
            else -> "Charging (${plugName(r.plug)})"
        }
        val suffix = Measurements.tempSuffix(p.tempUnit)
        val power = r?.displayPowerW(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.1f W", it) } ?: "Power —"
        val current = r?.displayCurrentMa(p.dualCellBattery)?.let { String.format(Locale.getDefault(), "%.0f mA", it) }
        val temp = r?.displayTemp(p.tempUnit)?.let { String.format(Locale.getDefault(), "%.1f%s", it, suffix) } ?: "Temp —"
        val metrics = listOfNotNull(state.takeIf { it.isNotEmpty() }, power, current, temp).joinToString(" · ")
        val compact = listOfNotNull(power, temp).joinToString(" · ")
        return metrics to compact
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
                val app = context.applicationContext as? PulseApp
                val prefs = runCatching { app?.settings?.flow?.first() }.getOrNull() ?: Preferences()
                val active = app?.monitoring?.value == true
                val reading = runCatching { BatterySource(context).read() }.getOrNull()
                publishAll(context, reading, prefs, active)
            } finally {
                pending.finish()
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
        private const val REFRESH = "com.devicepulse.app.WIDGET_REFRESH"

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
            manager.updateAppWidget(targets, views)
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
            val state = when (r?.plug) {
                0 -> "Discharging"
                null -> "Tap to inspect"
                else -> "Charging · ${plugName(r.plug)}"
            }
            views.setTextViewText(R.id.compact_widget_sub, state)
            views.setOnClickPendingIntent(R.id.compact_widget_root, WidgetData.openMainPendingIntent(context, 32))
            WidgetData.applyTheme(
                views,
                p.widgetTheme,
                R.id.compact_widget_root,
                intArrayOf(R.id.compact_widget_level),
                intArrayOf(R.id.compact_widget_sub),
                intArrayOf(R.id.compact_widget_metrics)
            )
            manager.updateAppWidget(targets, views)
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
                ?: "Pulse"
            views.setTextViewText(R.id.tiny_widget_sub, sub)
            views.setOnClickPendingIntent(R.id.tiny_widget_root, WidgetData.openMainPendingIntent(context, 34))
            WidgetData.applyTheme(
                views,
                p.widgetTheme,
                R.id.tiny_widget_root,
                intArrayOf(R.id.tiny_widget_level),
                intArrayOf(),
                intArrayOf(R.id.tiny_widget_sub)
            )
            manager.updateAppWidget(targets, views)
        }
    }
}
