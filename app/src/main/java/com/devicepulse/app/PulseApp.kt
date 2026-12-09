package com.devicepulse.app

import android.app.Application
import androidx.room.Room
import kotlinx.coroutines.flow.MutableStateFlow

class PulseApp : Application() {
    val db by lazy { Room.databaseBuilder(this, PulseDb::class.java, "pulse.db").build() }
    val settings by lazy { SettingsStore(this) }
    val source by lazy { BatterySource(this) }
    val recorder by lazy { Recorder(db) }
    val monitoring = MutableStateFlow(false)
    val serviceError = MutableStateFlow<String?>(null)
    val activeAlarm = MutableStateFlow<ActiveAlarm?>(null)
    val alarmPlayer by lazy { ChargeAlarmPlayer(this) }
    val alertGate = AlertGate()
}
