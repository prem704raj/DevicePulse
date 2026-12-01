package com.devicepulse.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import java.util.Locale

class PulseTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateState()
    }

    override fun onClick() {
        super.onClick()
        val app = application as? PulseApp ?: return
        val intent = Intent(this, MonitorService::class.java)
        try {
            if (app.monitoring.value) {
                startService(intent.setAction("STOP"))
            } else {
                ContextCompat.startForegroundService(this, intent)
            }
        } catch (e: Exception) {
            app.serviceError.value = "Unable to toggle recording from Quick Settings: ${e.javaClass.simpleName}"
        }
        updateState()
    }

    private fun updateState() {
        val tile = qsTile ?: return
        val app = application as? PulseApp ?: return
        val active = app.monitoring.value
        val reading = runCatching { app.source.read() }.getOrNull()
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "DevicePulse"
        if (Build.VERSION.SDK_INT >= 29) {
            val pct = reading?.level?.let { "$it%" }
            val watts = reading?.usablePowerW?.let { String.format(Locale.getDefault(), "%.1fW", it) }
            tile.subtitle = if (active) {
                listOfNotNull("Recording", pct, watts).joinToString(" · ")
            } else {
                listOfNotNull(pct, "Tap to record").joinToString(" · ")
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestRefresh(context: Context) {
            runCatching {
                requestListeningState(context, ComponentName(context, PulseTileService::class.java))
            }
        }
    }
}
