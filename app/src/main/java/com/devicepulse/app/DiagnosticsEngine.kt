package com.devicepulse.app

import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class HardwareTestId(val title: String, val subtitle: String, val icon: String) {
    TOUCHSCREEN("Touchscreen & Multi-Touch", "Swipe grid & multi-finger dead-zone check", "touch"),
    DISPLAY("Display & Dead Pixels", "Full-screen RGB, white, black & gray check", "device"),
    SENSORS("Motion & Light Sensors", "Live accelerometer, gyro, compass, proximity & light", "sensor"),
    SPEAKERS("Stereo Speakers", "Offline left, right & stereo sine-tone test", "speaker"),
    VIBRATION("Vibration & Haptics", "Short tap, double pulse & long motor check", "vibrate"),
    BUTTONS_PORT("Buttons & Charging Port", "Volume keys & detected wired power", "chargers")
}

enum class TestStatus(val label: String) {
    UNTESTED("Untested"),
    PASSED("Passed"),
    ISSUE("Issue")
}

data class HardwareTestOutcome(
    val status: TestStatus = TestStatus.UNTESTED,
    val checkedAtWall: Long? = null,
    val summary: String? = null
)

object DiagnosticPersistence {
    fun encode(outcomes: Map<HardwareTestId, HardwareTestOutcome>): String =
        outcomes.entries
            .filter { it.value.status != TestStatus.UNTESTED }
            .joinToString("\n") { (id, o) ->
                val safeSummary = (o.summary ?: "").replace("\n", " ").replace("|", "/").take(140)
                "${id.name}|${o.status.name}|${o.checkedAtWall ?: 0L}|$safeSummary"
            }

    fun decode(raw: String?): Map<HardwareTestId, HardwareTestOutcome> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = linkedMapOf<HardwareTestId, HardwareTestOutcome>()
        raw.lineSequence().forEach { line ->
            val parts = line.split("|", limit = 4)
            if (parts.size >= 3) {
                val id = runCatching { HardwareTestId.valueOf(parts[0]) }.getOrNull() ?: return@forEach
                val status = runCatching { TestStatus.valueOf(parts[1]) }.getOrNull() ?: return@forEach
                val wall = parts[2].toLongOrNull()?.takeIf { it > 0L }
                val summary = parts.getOrNull(3)?.takeIf { it.isNotBlank() }
                out[id] = HardwareTestOutcome(status = status, checkedAtWall = wall, summary = summary)
            }
        }
        return out
    }
}

enum class SymptomSeverity(val label: String) {
    GOOD("Healthy"),
    ATTENTION("Attention"),
    ISSUE("Action needed"),
    NEEDS_DATA("Needs check")
}

enum class SymptomAction {
    OPEN_LIVE_METER,
    OPEN_BATTERY_SETTINGS,
    OPEN_STORAGE_SETTINGS,
    OPEN_CHARGERS,
    RUN_HARDWARE_TESTS
}

data class SymptomCheckResult(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: String,
    val severity: SymptomSeverity,
    val headline: String,
    val metrics: List<Pair<String, String>>,
    val findings: List<String>,
    val recommendations: List<String>,
    val actionLabel: String? = null,
    val action: SymptomAction? = null
)

internal object SymptomTroubleshooter {
    fun evaluateAll(
        reading: Reading?,
        hardware: HardwareSnapshot?,
        today: Daily?,
        dischargeCycle: DischargeCycle?,
        liveMeter: LiveWindowStats?,
        sessions: List<Session>,
        preferences: Preferences
    ): List<SymptomCheckResult> = listOf(
        evaluateCharging(reading, liveMeter, preferences),
        evaluateThermals(reading, preferences),
        evaluateDrain(reading, hardware, today, dischargeCycle),
        evaluatePerformance(reading, hardware),
        evaluateBatteryHealth(reading, sessions, preferences)
    )

