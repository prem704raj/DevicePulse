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
    private val bm = context.getSystemService(BM::class.java)
    private val pm = context.getSystemService(PowerManager::class.java)

    fun read(): Reading {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun extra(key: String): Int = i?.getIntExtra(key, Int.MIN_VALUE) ?: Int.MIN_VALUE
        fun prop(key: Int): Int = runCatching { bm.getIntProperty(key) }.getOrDefault(Int.MIN_VALUE)
        fun longProp(key: Int): Long = runCatching { bm.getLongProperty(key) }.getOrDefault(Long.MIN_VALUE)
        val boot = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrNull()
        val present = i?.getBooleanExtra(BM.EXTRA_PRESENT, true) == true
        return Reading(
            wall = System.currentTimeMillis(),
            elapsed = SystemClock.elapsedRealtime(),
            boot = boot,
            level = Measurements.level(extra(BM.EXTRA_LEVEL), extra(BM.EXTRA_SCALE)).takeIf { present },
            plug = extra(BM.EXTRA_PLUGGED).takeIf { it >= 0 },
            status = extra(BM.EXTRA_STATUS).takeIf { it in 1..5 },
            currentUa = Measurements.current(prop(BM.BATTERY_PROPERTY_CURRENT_NOW)).takeIf { present },
            voltageMv = Measurements.voltage(extra(BM.EXTRA_VOLTAGE)).takeIf { present },
            temperatureC = Measurements.temp(extra(BM.EXTRA_TEMPERATURE)).takeIf { present },
            chargeUah = Measurements.charge(prop(BM.BATTERY_PROPERTY_CHARGE_COUNTER)).takeIf { present },
            health = extra(BM.EXTRA_HEALTH).takeIf { it in 2..7 && present },
            cycleCount = if (Build.VERSION.SDK_INT >= 34) extra(BM.EXTRA_CYCLE_COUNT).takeIf { it >= 0 && present } else null,
            etaMs = if (Build.VERSION.SDK_INT >= 28 && present) runCatching { bm.computeChargeTimeRemaining() }.getOrNull()?.takeIf { it >= 0 } else null,
            screenOn = pm.isInteractive,
            thermal = if (Build.VERSION.SDK_INT >= 29) pm.currentThermalStatus else null,
            technology = i?.getStringExtra(BM.EXTRA_TECHNOLOGY)?.takeIf { it.isNotBlank() && present },
            uptimeMs = SystemClock.uptimeMillis(),
            averageCurrentUa = Measurements.current(prop(BM.BATTERY_PROPERTY_CURRENT_AVERAGE)).takeIf { present },
            energyCounterNwh = Measurements.energyNwh(longProp(BM.BATTERY_PROPERTY_ENERGY_COUNTER)).takeIf { present },
            chargingPolicy = if (Build.VERSION.SDK_INT >= 34 && present) extra(BM.EXTRA_CHARGING_STATUS).takeIf { it > 0 } else null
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
