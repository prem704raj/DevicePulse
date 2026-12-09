package com.devicepulse.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

internal object DrainNotifications {
    private const val ID = 76
    fun cancel(context: Context) { context.getSystemService(NotificationManager::class.java)?.cancel(ID) }
    fun show(context: Context, warning: DrainWarning, r: Reading, p: Preferences) {
        val minute = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        if (!AlertNotifier.notificationsAllowed(context)) return
        val store = context.getSharedPreferences("drain_warning", Context.MODE_PRIVATE)
        if (!BatteryFeatureMath.drainAlertDue(r.wall, store.getLong("last", 0), p, minute)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel("battery_insights", "Battery insights", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val message = "About ${num(warning.rate, "%/h", 1)} with the screen off, above your recorded usual ${num(warning.usual, "%/h", 1)}. Check recent activity or signal in Android battery settings."
        runCatching {
            manager.notify(ID, NotificationCompat.Builder(context, "battery_insights").setSmallIcon(R.drawable.ic_pulse)
                .setContentTitle("Battery is draining faster than usual").setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message)).setContentIntent(open).setAutoCancel(true).build())
            store.edit().putLong("last", r.wall).apply()
        }
    }
}
