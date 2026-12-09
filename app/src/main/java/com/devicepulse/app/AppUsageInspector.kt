package com.devicepulse.app

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Locale

/**
 * Play-safe per-app foreground time inspector scoped strictly to a recorded battery percentage window.
 * Uses optional Android Usage Access (PACKAGE_USAGE_STATS) without requiring QUERY_ALL_PACKAGES.
 */
object AppUsageInspector {
    private val ignoredPackages = setOf(
        "com.android.systemui",
        "android"
    )

    fun hasUsageAccess(context: Context): Boolean = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    /**
     * Queries foreground active durations (ms) per package inside [startWall, endWall].
     * Looks back up to 30 minutes before [startWall] to detect an app already open at window start.
     */
    fun foregroundDurationsMs(context: Context, startWall: Long, endWall: Long): Map<String, Long> {
        if (endWall <= startWall || !hasUsageAccess(context)) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return emptyMap()

        return runCatching {
            val lookbackStart = (startWall - 30L * 60_000L).coerceAtLeast(0L)
            val events = usm.queryEvents(lookbackStart, endWall) ?: return emptyMap()
            val event = UsageEvents.Event()

            var activePkg: String? = null
            var activeSince: Long = lookbackStart
            val totals = linkedMapOf<String, Long>()

            fun credit(pkg: String?, fromTs: Long, toTs: Long) {
                if (pkg == null || pkg in ignoredPackages) return
                val clampedStart = maxOf(fromTs, startWall)
                val clampedEnd = minOf(toTs, endWall)
                val delta = clampedEnd - clampedStart
                if (delta > 0L) {
                    totals[pkg] = (totals[pkg] ?: 0L) + delta
                }
            }

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val ts = event.timeStamp
                val pkg = event.packageName
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        if (activePkg != null && activePkg != pkg) {
                            credit(activePkg, activeSince, ts)
                        }
                        if (activePkg != pkg) {
                            activePkg = pkg
                            activeSince = ts
                        }
                    }
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED -> {
                        if (activePkg == pkg) {
                            credit(activePkg, activeSince, ts)
                            activePkg = null
                        }
                    }
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                        if (activePkg != null) {
                            credit(activePkg, activeSince, ts)
                            activePkg = null
                        }
                    }
                }
            }
            if (activePkg != null) {
                credit(activePkg, activeSince, endWall)
            }
            totals
        }.getOrDefault(emptyMap())
    }

    fun resolveAppLabel(context: Context, packageName: String): String {
        val pm = context.packageManager
        val fromPm = runCatching {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
        }.getOrNull()
        if (fromPm != null) return fromPm
        return formatFallbackPackageName(packageName)
    }

    internal fun formatFallbackPackageName(packageName: String): String {
        val tail = packageName.substringAfterLast('.').ifBlank { packageName }
        return tail.replace('_', ' ')
            .replace('-', ' ')
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.replaceFirstChar { ch ->
                    if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
                }
            }
            .ifBlank { packageName }
    }

    fun openUsageAccessSettings(context: Context): Boolean {
        val direct = runCatching {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            true
        }.getOrDefault(false)
        if (direct) return true

        val general = runCatching {
            context.startActivity(
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
        if (general) return true

        return runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    fun openSystemBatteryUsage(context: Context): Boolean {
        val direct = runCatching {
            context.startActivity(
                Intent(Intent.ACTION_POWER_USAGE_SUMMARY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
        if (direct) return true
        return runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }
}
