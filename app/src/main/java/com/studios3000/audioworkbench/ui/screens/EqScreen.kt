package com.studios3000.audioworkbench.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.audio.EqChain
import com.studios3000.audioworkbench.data.EqParams
import com.studios3000.audioworkbench.data.EqPresets
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.theme.AwBorder
import com.studios3000.audioworkbench.ui.theme.AwCyberGreen
import com.studios3000.audioworkbench.ui.theme.AwHotMagenta
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwPanelRaised
import com.studios3000.audioworkbench.ui.theme.AwPlasmaCyan
import kotlin.math.log10
import kotlin.math.pow

private const val CURVE_SAMPLE_RATE = 48000
private const val GRAPH_MAX_DB = 16f
private const val MIN_FREQ = 20.0
private const val MAX_FREQ = 20000.0

/**
 * EQ: a touch equalizer (drag the band points on the real response curve),
 * per-band sliders, preamp, high-pass and low-pass filters, factory presets
 * and user-savable custom presets. Every change is applied live to the
 * playback chain and persisted.
 */
@Composable
fun EqScreen(vm: AppViewModel) {
    val params = vm.eqParams
    var showSaveDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionTitle("Equalizer")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.updateEq(EqParams(enabled = params.enabled)) }) {
                        Text("Reset", color = AwHotMagenta)
                    }
                    Text(if (params.enabled) "ON" else "OFF", color = AwMuted, fontSize = 12.sp)
                    Switch(
                        checked = params.enabled,
                        onCheckedChange = { vm.updateEq(params.copy(enabled = it)) }
                    )
                }
            }
        }
        item {
            Text(
                "Drag the points on the curve to shape the sound. Everything you " +
                    "hear in Compare plays through this chain.",
                color = AwMuted, fontSize = 12.sp
            )
        }
        item {
            AwCard {
                Column {
                    EqCurve(params) { index, gainDb ->
                        vm.updateEq(params.withBandGain(index, gainDb))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        EqParams.BAND_LABELS.forEach { label ->
                            Text(label, color = AwMuted, fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        item { SectionTitle("Preamp") }
        item {
            AwCard {
                GainSliderRow(
                    label = "Preamp",
                    value = params.preampDb,
                    onChange = { vm.updateEq(params.copy(preampDb = it)) }
                )
            }
        }

        item { SectionTitle("Bands") }
        items(EqParams.BAND_COUNT) { index ->
            AwCard {
                GainSliderRow(
                    label = "${EqParams.BAND_LABELS[index]} Hz",
                    value = params.bandGainsDb[index],
                    onChange = { vm.updateEq(params.withBandGain(index, it)) }
                )
            }
        }

        item { SectionTitle("High-pass filter") }
        item {
            AwCard {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("High-pass", fontWeight = FontWeight.Bold)
                        Switch(
                            checked = params.hpEnabled,
                            onCheckedChange = { vm.updateEq(params.copy(hpEnabled = it)) }
                        )
                    }
                    Text(
                        "Cutoff ${formatHz(params.hpFreqHz)} — removes rumble, mic handling noise and room boom below it.",
                        color = AwMuted, fontSize = 12.sp
                    )
                    LogFreqSlider(
                        freqHz = params.hpFreqHz,
                        minHz = 20f, maxHz = 1000f,
                        enabled = params.hpEnabled,
                        onChange = { vm.updateEq(params.copy(hpFreqHz = it)) }
                    )
                    SlopeChips(
                        slopeDb = params.hpSlopeDb,
                        onChange = { vm.updateEq(params.copy(hpSlopeDb = it)) }
                    )
                }
            }
        }

        item { SectionTitle("Low-pass filter") }
        item {
            AwCard {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Low-pass", fontWeight = FontWeight.Bold)
                        Switch(
                            checked = params.lpEnabled,
                            onCheckedChange = { vm.updateEq(params.copy(lpEnabled = it)) }
                        )
                    }
                    Text(
                        "Cutoff ${formatHz(params.lpFreqHz)} — tames hiss and harsh top end above it.",
                        color = AwMuted, fontSize = 12.sp
                    )
                    LogFreqSlider(
                        freqHz = params.lpFreqHz,
                        minHz = 500f, maxHz = 20000f,
                        enabled = params.lpEnabled,
                        onChange = { vm.updateEq(params.copy(lpFreqHz = it)) }
                    )
                    SlopeChips(
                        slopeDb = params.lpSlopeDb,
                        onChange = { vm.updateEq(params.copy(lpSlopeDb = it)) }
                    )
                }
            }
        }

        item { SectionTitle("Presets") }
        item {
            AwCard {
                Column {
                    Text("Factory", fontWeight = FontWeight.Bold, color = AwPlasmaCyan)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EqPresets.FACTORY.forEach { preset ->
                            FilterChip(
                                selected = false,
                                onClick = { vm.applyEqPreset(preset.params) },
                                label = { Text(preset.name) }
                            )
                        }
                    }
                    Text("My presets", fontWeight = FontWeight.Bold, color = AwPlasmaCyan)
                    if (vm.userPresets.isEmpty()) {
                        Text(
                            "None yet — dial in a sound and save it.",
                            color = AwMuted, fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    } else {
                        vm.userPresets.forEach { preset ->
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { vm.applyEqPreset(preset.params) }) {
                                    Text(preset.name, color = AwCyberGreen)
                                }
                                IconButton(onClick = { vm.deleteUserPreset(preset.name) }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Delete preset ${preset.name}",
                                        tint = AwHotMagenta
                                    )
                                }
                            }
                        }
                    }
                    Button(
                        onClick = { showSaveDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = AwPanelRaised),
                        modifier = Modifier.padding(top = 8.dp)
                    ) { Text("Save current as preset") }
                }
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save preset") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Preset name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (name.isNotBlank()) {
                            vm.saveUserPreset(name.trim())
                            showSaveDialog = false
                        }
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }
}

