package com.studios3000.audioworkbench.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.data.Engines
import com.studios3000.audioworkbench.data.WordItem
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.theme.AwAmber
import com.studios3000.audioworkbench.ui.theme.AwCyberGreen
import com.studios3000.audioworkbench.ui.theme.AwDanger
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwPanelRaised

private enum class WordsTab(val label: String) {
    FASTER("Faster-Whisper"),
    WHISPERX("WhisperX"),
    MERGED("Cross-verified")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordsScreen(vm: AppViewModel) {
    var tab by remember { mutableStateOf(WordsTab.MERGED) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("Words")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WordsTab.entries.forEach { t ->
                    FilterChip(
                        selected = tab == t,
                        onClick = { tab = t },
                        label = { Text(t.label) }
                    )
                }
            }
        }
        if (vm.jobId == null) {
            item {
                Text(
                    "No transcript yet. Run PROCESS ALL and both transcription engines report here.",
                    color = AwMuted
                )
            }
        } else {
            item {
                Button(onClick = { vm.loadTranscripts() }, enabled = !vm.transcriptsLoading) {
                    Text(if (vm.transcriptsLoading) "Loading…" else "Load / refresh transcripts")
                }
            }
            when (tab) {
                WordsTab.FASTER -> item {
                    WordChips(vm, vm.transcripts[Engines.FASTER_WHISPER] ?: emptyList())
                }
                WordsTab.WHISPERX -> item {
                    WordChips(vm, vm.transcripts[Engines.WHISPERX] ?: emptyList())
                }
                WordsTab.MERGED -> {
                    item { Legend() }
                    if (vm.mergedSegments.isEmpty()) {
                        item {
                            Text(
                                "No merged transcript yet — it appears once both engines finish.",
                                color = AwMuted
                            )
                        }
                    } else {
                        items(vm.mergedSegments) { segment ->
                            val color = when (segment.classification.lowercase()) {
                                "confirmed" -> AwCyberGreen
                                "inaudible" -> AwDanger
                                else -> AwAmber
                            }
                            AwCard(modifier = Modifier.clickable { vm.seekToSeconds(segment.startSec) }) {
                                Column {
                                    Text(
                                        "${"%.1f".format(segment.startSec)}s – ${"%.1f".format(segment.endSec)}s  •  ${segment.classification.uppercase()}",
                                        color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold
                                    )
                                    Text(segment.text, fontSize = 16.sp)
                                    Text("Tap to play from here", color = AwMuted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend() {
    AwCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Cross-verified legend", fontWeight = FontWeight.Bold)
            Text("■ Confirmed — both engines agree", color = AwCyberGreen)
            Text("■ Uncertain — engines disagree or low confidence", color = AwAmber)
            Text("■ Inaudible — neither engine could resolve it", color = AwDanger)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WordChips(vm: AppViewModel, words: List<WordItem>) {
    if (words.isEmpty()) {
        Text("No words loaded for this engine yet.", color = AwMuted)
        return
    }
    AwCard {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            words.forEach { word ->
                Text(
                    text = word.text,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(AwPanelRaised)
                        .clickable { vm.seekToSeconds(word.startSec) }
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
        }
    }
    Text("Tap any word to play from that word.", color = AwMuted, fontSize = 11.sp)
}