    private fun evaluateCharging(r: Reading?, meter: LiveWindowStats?, p: Preferences): SymptomCheckResult {
        val mode = r?.chargingStateMode(p.dualCellBattery) ?: ChargingStateMode.UNKNOWN
        val power = meter?.avgPowerW ?: r?.displayPowerW(p.dualCellBattery)
        val hot = (r?.thermal ?: 0) >= 2 || (r?.temperatureC ?: 0.0) >= p.heatLimit
        val severity: SymptomSeverity
        val headline: String
        val findings = mutableListOf<String>()
        when {
            r == null || r.plugged != true -> {
                severity = SymptomSeverity.NEEDS_DATA; headline = "Connect a charger to observe charging power"
                findings += "No connected charging setup is currently available to compare."
            }
            mode == ChargingStateMode.FULL || (r.level ?: 0) >= 99 -> {
                severity = SymptomSeverity.GOOD; headline = "Battery is at or near its reported full level"
                findings += "Low net power near full charge is not evidence of a cable or charger fault."
            }
            mode == ChargingStateMode.OS_CAP_HOLD || mode == ChargingStateMode.BYPASS_OR_HOLD -> {
                severity = if (hot) SymptomSeverity.ATTENTION else SymptomSeverity.NEEDS_DATA
                headline = "Android reports charging paused"
                findings += "A charge policy, temperature, power availability or other device behavior may explain the pause. The app cannot confirm bypass charging."
            }
            hot -> {
                severity = SymptomSeverity.ATTENTION; headline = "Temperature or OS thermal pressure is elevated"
                findings += "Heat may affect charge rate; this does not establish a charger fault."
            }
            power == null -> {
                severity = SymptomSeverity.NEEDS_DATA; headline = "Charging power sensor is unavailable"
                findings += "Battery level and temperature may still be available."
            }
            (r.level ?: 0) >= 80 && power >= 0 -> {
                severity = SymptomSeverity.GOOD; headline = "High battery level; charge power may taper"
                findings += "Repeat comparisons at similar lower battery levels instead of judging the setup near full charge."
            }
            power < 0 -> {
                severity = SymptomSeverity.ATTENTION; headline = "Net battery discharge while connected"
                findings += "The current sensor reports net discharge. Phone activity, the power source or a sensor-unit/polarity issue may contribute."
            }
            power < 6 -> {
                severity = SymptomSeverity.ATTENTION; headline = "Low observed battery power (${num(power, "W")})"
                findings += "This is a net battery reading. It does not measure adapter capacity or identify a damaged cable."
            }
            else -> {
                severity = SymptomSeverity.GOOD; headline = "Observed charging power: ${num(power, "W")}"
                findings += "Charging protocol and maximum adapter capability are not exposed by this measurement."
            }
        }
        return SymptomCheckResult(
            id = "slow_charging", title = "Charging Power Check", subtitle = "Observed net power and reported charging state", icon = "bolt",
            severity = severity, headline = headline,
            metrics = listOf("Charging state" to chargingModeLabel(mode, r), "Net power" to num(power, "W"),
                "Voltage" to num(r?.voltageMv?.div(1000.0), "V", 2)),
            findings = findings,
            recommendations = listOf("For comparison, use a cool phone around 20–60% battery with similar screen activity.",
                "Use Chargers to save observations and compare comparable completed charges. Check sensor settings only if readings appear inconsistent."),
            actionLabel = "Open Chargers", action = SymptomAction.OPEN_CHARGERS
        )
    }

