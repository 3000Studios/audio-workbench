package com.studios3000.audioworkbench.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.data.RescueParams
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.theme.AwCyberGreen
import com.studios3000.audioworkbench.ui.theme.AwElectricBlue
import com.studios3000.audioworkbench.ui.theme.AwHotMagenta
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwPlasmaCyan

/**
 * AI Vocal Rescue: the backend analyses the selected Master, detects how
 * far the vocal is buried (including under low-frequency masking), and
 * returns a full parameter set. Every slider below is POPULATED BY THAT
 * ANALYSIS — the user then fine-tunes and renders. The rescued version
 * plays back with a live, word-by-word highlighted transcript.
 */
@Composable
fun RescueScreen(vm: AppViewModel) {
    val state = vm.rescueState
    val params = vm.rescueParams

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("AI Vocal Rescue")
            Text(
                "Finds vocals buried under rumble, noise or a loud bed, isolates and " +
                    "amplifies them, and transcribes the result — all on the local backend. " +
                    "The AI sets every control below from its analysis; adjust anything before rendering.",
                color = AwMuted, fontSize = 14.sp
            )
        }
        item {
            val rec = vm.selectedRecording
            AwCard {
                Column {
                    Text(
                        if (rec != null) "Recording: ${rec.displayName}" else "No recording selected — import one in Library first.",
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = { vm.analyzeRescue() },
                        enabled = rec != null && !vm.rescueBusy,
                        modifier = Modifier.fillMaxWidth().height(56.dp).padding(top = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AwElectricBlue)
                    ) {
                        Text(
                            if (vm.rescueBusy && state.status == "idle") "ANALYSING…" else "1 · ANALYSE & AUTO-SET CONTROLS",
                            fontWeight = FontWeight.Bold
                        )
                    }
                    vm.rescueError?.let { Text(it, color = AwHotMagenta, modifier = Modifier.padding(top = 6.dp)) }
                }
            }
        }

        if (state.analysis.isNotEmpty()) {
            item {
                AwCard {
                    Column {
                        SectionTitle("What the AI found")
                        state.analysis["vocal_buried_by_db"]?.let {
                            Text("Vocal buried by ≈ ${fmt(it)} dB", color = AwPlasmaCyan, fontWeight = FontWeight.Bold)
                        }
                        state.analysis["subsonic_share"]?.let {
                            Text("Low-frequency masking (subsonic share): ${fmt(it * 100)}%", color = AwMuted)
                        }
                        state.analysis["vocal_snr_db_est"]?.let {
                            Text("Estimated vocal SNR: ${fmt(it)} dB", color = AwMuted)
                        }
                        state.analysis["rms_dbfs"]?.let {
                            Text("Overall level: ${fmt(it)} dBFS RMS · peak ${fmt(state.analysis["peak_dbfs"] ?: 0.0)} dBFS", color = AwMuted)
                        }
                        state.analysis["noise_floor_dbfs"]?.let {
                            Text("Noise floor: ${fmt(it)} dBFS", color = AwMuted)
                        }
                    }
                }
            }
        }

        if (params != null) {
            item {
                AwCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SectionTitle("AI fine-tuning — adjust freely")
                        RescueSlider("Make-up gain (dB)", params.gainDb, 0f..36f, "%.1f dB") {
                            vm.rescueParams = params.copy(gainDb = it)
                        }
                        RescueSlider("High-pass (Hz)", params.hpFreqHz.toFloat(), 40f..300f, "%.0f Hz") {
                            vm.rescueParams = params.copy(hpFreqHz = it.toInt())
                        }
                        RescueSlider("Noise reduction (dB)", params.denoiseDb, 0f..24f, "%.1f dB") {
                            vm.rescueParams = params.copy(denoiseDb = it)
                        }
                        RescueSlider("Gate threshold (dB)", params.gateThresholdDb, -60f..-5f, "%.1f dB") {
                            vm.rescueParams = params.copy(gateThresholdDb = it)
                        }
                        RescueSlider("Compressor ratio", params.compRatio, 1f..8f, "%.1f : 1") {
                            vm.rescueParams = params.copy(compRatio = it)
                        }
                        RescueSlider("Compressor threshold (dB)", params.compThresholdDb, -40f..-10f, "%.1f dB") {
                            vm.rescueParams = params.copy(compThresholdDb = it)
                        }
                    }
                }
            }
            item {
                AwCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SectionTitle("Rescue EQ (AI-set per band)")
                        params.bandFreqsHz.forEachIndexed { i, freq ->
                            RescueSlider("${freq} Hz (dB)", params.bandGainsDb.getOrElse(i) { 0f }, -12f..12f, "%+.1f dB") {
                                vm.rescueParams = params.withBand(i, it)
                            }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = { vm.renderRescue() },
                    enabled = !vm.rescueBusy,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AwHotMagenta)
                ) {
                    Text(
                        when {
                            vm.rescueBusy -> "RESCUING… (${state.status})"
                            state.status == "done" -> "2 · RE-RENDER WITH MY SETTINGS"
                            else -> "2 · RESCUE IT"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (state.status == "done") {
            item {
                AwCard {
                    Column {
                        SectionTitle("Result — measured, not promised")
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("RMS: ${fmt(state.before["rms_dbfs"] ?: 0.0)} → ${fmt(state.after["rms_dbfs"] ?: 0.0)} dBFS", color = AwCyberGreen)
                            Text("Vocal SNR: ${fmt(state.before["vocal_snr_db_est"] ?: 0.0)} → ${fmt(state.after["vocal_snr_db_est"] ?: 0.0)} dB", color = AwCyberGreen)
                        }
                        Button(
                            onClick = { vm.playRescued() },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AwElectricBlue)
                        ) { Text(if (vm.isPlaying && vm.activeVersion == "rescue") "❚❚ Playing rescued vocal" else "▶ Play rescued vocal") }
                        Text(
                            "Also available in Compare as the “AI Vocal Rescue” version, with spectrogram.",
                            color = AwMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }
            item {
                AwCard {
                    Column {
                        SectionTitle("Live transcript — rescued vocal")
                        when {
                            state.words.isNotEmpty() -> LiveTranscript(vm)
                            state.transcriptStatus == "unavailable" ->
                                Text("Transcription engine unavailable on the backend — the rescued audio above is complete.", color = AwMuted)
                            else -> Text("Transcript ${state.transcriptStatus ?: "pending"}…", color = AwMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTranscript(vm: AppViewModel) {
    val words = vm.rescueState.words
    val nowSec = vm.positionMs / 1000.0
    val playingRescue = vm.activeVersion == "rescue"
    val text = buildAnnotatedString {
        words.forEach { w ->
            val active = playingRescue && nowSec >= w.startSec && nowSec <= w.endSec + 0.15
            if (active) {
                withStyle(SpanStyle(color = AwHotMagenta, fontWeight = FontWeight.Black)) {
                    append(w.text)
                }
            } else {
                append(w.text)
            }
            append(" ")
        }
    }
    Text(text, fontSize = 17.sp, lineHeight = 24.sp)
    Text(
        "Words light up as the rescued audio plays. Tap Play above, or scrub in Compare.",
        color = AwMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
    )
}

@Composable
private fun RescueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: String,
    onChange: (Float) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 14.sp)
        Text(String.format(format, value), color = AwPlasmaCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
    Slider(
        value = value,
        onValueChange = onChange,
        valueRange = range,
        modifier = Modifier.fillMaxWidth().height(40.dp)
    )
}

private fun fmt(v: Double): String = String.format("%.1f", v)
