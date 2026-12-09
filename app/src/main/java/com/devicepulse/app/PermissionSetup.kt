package com.devicepulse.app

import android.Manifest
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Setup progress is separate from permission state: denial must never cause a request loop. */
internal object PermissionSetupPlan {
    const val DONE = 5
    fun next(after: Int, notifications: Boolean, battery: Boolean, usage: Boolean, pip: Boolean): Int =
        ((after + 1)..4).firstOrNull { step ->
            when (step) { 1 -> !notifications; 2 -> !battery; 3 -> !usage; 4 -> !pip; else -> false }
        } ?: DONE
}

private fun notificationsAllowed(context: Context): Boolean = runCatching {
    val manager = context.getSystemService(NotificationManager::class.java)
    (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        manager.areNotificationsEnabled() && manager.getNotificationChannel("alerts")?.importance != NotificationManager.IMPORTANCE_NONE
}.getOrDefault(false)

private fun pipAllowed(context: Context): Boolean {
    if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return true
    return runCatching {
        @Suppress("DEPRECATION")
        val mode = context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, Process.myUid(), context.packageName)
        mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    }.getOrDefault(false)
}

@Composable
internal fun PermissionSetupDialog(onDone: () -> Unit) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var waiting by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var note by rememberSaveable { mutableStateOf("") }
    val setupPrefs = remember { context.getSharedPreferences("permission_setup", Context.MODE_PRIVATE) }
    // Read system state again on every result/resume; completion does not stand in for consent.
    val notification = remember(refresh) { notificationsAllowed(context) }
    val battery = remember(refresh) { DeviceInspector.isBatteryUnrestricted(context) }
    val usage = remember(refresh) { AppUsageInspector.hasUsageAccess(context) }
    val pip = remember(refresh) { pipAllowed(context) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    fun advance() { waiting = false; refresh++; step = PermissionSetupPlan.next(step, notificationsAllowed(context), DeviceInspector.isBatteryUnrestricted(context), AppUsageInspector.hasUsageAccess(context), pipAllowed(context)) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { advance() }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { advance() }
    LaunchedEffect(step, waiting) {
        if (step in 1..4 && !waiting) {
            waiting = true
            try {
                when (step) {
                    1 -> {
                        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED && !setupPrefs.getBoolean("notificationAsked", false)) {
                            setupPrefs.edit().putBoolean("notificationAsked", true).apply()
                            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else settings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }
                    2 -> settings.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    3 -> settings.launch(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    4 -> settings.launch(Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", Uri.parse("package:${context.packageName}")))
                }
            } catch (_: Exception) { note = "An Android settings page was unavailable. You can review access later in Settings."; advance() }
        }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(if (step == PermissionSetupPlan.DONE) "Setup finished" else "Set up Charge Monitor") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("permission_setup_content"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Set up all battery features together. Android asks for each approval separately. You can decline any request and continue; we won't keep prompting on feature screens.")
                Text("Notifications: ${if (notification) "Allowed" else "Not enabled"}")
                Text("Background battery setting: ${if (battery) "Unrestricted" else "Optimized"}")
                Text("App activity summaries: ${if (usage) "Allowed" else "Not enabled"}")
                Text("Mini window: ${if (pip) "Available" else "Not enabled"}")
                when (step) {
                    0 -> {
                        PulseNote("Notifications show recording status and charge/heat alerts. The battery setting may improve screen-off reliability. Usage Access adds foreground app time to battery ranges; it does not measure each app's battery use. Mini window uses picture-in-picture access where supported.")
                        PulseNote("In the battery settings list, find Charge Monitor and choose Don't optimize if desired. Use Android Back to return after each settings page. Already-enabled access is skipped.")
                    }
                    1 -> Text("1/4 · Notifications for monitoring status and alerts")
                    2 -> Text("2/4 · Background recording: find Charge Monitor in the battery optimization list. This does not guarantee uninterrupted recording.")
                    3 -> Text("3/4 · Allow Charge Monitor Usage Access for foreground app-time summaries.")
                    4 -> Text("4/4 · Allow picture-in-picture for the mini window.")
                    else -> Text("Your actual access is shown above. Declined or unavailable access stays off. No recording or alarms have been started by setup. Review this checklist anytime in Settings → Review feature permissions.")
                }
                if (note.isNotEmpty()) Text(note)
                Text("No storage, internet, camera, microphone or location permissions are requested. Widgets and the Quick Settings tile are added through Android when you choose to add them.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onClick = { if (step == 0) advance() else if (step == PermissionSetupPlan.DONE) onDone() else advance() }, modifier = Modifier.testTag("permission_setup_continue")) {
                Text(when (step) { 0 -> "Set up all features"; PermissionSetupPlan.DONE -> "Done"; else -> "Continue setup" })
            }
        },
        dismissButton = { if (step != PermissionSetupPlan.DONE) TextButton(onClick = onDone, modifier = Modifier.testTag("permission_setup_skip")) { Text("Skip setup") } }
    )
}