    private fun evaluateThermals(r: Reading?, p: Preferences): SymptomCheckResult {
        val tempC = r?.temperatureC
        val thermal = r?.thermal
        val metrics = listOf(
            "Battery temp" to fmtTemp(tempC, p.tempUnit),
            "OS thermal state" to thermalName(thermal),
            "Power source" to plugName(r?.plug),
            "Net power" to num(r?.displayPowerW(p.dualCellBattery), "W")
        )
        val findings = mutableListOf<String>()
        val recs = mutableListOf<String>()
        val severity: SymptomSeverity
        val headline: String

        when {
            (thermal != null && thermal >= 3) || (tempC != null && tempC >= p.heatLimit) -> {
                severity = SymptomSeverity.ISSUE
                headline = "Overheating detected (${fmtTemp(tempC, p.tempUnit)})"
                findings += "Thermal status is '${thermalName(thermal)}'. Sustained heat above ${fmtTemp(42.0, p.tempUnit)} accelerates permanent battery degradation and throttles CPU/GPU speed."
                if (r.plugged == true) {
                    findings += "Active charging is adding chemical heat on top of screen/CPU load."
                    recs += "Unplug or switch to a cooler slower brick / bypass charging until temperature drops below ${fmtTemp(38.0, p.tempUnit)}."
                }
                recs += "Close camera/gaming apps, dim brightness, and remove thick insulating cases."
            }
            (thermal != null && thermal >= 1) || (tempC != null && tempC >= 38.0) -> {
                severity = SymptomSeverity.ATTENTION
                headline = "Running warm (${fmtTemp(tempC, p.tempUnit)})"
                findings += "Mild thermal load detected (OS thermal: ${thermalName(thermal)})."
                if (r.plug == 4) {
                    findings += "Wireless charging generates extra coil heat—misalignment worsens thermal loss."
                    recs += "Re-center the phone on the Qi/Qi2 pad or switch to wired charging when warm."
                } else {
                    recs += "Keep heat alerts enabled in Settings (${fmtTemp(p.heatLimit.toDouble(), p.tempUnit)}) to catch spikes early."
                }
            }
            tempC != null && tempC <= p.coldLimit -> {
                severity = SymptomSeverity.ATTENTION
                headline = "Battery is cold (${fmtTemp(tempC, p.tempUnit)})"
                findings += "Charging lithium or silicon-carbon cells near freezing risks lithium plating."
                recs += "Warm the phone to room temperature before fast charging."
            }
            tempC != null -> {
                severity = SymptomSeverity.GOOD
                headline = "Cool and thermally balanced (${fmtTemp(tempC, p.tempUnit)})"
                findings += "Battery temperature and OS thermal status (${thermalName(thermal)}) are in the safe comfort zone."
                recs += "No thermal action needed right now."
            }
            else -> {
                severity = SymptomSeverity.NEEDS_DATA
                headline = "Waiting for thermal telemetry"
                findings += "Sensor reading not yet available."
                recs += "Tap Refresh to re-read battery and thermal sensors."
            }
        }

        return SymptomCheckResult(
            id = "overheating",
            title = "Overheating & Thermal Guard",
            subtitle = "Battery temp, CPU throttling & wireless coil heat",
            icon = "temp",
            severity = severity,
            headline = headline,
            metrics = metrics,
            findings = findings,
            recommendations = recs,
            actionLabel = "OS Battery Usage",
            action = SymptomAction.OPEN_BATTERY_SETTINGS
        )
    }

