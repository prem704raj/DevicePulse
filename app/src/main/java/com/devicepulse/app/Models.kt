package com.devicepulse.app

import kotlin.math.abs

data class Reading(
    val wall: Long,
    val elapsed: Long,
    val boot: Int?,
    val level: Int?,
    val plug: Int?,
    val status: Int?,
    val currentUa: Int?,
    val voltageMv: Int?,
    val temperatureC: Double?,
    val chargeUah: Int?,
    val health: Int?,
    val cycleCount: Int?,
    val etaMs: Long?,
    val screenOn: Boolean,
    val thermal: Int?,
    val technology: String?,
    val uptimeMs: Long? = null,
    val averageCurrentUa: Int? = null,
    val energyCounterNwh: Long? = null,
    val chargingPolicy: Int? = null,
    val rawCurrent: Int? = null,
    val scaleObservation: CurrentScaleObservation = CurrentScaleObservation()
) {
    val powerW: Double? get() = currentUa?.let { i -> voltageMv?.let { v -> i.toDouble() * v / 1e9 } }
    val plugged: Boolean? get() = plug?.let { it != 0 }
    val inconsistentCurrent: Boolean get() = (currentUa ?: 0) > 0 && (plugged == false || status == 3)
    val usablePowerW: Double? get() = powerW.takeUnless { inconsistentCurrent }

    fun displayPowerW(dualCell: Boolean): Double? =
        usablePowerW?.let { it * Measurements.powerMultiplier(dualCell, voltageMv) }

    fun displayCurrentMa(dualCell: Boolean): Double? =
        currentUa?.div(1000.0)?.times(Measurements.chargeMultiplier(dualCell))

    fun displayChargeMah(dualCell: Boolean): Double? =
        chargeUah?.div(1000.0)?.times(Measurements.chargeMultiplier(dualCell))

    fun displayTemp(unit: String): Double? = Measurements.displayTemp(temperatureC, unit)

    fun chargingStateMode(dualCell: Boolean = false): ChargingStateMode {
        val pluggedNow = plugged
        if (pluggedNow == false) return ChargingStateMode.DISCHARGING
        if (pluggedNow != true) return ChargingStateMode.UNKNOWN
        val absMa = displayCurrentMa(dualCell)?.let(::abs)
        return when (status) {
            5 -> ChargingStateMode.FULL
            4 -> {
                val isCapPolicy = chargingPolicy == 4 ||
                    (chargingPolicy != null && chargingPolicy > 1 && level != null && level in 78..85)
                if (isCapPolicy) ChargingStateMode.OS_CAP_HOLD else ChargingStateMode.BYPASS_OR_HOLD
            }
            2 -> {
                if (chargingPolicy == 4 && level != null && level >= 80 && (absMa == null || absMa <= 120.0)) {
                    ChargingStateMode.OS_CAP_HOLD
                } else {
                    ChargingStateMode.CHARGING
                }
            }
            else -> ChargingStateMode.UNKNOWN
        }
    }
}

enum class ChargingStateMode {
    CHARGING,
    BYPASS_OR_HOLD,
    OS_CAP_HOLD,
    DISCHARGING,
    FULL,
    UNKNOWN
}

object Measurements {
    fun chargeMultiplier(dualCell: Boolean): Int = if (dualCell) 2 else 1

    /** Dual-cell (2S) packs at >=5.5V already include series voltage doubling in V*I. */
    fun powerMultiplier(dualCell: Boolean, voltageMv: Int?): Int =
        if (dualCell && (voltageMv == null || voltageMv < 5_500)) 2 else 1

    fun displayTemp(tempC: Double?, unit: String): Double? =
        tempC?.let { if (unit == "F") it * 9.0 / 5.0 + 32.0 else it }

    fun tempSuffix(unit: String): String = if (unit == "F") "°F" else "°C"

    fun speedTier(powerW: Double?, plugged: Boolean?): String? {
        if (plugged != true || powerW == null || powerW <= 0.2) return null
        return when {
            powerW < 7.5 -> "Slow charge"
            powerW < 15.0 -> "Standard charge"
            powerW < 25.0 -> "Fast charge"
            else -> "Super fast charge"
        }
    }

