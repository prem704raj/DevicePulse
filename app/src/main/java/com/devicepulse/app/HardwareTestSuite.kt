package com.devicepulse.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

internal enum class ToneChannel(val label: String) {
    LEFT("Left speaker"),
    RIGHT("Right speaker"),
    BOTH("Both (Stereo)")
}

private object OfflineTonePlayer {
    suspend fun playTone(channel: ToneChannel, freqHz: Double = 523.25, durationMs: Int = 1100): Boolean =
        withContext(Dispatchers.Default) {
            val sampleRate = 44_100
            val frames = (sampleRate * durationMs) / 1000
            val samples = ShortArray(frames * 2)
            val fadeFrames = (sampleRate * 0.03).toInt().coerceAtLeast(1)
            val leftGain = if (channel == ToneChannel.RIGHT) 0.0 else 0.42
            val rightGain = if (channel == ToneChannel.LEFT) 0.0 else 0.42

            for (i in 0 until frames) {
                val env = when {
                    i < fadeFrames -> i.toDouble() / fadeFrames
                    i > frames - fadeFrames -> (frames - i).toDouble() / fadeFrames
                    else -> 1.0
                }
                val wave = sin(2.0 * PI * freqHz * i / sampleRate) * env * Short.MAX_VALUE
                samples[i * 2] = (wave * leftGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                samples[i * 2 + 1] = (wave * rightGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }

            val bytes = samples.size * 2
            val rawMinBuf = runCatching {
                AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            }.getOrDefault(bytes)
            val minBuf = rawMinBuf.coerceAtLeast(bytes)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(minBuf)
                    .build()
            }.getOrNull() ?: return@withContext false

            try {
                if (track.state != AudioTrack.STATE_INITIALIZED) return@withContext false
                track.write(samples, 0, samples.size)
                track.play()
                val start = System.currentTimeMillis()
                while (isActive && System.currentTimeMillis() - start < durationMs + 60) {
                    kotlinx.coroutines.delay(40)
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
}

private fun deviceVibrator(context: Context): Vibrator? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

private fun triggerHapticPattern(context: Context, mode: String): Boolean {
    val vibrator = deviceVibrator(context) ?: return false
    if (!vibrator.hasVibrator()) return false
    return runCatching {
        when (mode) {
            "short" -> vibrator.vibrate(VibrationEffect.createOneShot(70, VibrationEffect.DEFAULT_AMPLITUDE))
            "double" -> vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 90, 90, 90), -1))
            else -> vibrator.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        true
    }.getOrDefault(false)
}

@Composable
internal fun HardwareTestHost(
    activeTest: HardwareTestId,
    reading: Reading?,
    dualCell: Boolean,
    onComplete: (HardwareTestId, TestStatus, String) -> Unit,
    onDismiss: () -> Unit
) {
    when (activeTest) {
        HardwareTestId.TOUCHSCREEN -> TouchscreenTestOverlay(
            onResult = { status, summary -> onComplete(HardwareTestId.TOUCHSCREEN, status, summary) },
            onDismiss = onDismiss
        )
        HardwareTestId.DISPLAY -> DisplayTestOverlay(
            onResult = { status, summary -> onComplete(HardwareTestId.DISPLAY, status, summary) },
            onDismiss = onDismiss
        )
        HardwareTestId.SENSORS -> SensorLabDialog(
            onResult = { status, summary -> onComplete(HardwareTestId.SENSORS, status, summary) },
            onDismiss = onDismiss
        )
        HardwareTestId.SPEAKERS -> SpeakerTestDialog(
            onResult = { status, summary -> onComplete(HardwareTestId.SPEAKERS, status, summary) },
            onDismiss = onDismiss
        )
        HardwareTestId.VIBRATION -> VibrationTestDialog(
            onResult = { status, summary -> onComplete(HardwareTestId.VIBRATION, status, summary) },
            onDismiss = onDismiss
        )
        HardwareTestId.BUTTONS_PORT -> ButtonsAndPortTestDialog(
            reading = reading,
            dualCell = dualCell,
            onResult = { status, summary -> onComplete(HardwareTestId.BUTTONS_PORT, status, summary) },
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun TouchscreenTestOverlay(
    onResult: (TestStatus, String) -> Unit,
    onDismiss: () -> Unit
) {
    val cols = 6
    val rows = 10
    val totalCells = cols * rows
    var touched by remember { mutableStateOf(setOf<Int>()) }
    var activePointers by remember { mutableIntStateOf(0) }
    var maxPointers by remember { mutableIntStateOf(0) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true)
    ) {
        BackHandler { onDismiss() }
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Touchscreen & Multi-Touch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Drag across every tile & try 2+ fingers · ${touched.size}/$totalCells cells · Max $maxPointers touches",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = {
                        touched = emptySet()
                        maxPointers = 0
                    }) { Text("Reset") }
                }

                LinearProgressIndicator(
                    progress = { touched.size.toFloat() / totalCells },
                    modifier = Modifier.fillMaxWidth().height(6.dp)
                )

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(colors.surfaceContainerLowest, MaterialTheme.shapes.medium)
                        .onSizeChanged { canvasSize = it }
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    activePointers = pressed.size
                                    if (pressed.size > maxPointers) maxPointers = pressed.size
                                    if (canvasSize.width > 0 && canvasSize.height > 0 && pressed.isNotEmpty()) {
                                        val next = touched.toMutableSet()
                                        pressed.forEach { change ->
                                            val c = (change.position.x / canvasSize.width * cols).toInt().coerceIn(0, cols - 1)
                                            val r = (change.position.y / canvasSize.height * rows).toInt().coerceIn(0, rows - 1)
                                            next += (r * cols + c)
                                            change.consume()
                                        }
                                        if (next.size != touched.size) touched = next
                                    }
                                }
                            }
                        }
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val cw = size.width / cols
                        val ch = size.height / rows
                        for (r in 0 until rows) {
                            for (c in 0 until cols) {
                                val idx = r * cols + c
                                val topLeft = Offset(c * cw, r * ch)
                                val cellSize = Size(cw, ch)
                                if (idx in touched) {
                                    drawRect(colors.primary.copy(alpha = 0.65f), topLeft, cellSize)
                                }
                                drawRect(colors.outlineVariant, topLeft, cellSize, style = Stroke(width = 1.5f))
                            }
                        }
                    }
                    if (activePointers > 0) {
                        Surface(
                            Modifier.align(Alignment.TopCenter).padding(top = 10.dp),
                            color = colors.primaryContainer,
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(
                                "$activePointers active ${if (activePointers == 1) "finger" else "fingers"}",
                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onPrimaryContainer
                            )
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Close") }
                    OutlinedButton(
                        onClick = { onResult(TestStatus.ISSUE, "${touched.size}/$totalCells cells, max $maxPointers touches — issue reported") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("touch_issue_button")
                    ) { Text("Dead zone") }
                    Button(
                        onClick = { onResult(TestStatus.PASSED, "${touched.size}/$totalCells cells touched, max $maxPointers multi-touch") },
                        enabled = touched.size == totalCells && maxPointers >= 2,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("touch_pass_button")
                    ) { Text("Pass") }
                }
            }
        }
    }
}