    private fun evaluateDrain(
        r: Reading?,
        hw: HardwareSnapshot?,
        today: Daily?,
        cycle: DischargeCycle?
    ): SymptomCheckResult {
        val offDrain = today?.drainRate(false)
        val onDrain = today?.drainRate(true)
        val deepSleep = cycle?.deepSleepPercent() ?: today?.deepSleepPercent()
        val bootSleepPct = hw?.let {
            val total = it.uptimeMs + it.deepSleepMs
            if (total > 600_000L) it.deepSleepMs * 100.0 / total else null
        }

        val metrics = listOf(
            "Screen-off drain" to num(offDrain, "%/h"),
            "Screen-on drain" to num(onDrain, "%/h"),
            "Deep sleep (off)" to num(deepSleep, "%", 0),
            "Boot deep sleep" to num(bootSleepPct, "%", 0)
        )

        val findings = mutableListOf<String>()
        val recs = mutableListOf<String>()
        val severity: SymptomSeverity
        val headline: String

        when {
            (offDrain != null && offDrain >= 2.5) || (deepSleep != null && deepSleep < 55.0) -> {
                severity = SymptomSeverity.ISSUE
                headline = "High standby drain / wake-lock activity"
                offDrain?.let { findings += "Screen-off drain is ${num(it, "%/h")} (healthy standby is usually under 1.2%/h)." }
                deepSleep?.let {
                    if (it < 65.0) findings += "Deep sleep is only ${num(it, "%", 0)}—something is keeping the CPU awake while the screen is off."
                }
                recs += "Open Android Battery Usage to spot background apps with high background time."
                recs += "Check weak mobile signal, Bluetooth scans, or runaway sync apps."
            }
            (offDrain != null && offDrain >= 1.5) || (onDrain != null && onDrain >= 15.0) || (deepSleep != null && deepSleep < 72.0) -> {
                severity = SymptomSeverity.ATTENTION
                headline = "Elevated battery drain observed"
                onDrain?.let {
                    if (it >= 15.0) findings += "Screen-on drain is ${num(it, "%/h")}—likely high brightness, 120Hz lock, 5G, or camera/gaming."
                }
                offDrain?.let {
                    if (it >= 1.5) findings += "Screen-off drain (${num(it, "%/h")}) is slightly above ideal."
                }
                recs += "Start Charge Monitor recording overnight once to isolate screen-off drain vs. active usage."
            }
            offDrain != null || onDrain != null || bootSleepPct != null -> {
                severity = SymptomSeverity.GOOD
                headline = "Standby & active drain look normal"
                deepSleep?.let { findings += "Device reaches ${num(it, "%", 0)} deep sleep while screen is off." }
                    ?: bootSleepPct?.let { findings += "Since boot, ${num(it, "%", 0)} of total time was spent in low-power deep sleep." }
                if (offDrain == null && onDrain == null) {
                    findings += "Enable background recording for 15+ minutes unplugged to capture exact %/h drain rates."
                }
                recs += "Review History → Summary after a full day for detailed screen-on vs. screen-off curves."
            }
            else -> {
                severity = SymptomSeverity.NEEDS_DATA
                headline = "Record an unplugged window to measure drain"
                findings += "Drain diagnostics need at least 15 minutes of unplugged recording."
                recs += "Tap Start on the Live tab before leaving the phone idle."
            }
        }

        return SymptomCheckResult(
            id = "fast_drain",
            title = "Fast Drain & Standby Sleep",
            subtitle = "Overnight drain, wake locks & deep-sleep efficiency",
            icon = "moon",
            severity = severity,
            headline = headline,
            metrics = metrics,
            findings = findings,
            recommendations = recs,
            actionLabel = "OS Battery Usage",
            action = SymptomAction.OPEN_BATTERY_SETTINGS
        )
    }

