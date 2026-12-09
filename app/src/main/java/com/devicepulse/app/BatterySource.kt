package com.devicepulse.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager as BM
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

class BatterySource(private val context: Context) {
    private val bm: BM? = runCatching { context.getSystemService(BM::class.java) }.getOrNull()
    private val pm: PowerManager? = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
    private val scaleLock = Any()
    private var observedScale = CurrentScaleObservation()

    fun read(p: Preferences = Preferences()): Reading {
        val i = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        fun extra(key: String): Int = i?.getIntExtra(key, Int.MIN_VALUE) ?: Int.MIN_VALUE
        fun prop(key: Int): Int = runCatching { bm?.getIntProperty(key) ?: Int.MIN_VALUE }.getOrDefault(Int.MIN_VALUE)
        fun longProp(key: Int): Long = runCatching { bm?.getLongProperty(key) ?: Long.MIN_VALUE }.getOrDefault(Long.MIN_VALUE)
        val boot = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrNull()
        val present = i?.getBooleanExtra(BM.EXTRA_PRESENT, true) == true
        val levelVal = Measurements.level(extra(BM.EXTRA_LEVEL), extra(BM.EXTRA_SCALE)).takeIf { present }
        val plugVal = extra(BM.EXTRA_PLUGGED).takeIf { it >= 0 }
        val statusVal = extra(BM.EXTRA_STATUS).takeIf { it in 1..5 }
        val rawCurr = Measurements.current(prop(BM.BATTERY_PROPERTY_CURRENT_NOW)).takeIf { present }
        val rawAvg = Measurements.current(prop(BM.BATTERY_PROPERTY_CURRENT_AVERAGE)).takeIf { present }
        val snapshotScale = synchronized(scaleLock) {
            observedScale = observedScale.observe(rawCurr, plugVal, statusVal, levelVal, rawAvg)
            observedScale
        }
        return Reading(
            wall = System.currentTimeMillis(),
            elapsed = SystemClock.elapsedRealtime(),
            boot = boot,
            level = levelVal,
            plug = plugVal,
            status = statusVal,
            currentUa = CurrentCalibration.normalizeToUa(rawCurr, plugVal, statusVal, p.currentUnitMode, p.invertCurrentSign, levelVal, snapshotScale),
            voltageMv = Measurements.voltage(extra(BM.EXTRA_VOLTAGE)).takeIf { present },
            temperatureC = Measurements.temp(extra(BM.EXTRA_TEMPERATURE)).takeIf { present },
            chargeUah = Measurements.charge(prop(BM.BATTERY_PROPERTY_CHARGE_COUNTER)).takeIf { present },
            health = extra(BM.EXTRA_HEALTH).takeIf { it in 2..7 && present },
            cycleCount = if (Build.VERSION.SDK_INT >= 34) extra(BM.EXTRA_CYCLE_COUNT).takeIf { it >= 0 && present } else null,
            etaMs = if (Build.VERSION.SDK_INT >= 28 && present) runCatching { bm?.computeChargeTimeRemaining() }.getOrNull()?.takeIf { it >= 0 } else null,
            screenOn = runCatching { pm?.isInteractive == true }.getOrDefault(true),
            thermal = if (Build.VERSION.SDK_INT >= 29) runCatching { pm?.currentThermalStatus }.getOrNull() else null,
            technology = i?.getStringExtra(BM.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() && present },
            uptimeMs = SystemClock.uptimeMillis(),
            averageCurrentUa = CurrentCalibration.normalizeToUa(rawAvg, plugVal, statusVal, p.currentUnitMode, p.invertCurrentSign, levelVal, snapshotScale),
            energyCounterNwh = Measurements.energyNwh(longProp(BM.BATTERY_PROPERTY_ENERGY_COUNTER)).takeIf { present },
            chargingPolicy = if (Build.VERSION.SDK_INT >= 34 && present) extra(BM.EXTRA_CHARGING_STATUS).takeIf { it > 0 } else null,
            rawCurrent = rawCurr,
            scaleObservation = snapshotScale
        )
    }

    companion object {
        fun chargingPolicyLabel(policy: Int?): String = when (policy) {
            1 -> "Standard"
            2 -> "Adaptive (Always-on)"
            3 -> "Adaptive (AC)"
            4 -> "Long-life limit (80%)"
            else -> "Unavailable"
        }
    }
}
