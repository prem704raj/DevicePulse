package com.devicepulse.app

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.launch

data class ActiveAlarm(
    val title: String,
    val message: String,
    val level: Int?,
    val triggeredAtWall: Long = System.currentTimeMillis(),
    val type: Alert = Alert.CHARGE
)

/**
 * Plays a continuous audible alarm tone and optional repeating vibration pattern until [stop]
 * is called (when the user taps Stop Alarm or physically unplugs the charger).
 * Supports optional gentle volume fade-in and custom user-selected system ringtone URIs.
 * Hardened against OEM audio/vibrator failures so devices without hardware speakers/motors never crash.
 */
class ChargeAlarmPlayer(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaPlayer: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var autoStopRunnable: Runnable? = null
    private var fadeInRunnable: Runnable? = null

    @Volatile
    private var playing = false
    private var generation = 0L
    private val audioScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    val isPlaying: Boolean get() = playing

    @Synchronized
    fun start(vibrate: Boolean, fadeIn: Boolean = false, soundUri: String? = null) {
        if (playing) return
        cancelTimers()
        generation++
        playing = true
        startAudioLoop(fadeIn = fadeIn, soundUri = soundUri, fadeDurationMs = 8_000L)
        if (vibrate) startVibrationLoop()
    }

    @Synchronized
    fun playPreview(
        vibrate: Boolean,
        fadeIn: Boolean = false,
        soundUri: String? = null,
        durationMs: Long = 3_000L
    ) {
        stop()
        generation++
        playing = true
        startAudioLoop(fadeIn = fadeIn, soundUri = soundUri, fadeDurationMs = durationMs)
        if (vibrate) startVibrationLoop()
        val runnable = Runnable { stop() }
        autoStopRunnable = runnable
        mainHandler.postDelayed(runnable, durationMs)
    }

    @Synchronized
    fun stop() {
        generation++
        cancelTimers()
        playing = false
        runCatching {
            mediaPlayer?.let { mp ->
                runCatching { if (mp.isPlaying) mp.stop() }
                runCatching { mp.release() }
            }
        }
        mediaPlayer = null
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator()?.cancel() }
    }

    private fun cancelTimers() {
        autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
        autoStopRunnable = null
        fadeInRunnable?.let { mainHandler.removeCallbacks(it) }
        fadeInRunnable = null
    }

    private fun resolveAlarmUri(customUri: String?): Uri? {
        val parsed = customUri?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        return parsed ?: defaultAlarmUri()
    }

    private fun defaultAlarmUri(): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    private fun startAudioLoop(fadeIn: Boolean, soundUri: String?, fadeDurationMs: Long) {
        val token = generation
        audioScope.launch {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val volume = if (fadeIn) 0.15f else 1f
            val uris = listOfNotNull(resolveAlarmUri(soundUri), defaultAlarmUri()).distinct()
            for (uri in uris) {
                val mp = MediaPlayer()
                try {
                    mp.setAudioAttributes(attrs)
                    mp.setDataSource(context, uri)
                    mp.isLooping = true
                    // Content providers and decoding may block; this runs on Dispatchers.IO.
                    mp.prepare()
                    synchronized(this@ChargeAlarmPlayer) {
                        if (!playing || generation != token) { mp.release(); return@launch }
                        mp.setVolume(volume, volume)
                        mp.start()
                        mediaPlayer = mp
                        if (fadeIn) scheduleFadeIn(fadeDurationMs)
                    }
                    return@launch
                } catch (_: Exception) { runCatching { mp.release() } }
            }
            // OEM fallback also resolves the ringtone off the UI thread.
            val rt = uris.firstNotNullOfOrNull { uri -> runCatching { RingtoneManager.getRingtone(context, uri) }.getOrNull() }
            synchronized(this@ChargeAlarmPlayer) {
                if (!playing || generation != token) { runCatching { rt?.stop() }; return@launch }
                if (rt != null) runCatching {
                    rt.audioAttributes = attrs
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) { rt.isLooping = true; rt.volume = volume }
                    runCatching { rt.play() }
                    ringtone = rt
                    if (fadeIn) scheduleFadeIn(fadeDurationMs)
                }
            }
        }
    }

    private fun scheduleFadeIn(durationMs: Long) {
        val steps = 20
        val stepDelayMs = (durationMs / steps).coerceAtLeast(100L)
        var currentStep = 0
        val ramp = object : Runnable {
            override fun run() {
                if (!playing) return
                currentStep += 1
                val fraction = (currentStep.toFloat() / steps.toFloat()).coerceIn(0f, 1f)
                val vol = (0.15f + 0.85f * fraction).coerceIn(0.15f, 1.0f)
                runCatching { mediaPlayer?.setVolume(vol, vol) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { ringtone?.volume = vol }
                }
                if (currentStep < steps && playing) {
                    mainHandler.postDelayed(this, stepDelayMs)
                }
            }
        }
        fadeInRunnable = ramp
        mainHandler.postDelayed(ramp, stepDelayMs)
    }

    private fun startVibrationLoop() {
        runCatching {
            val vib = vibrator() ?: return
            if (!vib.hasVibrator()) return
            val pattern = longArrayOf(0L, 500L, 350L, 500L, 750L)
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vib.vibrate(effect, attrs)
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(effect)
            }
        }
    }

    private fun vibrator(): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    companion object {
        fun resolveSoundTitle(context: Context, soundUri: String?, defaultLabel: String): String {
            val raw = soundUri?.takeIf { it.isNotBlank() } ?: return defaultLabel
            return runCatching {
                val uri = Uri.parse(raw)
                RingtoneManager.getRingtone(context, uri)?.getTitle(context)?.takeIf { it.isNotBlank() }
                    ?: defaultLabel
            }.getOrDefault(defaultLabel)
        }
    }
}

internal object AlarmPlaybackPolicy {
    fun shouldContinue(alarm: ActiveAlarm, p: Preferences, plugged: Boolean?, minute: Int): Boolean =
        plugged != false && p.audibleChargeAlarm &&
            !(p.quietHoursEnabled && QuietHours.isQuietMinute(minute, p.quietStartMin, p.quietEndMin)) &&
            when (alarm.type) {
                Alert.CHARGE -> p.chargeAlert
                Alert.FULL -> p.fullAlert
                else -> false
            }
}