    private fun evaluatePerformance(r: Reading?, hw: HardwareSnapshot?): SymptomCheckResult {
        if (hw == null) {
            return SymptomCheckResult(
                id = "lag_storage",
                title = "Lag, RAM & Storage Pressure",
                subtitle = "Storage headroom, memory pressure & thermal slowdowns",
                icon = "storage",
                severity = SymptomSeverity.NEEDS_DATA,
                headline = "Loading hardware snapshot…",
                metrics = emptyList(),
                findings = listOf("Waiting for storage and memory inspection."),
                recommendations = listOf("Tap Refresh at the top of Diagnose.")
            )
        }
        val storageFreePct = if (hw.storageTotalBytes > 0) hw.storageAvailBytes * 100.0 / hw.storageTotalBytes else null
        val ramFreePct = if (hw.ramTotalBytes > 0) hw.ramAvailBytes * 100.0 / hw.ramTotalBytes else null
        val uptimeDays = (hw.uptimeMs + hw.deepSleepMs) / 86_400_000.0
        val throttled = (r?.thermal ?: 0) >= 2

        val metrics = listOf(
            "Free storage" to "${num(hw.storageAvailBytes / 1073741824.0, "GiB")} (${num(storageFreePct, "%", 0)})",
            "Free RAM" to "${num(hw.ramAvailBytes / 1073741824.0, "GiB")} (${num(ramFreePct, "%", 0)})",
            "Thermal throttle" to if (throttled) thermalName(r?.thermal) else "None",
            "Since reboot" to String.format(Locale.getDefault(), "%.1f d", uptimeDays)
        )

        val findings = mutableListOf<String>()
        val recs = mutableListOf<String>()
        val severity: SymptomSeverity
        val headline: String

        val lowStorage = storageFreePct != null && storageFreePct < 10.0
        val tightStorage = storageFreePct != null && storageFreePct < 18.0
        val lowRam = ramFreePct != null && ramFreePct < 12.0

        when {
            lowStorage || throttled -> {
                severity = SymptomSeverity.ISSUE
                headline = if (lowStorage) "Low storage headroom" else "OS thermal pressure reported"
                if (lowStorage) {
                    findings += "Only ${num(storageFreePct, "%", 0)} internal storage is free; low storage can affect performance."
                    recs += "Free up at least 15–20% storage (clear large video caches, old downloads, or unused apps)."
                }
                if (throttled) {
                    findings += "OS thermal state is '${thermalName(r?.thermal)}'; processor clocks are not measured here."
                    recs += "Pause heavy tasks and let the device cool down."
                }
            }
            tightStorage || lowRam -> {
                severity = SymptomSeverity.ATTENTION
                headline = "Minor performance headroom warning"
                if (tightStorage) findings += "Storage is getting tight (${num(storageFreePct, "%", 0)} free)."
                if (lowRam) findings += "Available RAM is low (${num(ramFreePct, "%", 0)} free), which may cause apps to reload frequently."

                recs += "Free extra storage space or restart only if you notice persistent performance problems."
            }
            else -> {
                severity = SymptomSeverity.GOOD
                headline = "Storage, RAM & thermals have healthy headroom"
                findings += "Flash storage (${num(storageFreePct, "%", 0)} free) and RAM (${num(ramFreePct, "%", 0)} free) are well within healthy bounds."
                recs += "If touch or display still feels unresponsive, run the Touchscreen & Display self-tests below."
            }
        }

        return SymptomCheckResult(
            id = "lag_storage",
            title = "Lag, RAM & Storage Pressure",
            subtitle = "Storage headroom, memory pressure & thermal slowdowns",
            icon = "storage",
            severity = severity,
            headline = headline,
            metrics = metrics,
            findings = findings,
            recommendations = recs,
            actionLabel = "Open Storage Settings",
            action = SymptomAction.OPEN_STORAGE_SETTINGS
        )
    }