/**
 * The touch surface: draws the chain's true frequency response (computed
 * from the same biquad math the audio processor runs) plus one draggable
 * handle per band. A drag grabs the nearest band and moves its gain.
 */
@Composable
private fun EqCurve(params: EqParams, onBandDragged: (Int, Float) -> Unit) {
    var dragBand by remember { mutableStateOf(-1) }
    var dragStartGain by remember { mutableStateOf(0f) }
    var dragTotalDy by remember { mutableStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AwPanelRaised)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            if (w > 0f) {
                                val freq = xToFreq(offset.x.toDouble(), w.toDouble())
                                dragBand = nearestBand(freq)
                                dragStartGain = params.bandGainsDb.getOrElse(dragBand) { 0f }
                                dragTotalDy = 0f
                                val gain = yToGain(offset.y.toDouble(), h.toDouble())
                                if (dragBand >= 0) onBandDragged(dragBand, gain)
                            }
                        },
                        onDrag = { _, dragAmount ->
                            val h = size.height.toFloat()
                            if (dragBand >= 0 && h > 0f) {
                                dragTotalDy += dragAmount.y
                                val gain = dragStartGain -
                                    (dragTotalDy / (h / 2f) * EqParams.MAX_GAIN_DB)
                                onBandDragged(dragBand, gain.coerceIn(-EqParams.MAX_GAIN_DB, EqParams.MAX_GAIN_DB))
                            }
                        },
                        onDragEnd = { dragBand = -1 },
                        onDragCancel = { dragBand = -1 }
                    )
                }
        ) {
            val w = size.width.toDouble()
            val h = size.height.toDouble()
            if (w <= 0.0 || h <= 0.0) return@Canvas

            // Grid: 0 dB centre line plus +/-7.5 dB guides, band frequency ticks.
            val zeroY = (h / 2).toFloat()
            drawLine(AwBorder, Offset(0f, zeroY), Offset(w.toFloat(), zeroY), strokeWidth = 1.5f)
            listOf(-7.5f, 7.5f).forEach { db ->
                val y = gainToY(db.toDouble(), h).toFloat()
                drawLine(AwBorder.copy(alpha = 0.5f), Offset(0f, y), Offset(w.toFloat(), y), strokeWidth = 1f)
            }
            EqParams.BAND_FREQUENCIES_HZ.forEach { freq ->
                val x = freqToX(freq.toDouble(), w).toFloat()
                drawLine(AwBorder.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, h.toFloat()), strokeWidth = 1f)
            }

            // Filter cutoff markers.
            if (params.enabled && params.hpEnabled) {
                val x = freqToX(params.hpFreqHz.toDouble(), w).toFloat()
                drawLine(AwHotMagenta, Offset(x, 0f), Offset(x, h.toFloat()), strokeWidth = 2f)
            }
            if (params.enabled && params.lpEnabled) {
                val x = freqToX(params.lpFreqHz.toDouble(), w).toFloat()
                drawLine(AwHotMagenta, Offset(x, 0f), Offset(x, h.toFloat()), strokeWidth = 2f)
            }

            // The real combined response.
            val path = Path()
            val steps = 160
            for (i in 0..steps) {
                val x = w * i / steps
                val freq = xToFreq(x, w)
                val db = EqChain.responseDb(params, CURVE_SAMPLE_RATE, freq)
                    .coerceIn(-GRAPH_MAX_DB.toDouble(), GRAPH_MAX_DB.toDouble())
                val y = gainToY(db, h)
                if (i == 0) path.moveTo(x.toFloat(), y.toFloat())
                else path.lineTo(x.toFloat(), y.toFloat())
            }
            drawPath(
                path,
                color = if (params.enabled) AwPlasmaCyan else AwMuted,
                style = Stroke(width = 3f)
            )

            // Draggable band handles.
            EqParams.BAND_FREQUENCIES_HZ.forEachIndexed { index, freq ->
                val gain = params.bandGainsDb.getOrElse(index) { 0f }
                val center = Offset(
                    freqToX(freq.toDouble(), w).toFloat(),
                    gainToY(gain.toDouble(), h).toFloat()
                )
                val active = index == dragBand
                drawCircle(
                    color = if (params.enabled) AwCyberGreen else AwMuted,
                    radius = if (active) 13f else 10f,
                    center = center
                )
                drawCircle(
                    color = Color(0xFF080B16),
                    radius = if (active) 5f else 4f,
                    center = center
                )
            }
        }
    }
}