@Composable
private fun DisplayTestOverlay(
    onResult: (TestStatus, String) -> Unit,
    onDismiss: () -> Unit
) {
    val swatches = remember {
        listOf(
            "Pure Red" to Color(0xFFFF0000),
            "Pure Green" to Color(0xFF00FF00),
            "Pure Blue" to Color(0xFF0000FF),
            "Pure White" to Color(0xFFFFFFFF),
            "Pure Black" to Color(0xFF000000),
            "50% Gray (Uniformity)" to Color(0xFF808080)
        )
    }
    var step by remember { mutableIntStateOf(0) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true)
    ) {
        BackHandler { onDismiss() }
        if (step < swatches.size) {
            val (name, color) = swatches[step]
            Box(
                Modifier
                    .fillMaxSize()
                    .background(color)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { step++ }
            ) {
                Surface(
                    Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 14.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "${step + 1}/${swatches.size} · $name · Tap anywhere",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                        Text(
                            "Exit",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF9BD4A6),
                            modifier = Modifier.clickable { onDismiss() }
                        )
                    }
                }
            }
        } else {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
                    PulseCard {
                        PulseSection("Display inspection complete", subtitle = "Did you spot any stuck pixels, color tint, or OLED burn-in?")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { step = 0 },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text("Replay") }
                            OutlinedButton(
                                onClick = { onResult(TestStatus.ISSUE, "Pixel defect or burn-in spotted") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("display_issue_button")
                            ) { Text("Issue") }
                            Button(
                                onClick = { onResult(TestStatus.PASSED, "6/6 color screens clean") },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("display_pass_button")
                            ) { Text("Pass") }
                        }
                    }
                }
            }
        }
    }
}