    private fun evaluateBatteryHealth(
        r: Reading?,
        sessions: List<Session>,
        p: Preferences
    ): SymptomCheckResult {
        val cap = CapacityEstimator.estimate(sessions, p.partialCapacityMode, p.dualCellBattery)
        val healthPct = if (cap.mah != null && p.designCapacityMah != null && p.designCapacityMah > 0) {
            (cap.mah / p.designCapacityMah * 100.0).coerceIn(0.0, 120.0)
        } else {
            null
        }
        val cycles = r?.cycleCount
        val euBenchmarkText = cycles?.toString() ?: "Unavailable on OS"

        val metrics = listOf(
            "OS condition" to healthName(r?.health),
            "OS cycle count" to euBenchmarkText,
            "Est. capacity" to (cap.mah?.let { num(it, "mAh", 0) } ?: "${cap.eligibleSessions}/3 sessions"),
            "Est. health" to (healthPct?.let { num(it, "%", 0) } ?: if (p.designCapacityMah == null) "Set design mAh" else "Calibrating")
        )

        val findings = mutableListOf<String>()
        val recs = mutableListOf<String>()
        val severity: SymptomSeverity
        val headline: String

        val hardwareFault = r?.health != null && r.health in setOf(3, 4, 5, 6)
        when {
            hardwareFault -> {
                severity = SymptomSeverity.ISSUE
                headline = "Android reports battery fault: ${healthName(r.health)}"
                findings += "The system battery controller flagged '${healthName(r.health)}'."
                recs += "Back up important data and have the battery inspected or replaced."
            }
            healthPct != null && healthPct < 80.0 -> {
                severity = SymptomSeverity.ATTENTION
                headline = "Estimated capacity is below 80% of the entered design capacity"
                findings += "Estimated remaining capacity is ${num(healthPct, "%", 0)} of entered ${p.designCapacityMah} mAh. This is not a laboratory health measurement."
                recs += "Use an 80% charge limit and keep temperatures below 38°C to extend remaining lifespan, and consult a technician if you also notice reduced runtime or battery symptoms."
            }
            healthPct != null -> {
                severity = SymptomSeverity.GOOD
                headline = "Estimated battery health is ${num(healthPct, "%", 0)}"
                findings += "Based on ${cap.eligibleSessions} consistent qualifying sessions (${num(cap.mah, "mAh", 0)} vs ${p.designCapacityMah} mAh rated)."
                if (p.siliconCarbonBattery) {
                    findings += "Silicon-carbon chemistry was selected manually for this report; it is not detected or independently verified."
                }
                recs += "Share a self-test report from the top bar if selling or archiving your device health."
            }
            else -> {
                severity = SymptomSeverity.NEEDS_DATA
                headline = if (p.designCapacityMah == null) "Set rated capacity in Settings for health %" else "Collecting calibration sessions (${cap.eligibleSessions}/3)"
                if (p.designCapacityMah == null) {
                    findings += "Enter your phone's rated design capacity (mAh) in Settings to compute health percentage."
                }
                if (cap.mah == null) {
                    findings += "${cap.progressText}. Each session needs >=${cap.minGainPercent}% gain and good sensor coverage."
                }
                recs += "If you cap charging at 80%, enable Partial (>=20%) calibration in Settings."
            }
        }

        return SymptomCheckResult(
            id = "battery_health",
            title = "Battery Aging & Used-Phone Check",
            subtitle = "Estimated capacity, reported cycle count & chemistry",
            icon = "battery",
            severity = severity,
            headline = headline,
            metrics = metrics,
            findings = findings,
            recommendations = recs,
            actionLabel = "Run Hardware Tests",
            action = SymptomAction.RUN_HARDWARE_TESTS
        )
    }

    private fun chargingModeLabel(mode: ChargingStateMode, r: Reading?): String = when (mode) {
        ChargingStateMode.CHARGING -> "Charging (${plugName(r?.plug)})"
        ChargingStateMode.BYPASS_OR_HOLD -> "Bypass / Power hold"
        ChargingStateMode.OS_CAP_HOLD -> "80% OS cap hold"
        ChargingStateMode.FULL -> "Full"
        ChargingStateMode.DISCHARGING -> "Unplugged"
        ChargingStateMode.UNKNOWN -> "Unknown"
    }

    private fun fmtTemp(tempC: Double?, unit: String): String =
        num(Measurements.displayTemp(tempC, unit), Measurements.tempSuffix(unit))
}

internal object DiagnosticCertificate {
    fun buildReport(
        hw: HardwareSnapshot?,
        reading: Reading?,
        capacity: CapacityResult,
        bestCharger: ProfileComparison?,
        symptoms: List<SymptomCheckResult>,
        outcomes: Map<HardwareTestId, HardwareTestOutcome>,
        preferences: Preferences,
        generatedAtWall: Long = System.currentTimeMillis()
    ): String = buildString {
        val dateStr = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(generatedAtWall))
        val dual = preferences.dualCellBattery
        appendLine("========================================")
        appendLine("  CHARGE MONITOR SELF-TEST REPORT")
        appendLine("========================================")
        appendLine("Generated: $dateStr (Local self-test report)")
        appendLine()