    fun clockChanged(a: Reading, b: Reading): Boolean =
        a.boot == b.boot && b.elapsed >= a.elapsed &&
            abs((b.wall - a.wall) - (b.elapsed - a.elapsed)) > 10_000

    fun gapLimit(plug: Int?, intervalSec: Int): Long =
        maxOf(10_000L, (if (plug != null && plug != 0) intervalSec else maxOf(30, intervalSec)) * 2000L)

    fun level(raw: Int, scale: Int): Int? =
        if (scale > 0 && raw in 0..scale) (raw.toLong() * 100 / scale).toInt() else null

    fun current(raw: Int): Int? = raw.takeIf { it in -100_000_000..100_000_000 }
    fun voltage(raw: Int): Int? = raw.takeIf { it in 1..20000 }
    fun temp(raw: Int): Double? = raw.takeIf { it in -500..1500 }?.div(10.0)
    fun charge(raw: Int): Int? = raw.takeIf { it >= 0 && it != Int.MAX_VALUE }
    fun energyNwh(raw: Long): Long? = raw.takeIf { it >= 0L && it != Long.MIN_VALUE && it != Long.MAX_VALUE }

    fun contiguous(a: Reading, b: Reading, maxGap: Long = 120_000): Boolean {
        val dt = b.elapsed - a.elapsed
        return a.boot == b.boot && dt in 1..maxGap && b.wall > a.wall &&
            abs((b.wall - a.wall) - dt) <= 10_000
    }

    fun deepSleepDeltaMs(a: Reading, b: Reading): Pair<Long, Long>? {
        val ua = a.uptimeMs ?: return null
        val ub = b.uptimeMs ?: return null
        val dt = b.elapsed - a.elapsed
        if (a.boot == null || a.boot != b.boot || dt <= 0 || ub < ua) return null
        val awake = (ub - ua).coerceAtMost(dt)
        return (dt - awake) to dt
    }

    fun drain(a: Reading, b: Reading): Double? {
        if (!contiguous(a, b) || a.plugged != false || b.plugged != false || a.screenOn != b.screenOn) return null
        val x = a.level ?: return null
        val y = b.level ?: return null
        return (x - y).takeIf { it >= 0 }?.let { it * 3_600_000.0 / (b.elapsed - a.elapsed) }
    }
}

data class Preferences(
    val chargeAlert: Boolean = false,
    val chargeLimit: Int = 80,
    val lowBatteryAlert: Boolean = false,
    val lowBatteryLimit: Int = 20,
    val heatAlert: Boolean = true,
    val unusualDrainAlert: Boolean = false,
    val heatLimit: Int = 42,
    val intervalSec: Int = 15,
    val theme: String = "System",
    val dynamicColor: Boolean = false,
    val amoledDark: Boolean = false,
    val designCapacityMah: Int? = null,
    val coldAlert: Boolean = false,
    val coldLimit: Int = 5,
    val quietHoursEnabled: Boolean = false,
    val quietStartMin: Int = 1380,
    val quietEndMin: Int = 420,
    val dualCellBattery: Boolean = false,
    val partialCapacityMode: Boolean = false,
    val statusIconMode: String = "App",
    val tempUnit: String = "C",
    val fullAlert: Boolean = false,
    val repeatChargeAlert: Boolean = false,
    val widgetTheme: String = "Dark",
    val siliconCarbonBattery: Boolean = false,
    val audibleChargeAlarm: Boolean = true,
    val chargeAlarmVibrate: Boolean = true,
    val alarmFadeIn: Boolean = false,
    val alarmSoundUri: String? = null,
    val currentUnitMode: String = "Auto",
    val invertCurrentSign: Boolean = false
)

data class CurrentCalibrationHint(
    val title: String,
    val detail: String,
    val suggestedUnitMode: String,
    val suggestedInvertSign: Boolean
)