private data class SensorSpec(val type: Int, val label: String, val unit: String)

@Composable
private fun SensorLabDialog(
    onResult: (TestStatus, String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val specs = remember {
        listOf(
            SensorSpec(Sensor.TYPE_ACCELEROMETER, "Accelerometer", "m/s²"),
            SensorSpec(Sensor.TYPE_GYROSCOPE, "Gyroscope", "rad/s"),
            SensorSpec(Sensor.TYPE_MAGNETIC_FIELD, "Compass / Magnetometer", "µT"),
            SensorSpec(Sensor.TYPE_PROXIMITY, "Proximity", "cm"),
            SensorSpec(Sensor.TYPE_LIGHT, "Ambient Light", "lx"),
            SensorSpec(Sensor.TYPE_PRESSURE, "Barometer", "hPa"),
            SensorSpec(Sensor.TYPE_GRAVITY, "Gravity", "m/s²")
        )
    }
    val sensorManager = remember(context) { context.getSystemService(SensorManager::class.java) }
    val available = remember(sensorManager) {
        specs.associate { it.type to sensorManager?.getDefaultSensor(it.type) }
    }
    var liveValues by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }

    androidx.lifecycle.compose.LifecycleStartEffect(sensorManager) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val t = event.sensor.type
                val formatted = when (t) {
                    Sensor.TYPE_PROXIMITY, Sensor.TYPE_LIGHT, Sensor.TYPE_PRESSURE ->
                        String.format(Locale.getDefault(), "%.1f", event.values.firstOrNull() ?: 0f)
                    else -> event.values.take(3).joinToString(", ") {
                        String.format(Locale.getDefault(), "%.2f", it)
                    }
                }
                liveValues = liveValues + (t to formatted)
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        available.values.filterNotNull().forEach { s ->
            runCatching { sensorManager?.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI) }
        }
        onStopOrDispose {
            runCatching { sensorManager?.unregisterListener(listener) }
        }
    }

    val presentCount = available.values.count { it != null }
    val activeCount = liveValues.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Motion & Light Sensors") },
        text = {
            Column(
                Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Tilt your phone or cover the top bezel to verify live sensor output ($activeCount/$presentCount active).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                specs.forEach { spec ->
                    val sensor = available[spec.type]
                    val value = liveValues[spec.type]
                    Surface(
                        Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(spec.label, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    when {
                                        sensor == null -> "Hardware not present"
                                        value != null -> "$value ${spec.unit}"
                                        else -> "Waiting for motion/change…"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            PulseStatus(
                                label = when {
                                    sensor == null -> "N/A"
                                    value != null -> "Live"
                                    else -> "Idle"
                                },
                                highlight = value != null
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { onResult(TestStatus.ISSUE, "$activeCount/$presentCount sensors responded — issue flagged") },
                    modifier = Modifier.testTag("sensors_issue_button")
                ) { Text("Issue") }
                Button(
                    onClick = { onResult(TestStatus.PASSED, "$activeCount/$presentCount sensors produced data; user confirmed response") },
                    enabled = presentCount > 0 && activeCount == presentCount,
                    modifier = Modifier.testTag("sensors_pass_button")
                ) { Text("Pass") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun SpeakerTestDialog(
    onResult: (TestStatus, String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf<ToneChannel?>(null) }
    var playJob by remember { mutableStateOf<Job?>(null) }
    var testedChannels by remember { mutableStateOf(setOf<ToneChannel>()) }
    var audioError by remember { mutableStateOf<String?>(null) }

    fun play(channel: ToneChannel) {
        playJob?.cancel()
        playing = channel
        audioError = null
        playJob = scope.launch {
            try {
                val ok = OfflineTonePlayer.playTone(channel)
                if (ok) {
                    testedChannels = testedChannels + channel
                } else {
                    audioError = "Audio output unavailable on this device."
                }
            } finally {
                if (playing == channel) playing = null
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { playJob?.cancel() }
    }

    AlertDialog(
        onDismissRequest = {
            playJob?.cancel()
            onDismiss()
        },
        title = { Text("Stereo Speakers Test") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Plays a clean offline 523 Hz sine tone on each channel. Raise media volume slightly to verify earpiece and bottom speakers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                audioError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                ToneChannel.entries.forEach { channel ->
                    val isPlaying = playing == channel
                    OutlinedButton(
                        onClick = { play(channel) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text(
                            when {
                                isPlaying -> "Playing ${channel.label}…"
                                channel in testedChannels -> "Replay ${channel.label} ✓"
                                else -> "Play ${channel.label}"
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = {
                        playJob?.cancel()
                        onResult(TestStatus.ISSUE, "Muffled or silent speaker channel")
                    },
                    modifier = Modifier.testTag("speaker_issue_button")
                ) { Text("Issue") }
                Button(
                    onClick = {
                        playJob?.cancel()
                        onResult(TestStatus.PASSED, "User confirmed audio channels (${testedChannels.size}/3 played)")
                    },
                    enabled = testedChannels.size == ToneChannel.entries.size && playing == null,
                    modifier = Modifier.testTag("speaker_pass_button")
                ) { Text("Pass") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                playJob?.cancel()
                onDismiss()
            }) { Text("Close") }
        }
    )
}

@Composable
private fun VibrationTestDialog(
    onResult: (TestStatus, String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val hasMotor = remember(context) { deviceVibrator(context)?.hasVibrator() == true }
    var lastPattern by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vibration & Haptics") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!hasMotor) {
                    Text(
                        "Android reports no vibration motor on this device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        "Tap each pattern to confirm crisp haptic response with no rattling.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                listOf("short" to "Short tap (70 ms)", "double" to "Double pulse", "long" to "Long buzz (400 ms)").forEach { (id, label) ->
                    OutlinedButton(
                        onClick = {
                            if (triggerHapticPattern(context, id)) lastPattern = label
                        },
                        enabled = hasMotor,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(label) }
                }
                lastPattern?.let {
                    Text("Triggered: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = { onResult(TestStatus.ISSUE, if (hasMotor) "Weak or faulty vibration motor" else "No vibrator hardware") },
                    modifier = Modifier.testTag("vibration_issue_button")
                ) { Text("Issue") }
                Button(
                    onClick = { onResult(TestStatus.PASSED, "User confirmed haptic response") },
                    enabled = hasMotor && lastPattern != null,
                    modifier = Modifier.testTag("vibration_pass_button")
                ) { Text("Pass") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun ButtonsAndPortTestDialog(
    reading: Reading?,
    dualCell: Boolean,
    onResult: (TestStatus, String) -> Unit,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    var volUpSeen by remember { mutableStateOf(false) }
    var volDownSeen by remember { mutableStateOf(false) }
    val initialPlug = remember { reading?.plug }
    var portVerified by remember { mutableStateOf(reading?.plug in setOf(1, 2)) }

    LaunchedEffect(reading?.plug) {
        if (reading?.plug in setOf(1, 2)) {
            portVerified = true
        }
    }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Buttons & Charging Port") },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            when (event.key.nativeKeyCode) {
                                KeyEvent.KEYCODE_VOLUME_UP -> {
                                    volUpSeen = true
                                    true
                                }
                                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                                    volDownSeen = true
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Press Volume Up, Volume Down, and plug/unplug your charger to check button events and wired power connection changes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                CheckRow("Volume Up button", if (volUpSeen) "Detected" else "Press Vol +", volUpSeen)
                CheckRow("Volume Down button", if (volDownSeen) "Detected" else "Press Vol -", volDownSeen)
                CheckRow(
                    "Charging port / power",
                    "${plugName(reading?.plug)} · ${num(reading?.displayPowerW(dualCell), "W")}",
                    portVerified
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = {
                        onResult(
                            TestStatus.ISSUE,
                            "Vol+: ${if (volUpSeen) "OK" else "No"}, Vol-: ${if (volDownSeen) "OK" else "No"}, Port: ${plugName(reading?.plug)}"
                        )
                    },
                    modifier = Modifier.testTag("buttons_issue_button")
                ) { Text("Issue") }
                Button(
                    onClick = {
                        onResult(
                            TestStatus.PASSED,
                            "Vol+: ${if (volUpSeen) "OK" else "Skip"}, Vol-: ${if (volDownSeen) "OK" else "Skip"}, Port: ${plugName(reading?.plug)}"
                        )
                    },
                    enabled = volUpSeen && volDownSeen && portVerified,
                    modifier = Modifier.testTag("buttons_pass_button")
                ) { Text("Pass") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun CheckRow(label: String, status: String, ok: Boolean) {
    Surface(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.small
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            PulseStatus(status, ok)
        }
    }
}