@Composable
private fun GainSliderRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, fontWeight = FontWeight.Bold)
            Text("%+.1f dB".format(value), color = AwPlasmaCyan)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = -EqParams.MAX_GAIN_DB..EqParams.MAX_GAIN_DB,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        )
    }
}

@Composable
private fun LogFreqSlider(
    freqHz: Float,
    minHz: Float,
    maxHz: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit
) {
    val t = (log10(freqHz.toDouble()) - log10(minHz.toDouble())) /
        (log10(maxHz.toDouble()) - log10(minHz.toDouble()))
    Slider(
        value = t.toFloat().coerceIn(0f, 1f),
        onValueChange = { newT ->
            val freq = minHz.toDouble() *
                (maxHz.toDouble() / minHz.toDouble()).pow(newT.toDouble())
            onChange(freq.toFloat().coerceIn(minHz, maxHz))
        },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(48.dp)
    )
}

@Composable
private fun SlopeChips(slopeDb: Int, onChange: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = slopeDb == 12,
            onClick = { onChange(12) },
            label = { Text("12 dB/oct") }
        )
        FilterChip(
            selected = slopeDb == 24,
            onClick = { onChange(24) },
            label = { Text("24 dB/oct") }
        )
    }
}

private fun formatHz(freqHz: Float): String = when {
    freqHz >= 1000f -> "%.1f kHz".format(freqHz / 1000f)
    else -> "${freqHz.toInt()} Hz"
}

private fun freqToX(freq: Double, width: Double): Double =
    width * (log10(freq / MIN_FREQ) / log10(MAX_FREQ / MIN_FREQ))

private fun xToFreq(x: Double, width: Double): Double =
    MIN_FREQ * (MAX_FREQ / MIN_FREQ).pow((x / width).coerceIn(0.0, 1.0))

private fun gainToY(gainDb: Double, height: Double): Double =
    height / 2.0 - (gainDb / GRAPH_MAX_DB) * (height / 2.0)

private fun yToGain(y: Double, height: Double): Float =
    ((height / 2.0 - y) / (height / 2.0) * EqParams.MAX_GAIN_DB)
        .toFloat()
        .coerceIn(-EqParams.MAX_GAIN_DB, EqParams.MAX_GAIN_DB)

private fun nearestBand(freq: Double): Int {
    var best = 0
    var bestDistance = Double.MAX_VALUE
    EqParams.BAND_FREQUENCIES_HZ.forEachIndexed { index, bandFreq ->
        val distance = kotlin.math.abs(log10(freq) - log10(bandFreq.toDouble()))
        if (distance < bestDistance) {
            bestDistance = distance
            best = index
        }
    }
    return best
}