data class CurrentScaleObservation(
    val seenMicroampMagnitude: Boolean = false,
    val consecutiveMaLikeCharging: Int = 0
) {
    val autoDetectedMa: Boolean
        get() = !seenMicroampMagnitude && consecutiveMaLikeCharging >= MIN_CONSECUTIVE_MA_READINGS

    fun observe(
        rawCurrent: Int?,
        plug: Int?,
        status: Int?,
        level: Int?,
        rawAverageCurrent: Int? = null
    ): CurrentScaleObservation {
        val valid = rawCurrent?.let(Measurements::current)
        val validAvg = rawAverageCurrent?.let(Measurements::current)
        if ((valid != null && abs(valid) > MICROAMP_PROOF_THRESHOLD) ||
            (validAvg != null && abs(validAvg) > MICROAMP_PROOF_THRESHOLD)
        ) {
            return copy(seenMicroampMagnitude = true, consecutiveMaLikeCharging = 0)
        }
        if (valid == null) return this
        val mag = abs(valid)
        val plugged = plug != null && plug != 0
        val activeChargingBelow90 = plugged && status == 2 && level != null && level < 90
        return when {
            seenMicroampMagnitude -> copy(consecutiveMaLikeCharging = 0)
            activeChargingBelow90 && mag in MA_CANDIDATE_MIN..MA_CANDIDATE_MAX ->
                copy(consecutiveMaLikeCharging = (consecutiveMaLikeCharging + 1).coerceAtMost(100))
            autoDetectedMa -> this
            activeChargingBelow90 ->
                copy(consecutiveMaLikeCharging = 0)
            else -> this
        }
    }

    companion object {
        const val MICROAMP_PROOF_THRESHOLD = 20_000
        const val MA_CANDIDATE_MIN = 100
        const val MA_CANDIDATE_MAX = 15_000
        const val MIN_CONSECUTIVE_MA_READINGS = 3
    }
}

object CurrentCalibration {
    fun normalizeToUa(
        raw: Int?,
        plug: Int?,
        status: Int?,
        unitMode: String = "Auto",
        invertSign: Boolean = false,
        level: Int? = null,
        observation: CurrentScaleObservation = CurrentScaleObservation()
    ): Int? {
        val valid = raw?.let(Measurements::current) ?: return null
        var ua = when (unitMode) {
            "mA" -> (valid.toLong() * 1000L).coerceIn(-100_000_000L, 100_000_000L).toInt()
            "uA" -> valid
            // Magnitude alone cannot distinguish a true low µA reading from OEM mA units.
            else -> valid
        }
        if (invertSign) ua = -ua
        return Measurements.current(ua)
    }

    fun detectMismatch(
        rawCurrent: Int?,
        plug: Int?,
        status: Int?,
        preferences: Preferences,
        level: Int? = null,
        observation: CurrentScaleObservation = CurrentScaleObservation()
    ): CurrentCalibrationHint? {
        val raw = rawCurrent?.let(Measurements::current) ?: return null
        if (raw == 0) return null
        val plugged = plug != null && plug != 0
        val discharging = plug == 0 || status == 3
        val charging = plugged && status == 2
        val normalized = normalizeToUa(
            raw = raw,
            plug = plug,
            status = status,
            unitMode = preferences.currentUnitMode,
            invertSign = preferences.invertCurrentSign,
            level = level,
            observation = observation
        ) ?: return null
        val magRaw = abs(raw)
        val confirmedMaCharging = observation.autoDetectedMa &&
            charging &&
            level != null &&
            level < 90 &&
            magRaw in CurrentScaleObservation.MA_CANDIDATE_MIN..CurrentScaleObservation.MA_CANDIDATE_MAX

        val invertedCharging = charging && normalized <= -50_000
        val invertedDischarging = discharging && normalized >= 50_000
        if (invertedCharging || invertedDischarging) {
            val suggestedUnit = if (confirmedMaCharging && preferences.currentUnitMode == "uA") "mA" else preferences.currentUnitMode
            return CurrentCalibrationHint(
                title = "Possible current polarity mismatch",
                detail = if (charging) {
                    "Negative current can reflect real net discharge while connected. Check device behavior and units before choosing a polarity override."
                } else {
                    "Your phone reports positive current while unplugged. Tap Calibrate to invert sign so drain wattage displays accurately."
                },
                suggestedUnitMode = suggestedUnit,
                suggestedInvertSign = !preferences.invertCurrentSign
            )
        }

        if (confirmedMaCharging && preferences.currentUnitMode == "uA") {
            return CurrentCalibrationHint(
                title = "Current appears reported in mA instead of µA",
                detail = "Raw sensor value ($raw) is persistently low. Low current alone does not prove an mA sensor. Switch only if your device is known to report mA.",
                suggestedUnitMode = "mA",
                suggestedInvertSign = preferences.invertCurrentSign
            )
        }

        if (confirmedMaCharging && abs(normalized) in 1..15_000 && preferences.currentUnitMode != "mA") {
            return CurrentCalibrationHint(
                title = "Current unit needs review",
                detail = "Raw current stayed near $magRaw. This may be a genuine low current or an OEM mA reading. Verify your device units before explicitly switching to mA.",
                suggestedUnitMode = "mA",
                suggestedInvertSign = preferences.invertCurrentSign
            )
        }
        return null
    }
}