        appendLine("[1] DEVICE & HARDWARE")
        if (hw != null) {
            appendLine("- Model: ${hw.manufacturer} ${hw.model}")
            appendLine("- SoC / CPU: ${hw.soc} (${hw.cpuCores} cores)")
            appendLine("- OS: Android ${hw.androidRelease} (API ${hw.apiLevel}) · Security patch ${hw.securityPatch}")
            appendLine("- Display: ${hw.widthPx}x${hw.heightPx} @ ${hw.refreshRateHz.roundToInt()} Hz")
            appendLine(
                "- RAM / Storage Free: ${num(hw.ramAvailBytes / 1073741824.0, "GiB")} / ${num(hw.ramTotalBytes / 1073741824.0, "GiB")} RAM · " +
                    "${num(hw.storageAvailBytes / 1073741824.0, "GiB")} / ${num(hw.storageTotalBytes / 1073741824.0, "GiB")} Storage"
            )
        } else {
            appendLine("- Hardware snapshot unavailable")
        }
        appendLine()

        appendLine("[2] BATTERY HEALTH & POWER")
        reading?.let { r ->
            appendLine("- Current Snapshot: ${r.level?.let { "$it%" } ?: "—"} · ${statusName(r)} · ${num(r.displayPowerW(dual), "W")} · ${num(r.displayTemp(preferences.tempUnit), Measurements.tempSuffix(preferences.tempUnit))}")
            appendLine("- OS Condition / Thermal: ${healthName(r.health)} · Thermal ${thermalName(r.thermal)}")
            r.cycleCount?.let { c ->
                val eu = "OS reported; cycle count alone does not determine condition"
                appendLine("- OS Cycle Count: $c ($eu)")
            }
            r.chargingPolicy?.takeIf { it > 1 }?.let {
                appendLine("- Charging Policy: ${BatterySource.chargingPolicyLabel(it)}")
            }
        }
        val chemNotes = listOfNotNull(
            if (dual) "Dual-cell (2S)" else null,
            if (preferences.siliconCarbonBattery) "Silicon-Carbon (Si-C)" else null
        ).joinToString(" · ")
        if (chemNotes.isNotEmpty()) appendLine("- Cell Profile: $chemNotes")
        capacity.mah?.let { est ->
            val pct = preferences.designCapacityMah?.takeIf { it > 0 }?.let { " (${num(est / it * 100, "%", 0)} of ${it} mAh rated)" }.orEmpty()
            appendLine("- Estimated Capacity: ${num(est, "mAh", 0)}$pct [${capacity.eligibleSessions} qualifying sessions]")
        } ?: appendLine("- Estimated Capacity: Calibrating (${capacity.eligibleSessions}/3 qualifying sessions)")
        bestCharger?.medianW?.let { w ->
            appendLine("- Best Benchmarked Charger: ${bestCharger.profile.charger} (${num(w, "W")} median, ${num(bestCharger.peakW, "W")} peak)")
        }
        appendLine()

        appendLine("[3] AUTOMATED SYMPTOM CHECKS")
        symptoms.forEach { s ->
            appendLine("- [${s.severity.label.uppercase(Locale.US)}] ${s.title}: ${s.headline}")
        }
        appendLine()

        appendLine("[4] INTERACTIVE HARDWARE SELF-TESTS")
        val passedCount = HardwareTestId.entries.count { outcomes[it]?.status == TestStatus.PASSED }
        appendLine("Summary: $passedCount / ${HardwareTestId.entries.size} Passed")
        HardwareTestId.entries.forEach { id ->
            val o = outcomes[id] ?: HardwareTestOutcome()
            val detail = o.summary?.let { " — $it" }.orEmpty()
            appendLine("- [${o.status.label.uppercase(Locale.US)}] ${id.title}$detail")
        }
        appendLine()
        appendLine("User-assisted on-device report by Charge Monitor. No hardware certification.")
    }
}
