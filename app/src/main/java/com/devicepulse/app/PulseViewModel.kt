package com.devicepulse.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LiveWindowStats(
    val minPowerW: Double,
    val avgPowerW: Double,
    val maxPowerW: Double,
    val minMa: Double,
    val avgMa: Double,
    val maxMa: Double,
    val samples: Int
)

object LiveMeterMath {
    fun summarize(readings: List<Reading>, dualCell: Boolean): LiveWindowStats? {
        val powers = readings.mapNotNull { it.displayPowerW(dualCell) }
        val currents = readings.mapNotNull { it.displayCurrentMa(dualCell) }
        if (powers.size < 2 || currents.size < 2) return null
        return LiveWindowStats(
            minPowerW = powers.min(),
            avgPowerW = powers.average(),
            maxPowerW = powers.max(),
            minMa = currents.min(),
            avgMa = currents.average(),
            maxMa = currents.max(),
            samples = minOf(powers.size, currents.size)
        )
    }
}

class PulseViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PulseApp
    private val meterBuffer = MutableStateFlow<List<Reading>>(emptyList())

    val readings = flow {
        while (true) {
            val prefs = runCatching { app.settings.flow.first() }.getOrDefault(preferences.value)
            val value = try {
                withContext(Dispatchers.IO) { app.source.read(prefs) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (value != null) {
                val prev = meterBuffer.value
                val samePlug = prev.lastOrNull()?.plugged == value.plugged
                meterBuffer.value = (if (samePlug) prev else emptyList()).plus(value).takeLast(30)
                if (!app.monitoring.value) {
                    if (value.plugged == false && app.activeAlarm.value != null) {
                        AlertNotifier.stopAlarm(app)
                    }
                    val triggered = app.alertGate.evaluate(value, prefs)
                    if (triggered.isNotEmpty() || value.plugged != null) {
                        AlertNotifier.dispatch(app, value, prefs, triggered)
                    }
                }
            }
            emit(value)
            delay(2000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), null)

    val preferences = app.settings.flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Preferences())
    val onboardingCompleted = app.settings.onboardingCompletedFlow
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val testOutcomes = app.settings.diagnosticOutcomesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    val liveMeter = combine(meterBuffer, preferences) { list, p ->
        LiveMeterMath.summarize(list, p.dualCellBattery)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val sparklineWatts = combine(meterBuffer, preferences) { list, p ->
        list.mapNotNull { it.displayPowerW(p.dualCellBattery) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _reviewTrigger = MutableStateFlow(0L)
    val reviewTrigger = _reviewTrigger.asStateFlow()

    fun completeOnboarding() {
        viewModelScope.launch { runCatching { app.settings.completeOnboarding() } }
    }

    fun recordTestOutcome(id: HardwareTestId, status: TestStatus, summary: String) {
        viewModelScope.launch {
            runCatching {
                app.settings.saveTestOutcome(
                    id,
                    HardwareTestOutcome(status = status, checkedAtWall = System.currentTimeMillis(), summary = summary)
                )
            }
        }
    }

    fun clearTestOutcomes() {
        viewModelScope.launch { runCatching { app.settings.clearTestOutcomes() } }
    }

    fun resetMeter() {
        meterBuffer.value = emptyList()
    }

    private val _cableTest = MutableStateFlow(CableTestState())
    val cableTest = _cableTest.asStateFlow()
    private var cableTestJob: Job? = null

    fun startCableTest() {
        if (cableTestJob?.isActive == true) return
        cableTestJob = viewModelScope.launch {
            val prefs = runCatching { app.settings.flow.first() }.getOrDefault(preferences.value)
            val initial = runCatching { withContext(Dispatchers.IO) { app.source.read(prefs) } }.getOrNull()
            if (initial?.plugged != true) {
                _cableTest.value = _cableTest.value.copy(
                    running = false,
                    elapsedSec = 0,
                    message = "Plug in a charger & cable first to run the 15-second benchmark."
                )
                return@launch
            }
            val collected = mutableListOf(initial)
            val totalSec = 15
            _cableTest.value = CableTestState(
                running = true,
                elapsedSec = 0,
                totalSec = totalSec,
                livePowerW = initial.displayPowerW(prefs.dualCellBattery),
                liveSamples = 1,
                result = _cableTest.value.result,
                message = "Keep the cable steady while measuring charging power & stability…"
            )
            try {
                for (sec in 1..totalSec) {
                    val due = initial.elapsed + sec * 1000L
                    delay((due - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                    val curPrefs = prefs
                    val sample = withContext(Dispatchers.IO) { app.source.read(curPrefs) }
                    if (sample.plugged != true) {
                        _cableTest.value = CableTestState(
                            running = false,
                            elapsedSec = 0,
                            totalSec = totalSec,
                            result = _cableTest.value.result,
                            message = "Charger disconnected at ${sec}s. Reconnect to complete the 15s test."
                        )
                        return@launch
                    }
                    collected.add(sample)
                    _cableTest.value = _cableTest.value.copy(
                        running = true,
                        elapsedSec = sec,
                        livePowerW = sample.displayPowerW(curPrefs.dualCellBattery),
                        liveSamples = collected.size
                    )
                }
                val finalPrefs = prefs
                val summary = CableTestMath.summarize(collected, finalPrefs.dualCellBattery)
                if (summary != null) {
                    app.db.dao().putCableTest(CableTestRecord.from(summary, collected, finalPrefs))
                    app.db.dao().pruneCableTests()
                    _reviewTrigger.value += 1L
                }
                _cableTest.value = if (summary != null) {
                    CableTestState(
                        running = false,
                        elapsedSec = totalSec,
                        totalSec = totalSec,
                        livePowerW = summary.avgW,
                        liveSamples = summary.sampleCount,
                        result = summary,
                        message = "15s benchmark complete (${summary.sampleCount} readings)."
                    )
                } else {
                    CableTestState(
                        running = false,
                        elapsedSec = 0,
                        totalSec = totalSec,
                        message = "Insufficient stable sensor coverage. Test while actively charging, below the charge limit, and check current calibration."
                    )
                }
            } catch (e: CancellationException) {
                _cableTest.value = _cableTest.value.copy(
                    running = false,
                    elapsedSec = 0,
                    message = "15s cable test stopped."
                )
                throw e
            } catch (e: Exception) {
                _cableTest.value = CableTestState(message = "Test could not complete: ${e.javaClass.simpleName}. Try again after checking the sensor settings.")
            }
        }
    }

    fun cancelCableTest() {
        cableTestJob?.cancel()
    }
    val samples = app.db.dao().samples().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    internal val overnightReport = flow<NightReport?> {
        while (true) {
            val window = EverydayBatteryMath.lastNight(System.currentTimeMillis())
            val records = withContext(Dispatchers.IO) { app.db.dao().nightSamples(window.start - 120_000, window.end + 120_000) }
            emit(withContext(Dispatchers.Default) { EverydayBatteryMath.night(records, window) })
            delay(60_000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val dischargeHistory = app.db.dao().dischargeHistory().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sessions = app.db.dao().sessions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val days = app.db.dao().days().map<List<Daily>, List<Daily>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val cableHistory = app.db.dao().cableTests().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val profiles = app.db.dao().profiles().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val attributed = app.db.dao().attributed().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val dischargeCycle = app.db.dao().dischargeCycle().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _hardware = MutableStateFlow<HardwareSnapshot?>(null)
    internal val hardware = _hardware.asStateFlow()
    private var hardwareJob: Job? = null
    fun refreshHardware() {
        if (hardwareJob?.isActive == true) return
        hardwareJob = viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { DeviceInspector.inspect(app) } }
                .onSuccess { _hardware.value = it }
        }
    }

    fun resetDischargeCycle() {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { app.recorder.resetDischargeCycle(readings.value) } }
        }
    }

    private val _export = MutableStateFlow(ExportUi())
    val export = _export.asStateFlow()
    private var exportJob: Job? = null
    fun export(uri: Uri, options: ExportOptions) {
        if (exportJob?.isActive == true) return
        _export.value = ExportUi(running = true, message = "Preparing export…")
        exportJob = viewModelScope.launch {
            try {
                val result = HistoryExporter(app, app.db).export(uri, options) {
                    _export.value = ExportUi(running = true, message = it)
                }
                _export.value = ExportUi(running = false, message = "Saved ${result.rows} rows (${result.bytes} bytes).")
            } catch (e: CancellationException) {
                _export.value = ExportUi(running = false, message = "Export cancelled.")
                throw e
            } catch (e: Exception) {
                _export.value = ExportUi(running = false, message = "Export failed: ${e.message ?: e.javaClass.simpleName}.")
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
    }

    private val _pendingRestore = MutableStateFlow<PendingRestore?>(null)
    val pendingRestore = _pendingRestore.asStateFlow()

    fun previewImport(uri: Uri) {
        if (exportJob?.isActive == true || monitoring.value) return
        _export.value = ExportUi(running = true, message = "Checking backup…")
        exportJob = viewModelScope.launch {
            runCatching { HistoryImporter(app, app.db).preview(uri) }
                .onSuccess { _pendingRestore.value = PendingRestore(uri, it); _export.value = ExportUi() }
                .onFailure { _export.value = ExportUi(message = "Cannot read backup: ${it.message}") }
        }
    }

    fun dismissRestore() { _pendingRestore.value = null }
    fun confirmRestore(settings: Boolean) {
        val pending = _pendingRestore.value ?: return
        _pendingRestore.value = null
        importBackup(pending.uri, settings, pending.preview.digest)
    }

    fun importBackup(uri: Uri, restoreSettings: Boolean = false, expectedDigest: String? = null) {
        if (exportJob?.isActive == true || monitoring.value) return
        _export.value = ExportUi(running = true, message = "Restoring JSON backup…")
        exportJob = viewModelScope.launch {
            try {
                val r = HistoryImporter(app, app.db).import(uri, restoreSettings, expectedDigest)
                _export.value = ExportUi(
                    running = false,
                    message = if (r.warning != null) { r.warning } else if (r.totalAdded == 0 && !r.settingsRestored) {
                        "Backup checked: all records were already present."
                    } else {
                        "Restored ${r.sessionsAdded} sessions, ${r.daysAdded} days, ${r.samplesAdded} samples, ${r.profilesAdded} setups, ${r.cableTestsAdded} tests, ${r.dischargePeriodsAdded} battery-use periods${if (r.settingsRestored) " and settings" else ""}."
                    }
                )
            } catch (e: CancellationException) {
                _export.value = ExportUi(running = false, message = "Restore cancelled.")
                throw e
            } catch (e: Exception) {
                _export.value = ExportUi(running = false, message = "Restore failed: ${e.message ?: e.javaClass.simpleName}.")
            }
        }
    }

    fun clearHistory() {
        if (monitoring.value || exportJob?.isActive == true) return
        viewModelScope.launch {
            runCatching { app.recorder.clearHistory() }
                .onSuccess { _export.value = ExportUi(message = "Local battery history cleared.") }
                .onFailure { _export.value = ExportUi(message = "Failed to clear history: ${it.message ?: it.javaClass.simpleName}") }
        }
    }

    private val chosenSession = MutableStateFlow<Long?>(null)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val detailSamples = chosenSession.flatMapLatest { id ->
        if (id == null) flowOf(SessionDetail(null, null))
        else app.db.dao().sessionSamples(id).map { SessionDetail(id, it) }.onStart { emit(SessionDetail(id, null)) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SessionDetail(null, null))

    fun choose(id: Long?) {
        chosenSession.value = id
    }

    fun addProfile(charger: String, cable: String) {
        viewModelScope.launch {
            if (charger.isNotBlank()) {
                runCatching {
                    app.db.dao().addProfile(ChargerProfile(charger = charger.trim().take(80), cable = cable.trim().take(80)))
                }
            }
        }
    }

    fun saveTestedProfile(charger: String, cable: String) {
        val result = _cableTest.value.result ?: return
        _cableTest.value = _cableTest.value.copy(message = "Saving setup…")
        viewModelScope.launch {
            runCatching {
                app.db.withTransaction {
                    app.db.dao().addProfile(ChargerProfile(charger = charger.trim().take(80), cable = cable.trim().take(80)))
                    app.db.dao().nameCableTest(result.completedAtWall, charger.trim().take(80), cable.trim().take(80))
                }
            }.onSuccess {
                if (_cableTest.value.result?.completedAtWall == result.completedAtWall)
                    _cableTest.value = _cableTest.value.copy(message = "Saved setup and test result for $charger.")
            }.onFailure {
                _cableTest.value = _cableTest.value.copy(message = "Setup could not be saved. Please try again.")
            }
        }
    }

    fun deleteCableTest(wall: Long) {
        viewModelScope.launch { app.db.dao().deleteCableTest(wall) }
    }

    fun deleteProfile(profileId: Long) {
        viewModelScope.launch {
            runCatching { app.recorder.deleteProfile(profileId) }
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            if (chosenSession.value == sessionId) chosenSession.value = null
            runCatching { app.recorder.deleteSession(sessionId) }
        }
    }

    fun attribute(id: Long, profile: Long?) {
        viewModelScope.launch { runCatching { app.db.dao().attribute(id, profile) } }
    }

    val monitoring = app.monitoring.asStateFlow()
    val error = app.serviceError.asStateFlow()
    val activeAlarm = app.activeAlarm.asStateFlow()

    fun stopActiveAlarm() {
        AlertNotifier.stopAlarm(app)
    }

    fun applyCurrentCalibration(unitMode: String, invertSign: Boolean) {
        val updated = preferences.value.copy(currentUnitMode = unitMode, invertCurrentSign = invertSign)
        meterBuffer.value = emptyList()
        cancelCableTest()
        viewModelScope.launch {
            // Do not integrate values with different unit/sign calibration into one session.
            app.recorder.stop()
            app.settings.save(updated)
            WidgetData.publishAll(app, null, updated, monitoring.value)
        }
    }

    fun testChargeAlarm(vibrate: Boolean, fadeIn: Boolean = false, soundUri: String? = null) {
        if (app.activeAlarm.value != null) return
        app.alarmPlayer.playPreview(
            vibrate = vibrate,
            fadeIn = fadeIn,
            soundUri = soundUri,
            durationMs = 3_000L
        )
    }

    private val _selectedRange = MutableStateFlow(100 to 90)
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private val debouncedRange = _selectedRange.debounce(250).distinctUntilChanged()
    private val _usageAccessGranted = MutableStateFlow(AppUsageInspector.hasUsageAccess(app))
    private val _rangeReport = MutableStateFlow(
        BatteryRangeReport(
            fromPct = 100,
            toPct = 90,
            direction = RangeDirection.DISCHARGE,
            usageAccessGranted = _usageAccessGranted.value
        )
    )
    val rangeReport = _rangeReport.asStateFlow()
    private var rangeAppJob: Job? = null

    fun refreshUsageAccess() {
        _usageAccessGranted.value = AppUsageInspector.hasUsageAccess(app)
    }

    fun updateRangeSelection(fromPct: Int, toPct: Int) {
        val f = fromPct.coerceIn(1, 100)
        val t = toPct.coerceIn(1, 100)
        if (f == t) return
        _selectedRange.value = f to t
    }

    fun swapRangeSelection() {
        val (f, t) = _selectedRange.value
        if (f != t) _selectedRange.value = t to f
    }

    init {
        viewModelScope.launch {
            try {
                app.recorder.reconcile { app.monitoring.value }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                app.serviceError.value = "History recovery failed: ${e.javaClass.simpleName}"
            }
        }
        viewModelScope.launch {
            var cacheKey: Pair<Long?, Long>? = null
            var cachedSamples = emptyList<Sample>()
            combine(
                debouncedRange,
                samples,
                sessions,
                days,
                dischargeCycle,
                preferences,
                _usageAccessGranted
            ) { arr ->
                @Suppress("UNCHECKED_CAST")
                val range = arr[0] as Pair<Int, Int>
                @Suppress("UNCHECKED_CAST")
                val sampleList = arr[1] as List<Sample>
                @Suppress("UNCHECKED_CAST")
                val sessionList = arr[2] as List<Session>
                @Suppress("UNCHECKED_CAST")
                val dayList = arr[3] as List<Daily>?
                val cycle = arr[4] as DischargeCycle?
                val prefs = arr[5] as Preferences
                val hasUsage = arr[6] as Boolean
                RangeInputSnapshot(range.first, range.second, sampleList, sessionList, dayList, cycle, prefs, hasUsage)
            }.collectLatest { snap ->
                val key = snap.samples.firstOrNull()?.id to (System.currentTimeMillis() / 3_600_000L)
                if (cacheKey != key) {
                    cachedSamples = withContext(Dispatchers.IO) {
                        val sinceWall = System.currentTimeMillis() - 14L * 86_400_000L
                        runCatching { app.db.dao().rangeSamplesSince(sinceWall) }.getOrDefault(snap.samples)
                    }
                    cacheKey = key
                }
                val rangeWindowSamples = cachedSamples
                val direction = if (snap.fromPct > snap.toPct) RangeDirection.DISCHARGE else RangeDirection.CHARGE
                val span = BatteryRangeAnalyzer.recordedLevelSpan(rangeWindowSamples)
                val match = withContext(Dispatchers.Default) {
                    BatteryRangeAnalyzer.findLatestMatch(rangeWindowSamples, snap.fromPct, snap.toPct, snap.prefs.dualCellBattery)
                }
                val projection = if (match == null) {
                    BatteryRangeAnalyzer.projectDurationMs(
                        fromPct = snap.fromPct,
                        toPct = snap.toPct,
                        reading = readings.value,
                        sessions = snap.sessions,
                        days = snap.days,
                        dischargeCycle = snap.cycle,
                        preferences = snap.prefs
                    )
                } else null

                val baseReport = BatteryRangeReport(
                    fromPct = snap.fromPct,
                    toPct = snap.toPct,
                    direction = direction,
                    match = match,
                    projectedDurationMs = projection?.first,
                    projectionSource = projection?.second,
                    recordedMinLevel = span?.first,
                    recordedMaxLevel = span?.second,
                    appUsages = emptyList(),
                    usageAccessGranted = snap.hasUsage,
                    loadingApps = match != null && snap.hasUsage
                )
                _rangeReport.value = baseReport

                rangeAppJob?.cancel()
                if (match != null && snap.hasUsage) {
                    rangeAppJob = viewModelScope.launch {
                        val apps = runCatching {
                            withContext(Dispatchers.IO) {
                                val raw = AppUsageInspector.foregroundDurationsMs(app, match.startWall, match.endWall)
                                AppRangeAttributionMath.attribute(
                                    foregroundByPackage = raw,
                                    labelResolver = { pkg -> AppUsageInspector.resolveAppLabel(app, pkg) },
                                    match = match
                                )
                            }
                        }.getOrDefault(emptyList())
                        _rangeReport.value = baseReport.copy(appUsages = apps, loadingApps = false)
                    }
                }
            }
        }
    }

    fun save(p: Preferences) {
        viewModelScope.launch {
            runCatching { app.settings.save(p) }
            AlertNotifier.reconcile(app, p, readings.value)
            runCatching { WidgetData.publishAll(app, readings.value, p, monitoring.value) }
        }
    }

    fun toggle() {
        try {
            val intent = Intent(app, MonitorService::class.java)
            if (monitoring.value) app.startService(intent.setAction("STOP"))
            else ContextCompat.startForegroundService(app, intent)
        } catch (e: Exception) {
            app.serviceError.value = "Unable to change recording: ${e.javaClass.simpleName}"
        }
    }
}

private data class RangeInputSnapshot(
    val fromPct: Int,
    val toPct: Int,
    val samples: List<Sample>,
    val sessions: List<Session>,
    val days: List<Daily>?,
    val cycle: DischargeCycle?,
    val prefs: Preferences,
    val hasUsage: Boolean
)

data class SessionDetail(val id: Long?, val samples: List<Sample>?)
data class ExportUi(val running: Boolean = false, val message: String? = null)
