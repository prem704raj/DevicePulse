package com.devicepulse.app

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.view.Display
import java.util.Locale
import kotlin.math.roundToInt

internal data class HardwareSnapshot(
    val model: String,
    val manufacturer: String,
    val hardware: String,
    val androidRelease: String,
    val apiLevel: Int,
    val securityPatch: String,
    val soc: String,
    val cpuCores: Int,
    val ramAvailBytes: Long,
    val ramTotalBytes: Long,
    val storageAvailBytes: Long,
    val storageTotalBytes: Long,
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val refreshRateHz: Float,
    val supportedRefreshRatesHz: List<Int>,
    val hdrSupported: String?,
    val uptimeMs: Long,
    val deepSleepMs: Long
)

internal object DeviceInspector {
    fun inspect(context: Context): HardwareSnapshot {
        val mem = ActivityManager.MemoryInfo()
        runCatching { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mem) }
        val fs = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val dm = context.resources.displayMetrics
        val display = runCatching {
            context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        }.getOrNull()
        val refresh = runCatching { display?.refreshRate }.getOrNull() ?: 0f
        val supportedRates = runCatching {
            display?.supportedModes
                ?.map { it.refreshRate.roundToInt() }
                ?.distinct()
                ?.sorted()
                .orEmpty()
        }.getOrDefault(emptyList())
        @Suppress("DEPRECATION")
        val hdrTypes = runCatching {
            if (Build.VERSION.SDK_INT >= 34) {
                display?.mode?.supportedHdrTypes?.toList().orEmpty()
            } else {
                display?.hdrCapabilities?.supportedHdrTypes?.toList().orEmpty()
            }
        }.getOrDefault(emptyList())
        val hdrLabel = hdrTypes.mapNotNull(::hdrName).distinct().takeIf { it.isNotEmpty() }?.joinToString(", ")

        val elapsed = SystemClock.elapsedRealtime()
        val uptime = SystemClock.uptimeMillis()

        return HardwareSnapshot(
            model = Build.MODEL,
            manufacturer = Build.MANUFACTURER,
            hardware = Build.HARDWARE,
            androidRelease = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            soc = if (Build.VERSION.SDK_INT >= 31) {
                "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}".trim().ifEmpty { Build.HARDWARE }
            } else {
                Build.HARDWARE
            },
            cpuCores = Runtime.getRuntime().availableProcessors(),
            ramAvailBytes = mem.availMem,
            ramTotalBytes = mem.totalMem,
            storageAvailBytes = runCatching { fs?.availableBytes }.getOrNull() ?: 0L,
            storageTotalBytes = runCatching { fs?.totalBytes }.getOrNull() ?: 0L,
            widthPx = runCatching { display?.mode?.physicalWidth }.getOrNull() ?: dm.widthPixels,
            heightPx = runCatching { display?.mode?.physicalHeight }.getOrNull() ?: dm.heightPixels,
            densityDpi = dm.densityDpi,
            refreshRateHz = refresh,
            supportedRefreshRatesHz = supportedRates,
            hdrSupported = hdrLabel,
            uptimeMs = uptime,
            deepSleepMs = (elapsed - uptime).coerceAtLeast(0L)
        )
    }

    fun isBatteryUnrestricted(context: Context): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    fun formatShareReport(
        hw: HardwareSnapshot,
        r: Reading?,
        capacity: CapacityResult?,
        dualCell: Boolean
    ): String = buildString {
        appendLine("Charge Monitor — Battery & Device Summary")
        appendLine("Device: ${hw.manufacturer} ${hw.model} (${hw.soc})")
        appendLine("Android ${hw.androidRelease} (API ${hw.apiLevel}) · Security patch ${hw.securityPatch}")
        appendLine("Display: ${hw.widthPx}×${hw.heightPx} @ ${hw.refreshRateHz.roundToInt()} Hz")
        appendLine("Memory: ${String.format(Locale.getDefault(), "%.1f", hw.ramTotalBytes / 1073741824.0)} GiB RAM · ${String.format(Locale.getDefault(), "%.1f", hw.storageTotalBytes / 1073741824.0)} GiB storage")
        r?.let {
            appendLine("Battery: ${it.level?.let { l -> "$l%" } ?: "—"} · ${it.temperatureC?.let { t -> "%.1f°C".format(t) } ?: "—"} · ${it.displayPowerW(dualCell)?.let { w -> "%.1f W".format(w) } ?: "—"}")
            it.cycleCount?.let { c -> appendLine("OS cycles: $c") }
        }
        capacity?.mah?.let { est ->
            appendLine("Estimated capacity: ${String.format(Locale.getDefault(), "%.0f", est)} mAh (${capacity.eligibleSessions} qualifying sessions)")
        }
        appendLine("100% offline · Generated by Charge Monitor")
    }

    private fun hdrName(type: Int): String? = when (type) {
        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
        Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
        Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
        else -> null
    }
}
