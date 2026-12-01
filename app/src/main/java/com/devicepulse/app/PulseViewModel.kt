package com.devicepulse.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
            val value = try {
                withContext(Dispatchers.IO) { app.source.read() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (value != null) {
                val prev = meterBuffer.value
                val samePlug = prev.lastOrNull()?.plugged == value.plugged
                meterBuffer.value = (if (samePlug) prev else emptyList()).plus(value).takeLast(15)
            }
            emit(value)
            delay(2000)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), null)

    val preferences = app.settings.flow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Preferences())
    val liveMeter = combine(meterBuffer, preferences) { list, p ->
        LiveMeterMath.summarize(list, p.dualCellBattery)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun resetMeter() {
        meterBuffer.value = emptyList()
    }
    val samples = app.db.dao().samples().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val sessions = app.db.dao().sessions().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val gaps = app.db.dao().gaps().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val days = app.db.dao().days().map<List<Daily>, List<Daily>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val profiles = app.db.dao().profiles().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val attributed = app.db.dao().attributed().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val dischargeCycle = app.db.dao().dischargeCycle().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _hardware = MutableStateFlow<HardwareSnapshot?>(null)
    internal val hardware = _hardware.asStateFlow()
    private var hardwareJob: Job? = null
    fun refreshHardware() {
        if (hardwareJob?.isActive == true) return
        hardwareJob = viewModelScope.launch {
            _hardware.value = withContext(Dispatchers.IO) { DeviceInspector.inspect(app) }
        }
    }

    fun resetDischargeCycle() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.recorder.resetDischargeCycle(readings.value) }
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

    fun importBackup(uri: Uri) {
        if (exportJob?.isActive == true) return
        _export.value = ExportUi(running = true, message = "Restoring JSON backup…")
        exportJob = viewModelScope.launch {
            try {
                val r = HistoryImporter(app, app.db).import(uri)
                _export.value = ExportUi(
                    running = false,
                    message = if (r.totalAdded == 0) {
                        "Backup checked: all records were already present."
                    } else {
                        "Restored ${r.sessionsAdded} sessions, ${r.daysAdded} days, ${r.samplesAdded} samples, ${r.profilesAdded} charger setups."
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
                app.db.dao().addProfile(ChargerProfile(charger = charger.trim().take(80), cable = cable.trim().take(80)))
            }
        }
    }

    fun deleteProfile(profileId: Long) {
        viewModelScope.launch {
            app.recorder.deleteProfile(profileId)
        }
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            if (chosenSession.value == sessionId) chosenSession.value = null
            app.recorder.deleteSession(sessionId)
        }
    }

    fun attribute(id: Long, profile: Long?) {
        viewModelScope.launch { app.db.dao().attribute(id, profile) }
    }

    val monitoring = app.monitoring.asStateFlow()
    val error = app.serviceError.asStateFlow()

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
    }

    fun save(p: Preferences) {
        viewModelScope.launch {
            app.settings.save(p)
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

data class SessionDetail(val id: Long?, val samples: List<Sample>?)
data class ExportUi(val running: Boolean = false, val message: String? = null)
