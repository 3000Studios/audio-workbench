package com.studios3000.audioworkbench.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.theme.AwCyberGreen
import com.studios3000.audioworkbench.ui.theme.AwElectricBlue
import com.studios3000.audioworkbench.ui.theme.AwHotMagenta
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwPlasmaCyan
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.random.Random

// ------------------------------------------------------------------ Tuner
// Consolidated from the 3K Audio Tuner mega-app (v13): autocorrelation
// pitch detection, note + cents readout. Runs fully on-device.

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

@Composable
fun TunerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    var running by remember { mutableStateOf(false) }
    var freq by remember { mutableFloatStateOf(0f) }
    var level by remember { mutableFloatStateOf(0f) }

    DisposableEffect(running, hasPermission) {
        if (!running || !hasPermission) return@DisposableEffect onDispose { }
        @Suppress("MissingPermission")
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC, 44100,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2
        )
        val worker = thread(start = true, isDaemon = true) {
            val buf = ShortArray(4096)
            recorder.startRecording()
            while (!Thread.currentThread().isInterrupted) {
                val n = recorder.read(buf, 0, buf.size)
                if (n <= 0) continue
                var peak = 0
                for (i in 0 until n) peak = maxOf(peak, abs(buf[i].toInt()))
                level = peak / 32768f
                freq = detectPitch(buf, n, 44100)
            }
            runCatching { recorder.stop(); recorder.release() }
        }
        onDispose { worker.interrupt() }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = onBack) { Text("← 3K Tools") }
        SectionTitle("Chromatic Tuner")
        Text("From the 3K Audio Tuner mega-app — autocorrelation pitch, on-device.", color = AwMuted)
        AwCard {
            Column {
                if (freq > 20f) {
                    val midi = 69 + 12 * log2(freq / 440f)
                    val nearest = midi.roundToInt()
                    val cents = ((midi - nearest) * 100).roundToInt()
                    val name = NOTE_NAMES[((nearest % 12) + 12) % 12] + (nearest / 12 - 1)
                    Text(name, fontSize = 64.sp, fontWeight = FontWeight.Black, color = AwPlasmaCyan)
                    Text(String.format("%.1f Hz", freq), fontSize = 20.sp)
                    Text(
                        when {
                            abs(cents) <= 5 -> "In tune ✓"
                            cents > 0 -> "$cents cents sharp"
                            else -> "$cents cents flat"
                        },
                        color = if (abs(cents) <= 5) AwCyberGreen else AwHotMagenta,
                        fontSize = 18.sp, fontWeight = FontWeight.Bold
                    )
                } else {
                    Text("—", fontSize = 64.sp, fontWeight = FontWeight.Black, color = AwMuted)
                    Text("Play a note…", color = AwMuted)
                }
                Text("Input level: ${(level * 100).roundToInt()}%", color = AwMuted, fontSize = 12.sp)
            }
        }
        if (!hasPermission) {
            Button(
                onClick = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AwElectricBlue)
            ) { Text("Allow microphone") }
        } else {
            Button(
                onClick = { running = !running },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (running) AwHotMagenta else AwElectricBlue
                )
            ) { Text(if (running) "Stop tuner" else "Start tuner") }
        }
    }
}

/** Autocorrelation pitch estimate (Hz), 0 when no clear pitch. */
private fun detectPitch(buf: ShortArray, n: Int, sampleRate: Int): Float {
    var mean = 0.0
    for (i in 0 until n) mean += buf[i]
    mean /= n
    val x = DoubleArray(n) { buf[it] - mean }
    var energy = 0.0
    for (v in x) energy += v * v
    if (energy < 1e6) return 0f
    val minLag = sampleRate / 1200
    val maxLag = sampleRate / 50
    var bestLag = -1
    var bestCorr = 0.0
    for (lag in minLag..maxLag) {
        var corr = 0.0
        for (i in 0 until n - lag) corr += x[i] * x[i + lag]
        if (corr > bestCorr) {
            bestCorr = corr
            bestLag = lag
        }
    }
    if (bestLag <= 0 || bestCorr < energy * 0.3) return 0f
    return sampleRate.toFloat() / bestLag
}

// ------------------------------------------------------------ Noise machine
// Consolidated from the 3K Audio Noise Machine space: generated white /
// pink / brown noise with level control, on-device via AudioTrack.

@Composable
fun NoiseScreen(onBack: () -> Unit) {
    var playing by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf("White") }
    var volume by remember { mutableFloatStateOf(0.5f) }
    var committedVolume by remember { mutableFloatStateOf(0.5f) }

    DisposableEffect(playing, kind, committedVolume) {
        val volume = committedVolume
        if (!playing) return@DisposableEffect onDispose { }
        val sr = 44100
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(sr)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setBufferSizeInBytes(sr)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        val worker = thread(start = true, isDaemon = true) {
            track.play()
            val buf = ShortArray(2048)
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var brown = 0.0
            while (!Thread.currentThread().isInterrupted) {
                for (i in buf.indices) {
                    val white = Random.nextDouble(-1.0, 1.0)
                    val v = when (kind) {
                        "Pink" -> {
                            b0 = 0.99765 * b0 + white * 0.0990460
                            b1 = 0.96300 * b1 + white * 0.2965164
                            b2 = 0.57000 * b2 + white * 1.0526913
                            (b0 + b1 + b2 + white * 0.1848) * 0.25
                        }
                        "Brown" -> {
                            brown = (brown + 0.02 * white) / 1.02
                            brown * 3.5
                        }
                        else -> white * 0.7
                    }
                    buf[i] = (v * volume * 32767).toInt().coerceIn(-32768, 32767).toShort()
                }
                track.write(buf, 0, buf.size)
            }
            runCatching { track.stop(); track.release() }
        }
        onDispose { worker.interrupt() }
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = onBack) { Text("← 3K Tools") }
        SectionTitle("Noise Machine")
        Text("From the 3K Audio Noise Machine — generated on-device, no files, no network.", color = AwMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("White", "Pink", "Brown").forEach { k ->
                FilterChip(selected = kind == k, onClick = { kind = k; if (playing) { playing = false } }, label = { Text(k) })
            }
        }
        AwCard {
            Column {
                Text("Level: ${(volume * 100).roundToInt()}%", fontWeight = FontWeight.Bold)
                Slider(
                    value = volume,
                    onValueChange = { volume = it },
                    onValueChangeFinished = { committedVolume = volume },
                    valueRange = 0f..1f
                )
                Text("Changing the type or level restarts the stream cleanly.", color = AwMuted, fontSize = 12.sp)
            }
        }
        Button(
            onClick = { playing = !playing },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (playing) AwHotMagenta else AwElectricBlue)
        ) { Text(if (playing) "Stop noise" else "Play noise") }
    }
}
