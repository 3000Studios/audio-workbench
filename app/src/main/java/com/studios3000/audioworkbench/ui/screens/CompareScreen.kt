package com.studios3000.audioworkbench.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.data.Engines
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.components.formatDuration
import com.studios3000.audioworkbench.ui.theme.AwHotMagenta
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwPanelRaised
import com.studios3000.audioworkbench.ui.theme.AwPlasmaCyan

/**
 * Compare: ONE ExoPlayer. Tapping a version chip swaps the media item while
 * preserving position — instant, synced A/B. Each version keeps its own gain.
 */
@Composable
fun CompareScreen(vm: AppViewModel) {
    val readyVersions = Engines.VERSION_KEYS.filter { vm.isVersionReady(it) }

    LaunchedEffect(vm.activeVersion, vm.jobId) {
        if (vm.jobId != null && vm.isVersionReady(vm.activeVersion)) {
            vm.loadSpectrogram(vm.activeVersion)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SectionTitle("Compare") }
        // The MASTER is a local file: it is ready (and playable here) as soon
        // as a recording is imported — no backend job required. Only gate the
        // empty state on having NO ready version at all.
        if (readyVersions.isEmpty()) {
            item {
                Text(
                    if (vm.jobId == null)
                        "Nothing to compare yet. Import a recording in Library — the Master plays here right away, no processing needed."
                    else
                        "Versions will appear here as engines finish.",
                    color = AwMuted
                )
            }
        } else {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    readyVersions.forEach { version ->
                        FilterChip(
                            selected = vm.activeVersion == version,
                            onClick = { vm.playVersion(version, keepPosition = true) },
                            label = { Text(Engines.versionLabel(version)) }
                        )
                    }
                }
            }
            item {
                AwCard {
                    Column {
                        Text(
                            "Now playing: ${Engines.versionLabel(vm.activeVersion)}",
                            fontWeight = FontWeight.Bold, color = AwPlasmaCyan
                        )
                        SpectrogramView(vm)
                        TransportBar(vm)
                    }
                }
            }
            item { SectionTitle("Per-version gain") }
            items(readyVersions.size) { index ->
                val version = readyVersions[index]
                AwCard {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(Engines.versionLabel(version), fontWeight = FontWeight.Bold)
                            Text("${((vm.gains[version] ?: 1f) * 100).toInt()}%", color = AwPlasmaCyan)
                        }
                        Slider(
                            value = vm.gains[version] ?: 1f,
                            onValueChange = { vm.setGain(version, it) },
                            valueRange = 0f..2f,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        )
                        Button(
                            onClick = { vm.playVersion(version, keepPosition = true) },
                            colors = ButtonDefaults.buttonColors(containerColor = AwPanelRaised)
                        ) { Text("Play this version") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpectrogramView(vm: AppViewModel) {
    val bitmap = vm.spectrograms[vm.activeVersion]
    val fraction = if (vm.durationMs > 0) {
        (vm.positionMs.toFloat() / vm.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .background(AwPanelRaised)
            .pointerInput(vm.durationMs) {
                detectTapGestures { offset ->
                    if (size.width > 0) vm.seekToFraction(offset.x / size.width)
                }
            }
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Spectrogram for ${Engines.versionLabel(vm.activeVersion)} — tap to seek",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                if (vm.jobId == null) "Local Master — spectrogram arrives after PROCESS ALL." else "Spectrogram loading…",
                color = AwMuted,
                modifier = Modifier.padding(12.dp)
            )
        }
        // Played-region tint plus a playhead line at the current position fraction.
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(140.dp)
                .background(AwHotMagenta.copy(alpha = 0.10f))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceAtLeast(0.002f))
                .height(140.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(androidx.compose.ui.Alignment.CenterEnd)
                    .width(2.dp)
                    .height(140.dp)
                    .background(AwHotMagenta)
            )
        }
    }
    Text(
        "Tap the spectrogram to seek.",
        color = AwMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun TransportBar(vm: AppViewModel) {
    Column {
        Slider(
            value = if (vm.durationMs > 0) vm.positionMs.toFloat() / vm.durationMs.toFloat() else 0f,
            onValueChange = { vm.seekToFraction(it) },
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(formatDuration(vm.positionMs), color = AwMuted)
            IconButton(onClick = { vm.togglePlayPause() }) {
                Icon(
                    if (vm.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (vm.isPlaying) "Pause" else "Play",
                    tint = AwPlasmaCyan
                )
            }
            Text(formatDuration(vm.durationMs), color = AwMuted)
        }
    }
}