enum class Alert { CHARGE, HEAT, LOW_BATTERY, COLD, FULL }

object QuietHours {
    fun isQuietMinute(minuteOfDay: Int, startMin: Int, endMin: Int): Boolean {
        val m = minuteOfDay.coerceIn(0, 1439)
        val s = startMin.coerceIn(0, 1439)
        val e = endMin.coerceIn(0, 1439)
        if (s == e) return false
        return if (s < e) m in s until e else m >= s || m < e
    }

    fun formatMinutes(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 1439)
        return "%02d:%02d".format(clamped / 60, clamped % 60)
    }
}

class AlertGate {
    private var chargeSent = false
    private var heatSent = false
    private var lowSent = false
    private var coldSent = false
    private var fullSent = false
    private var lastChargeAlertElapsed = Long.MIN_VALUE
    private var previous: Preferences? = null

    @Synchronized
    fun evaluate(
        r: Reading,
        p: Preferences,
        nowMinutesOfDay: Int = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
    ): List<Alert> = buildList {
        if (previous?.chargeLimit != p.chargeLimit || previous?.chargeAlert != p.chargeAlert) {
            chargeSent = false
            lastChargeAlertElapsed = Long.MIN_VALUE
        }
        if (previous?.heatLimit != p.heatLimit || previous?.heatAlert != p.heatAlert) heatSent = false
        if (previous?.lowBatteryLimit != p.lowBatteryLimit || previous?.lowBatteryAlert != p.lowBatteryAlert) lowSent = false
        if (previous?.coldLimit != p.coldLimit || previous?.coldAlert != p.coldAlert) coldSent = false
        if (previous?.fullAlert != p.fullAlert) fullSent = false
        previous = p

        if (r.plugged == false || (r.level != null && r.level < p.chargeLimit - 2)) {
            chargeSent = false
            lastChargeAlertElapsed = Long.MIN_VALUE
        }
        if (r.temperatureC != null && r.temperatureC < p.heatLimit - 2) heatSent = false
        if (r.plugged == true || (r.level != null && r.level > p.lowBatteryLimit + 2)) lowSent = false
        if (r.temperatureC != null && r.temperatureC > p.coldLimit + 2) coldSent = false
        if (r.plugged == false || (r.level != null && r.level < 98 && r.status != 5)) fullSent = false

        val inQuiet = p.quietHoursEnabled && QuietHours.isQuietMinute(nowMinutesOfDay, p.quietStartMin, p.quietEndMin)
        if (inQuiet) return@buildList

        val canRepeatCharge = chargeSent && p.repeatChargeAlert &&
            lastChargeAlertElapsed != Long.MIN_VALUE && (r.elapsed - lastChargeAlertElapsed) >= 60_000L
        if (p.chargeAlert && (!chargeSent || canRepeatCharge) && r.plugged == true && r.level != null && r.level >= p.chargeLimit) {
            add(Alert.CHARGE)
            chargeSent = true
            lastChargeAlertElapsed = r.elapsed
        }
        if (p.heatAlert && !heatSent && r.temperatureC != null && r.temperatureC >= p.heatLimit) {
            add(Alert.HEAT)
            heatSent = true
        }
        if (p.lowBatteryAlert && !lowSent && r.plugged == false && r.level != null && r.level <= p.lowBatteryLimit) {
            add(Alert.LOW_BATTERY)
            lowSent = true
        }
        if (p.coldAlert && !coldSent && r.temperatureC != null && r.temperatureC <= p.coldLimit) {
            add(Alert.COLD)
            coldSent = true
        }
        if (p.fullAlert && !fullSent && r.plugged == true && (r.status == 5 || r.level == 100)) {
            add(Alert.FULL)
            fullSent = true
        }
    }
}
