package com.studios3000.audioworkbench.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.state.Tab
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwNeonPurple
import com.studios3000.audioworkbench.ui.theme.AwPlasmaCyan

private data class ToolCard(
    val title: String,
    val description: String,
    val target: Tab? = null,
    val subpage: String? = null
)

/**
 * 3K Tools — the consolidated 3K Audio module home (2026-12-21).
 * Every card opens a REAL working module: on-device tools run in-app,
 * engine tools route to the screen that runs that engine. No dead cards,
 * no "arrives in the next build" placeholders.
 */
@Composable
fun ToolsScreen(onNavigate: (Tab) -> Unit) {
    var subpage by remember { mutableStateOf<String?>(null) }
    when (subpage) {
        "tuner" -> { TunerScreen(onBack = { subpage = null }); return }
        "noise" -> { NoiseScreen(onBack = { subpage = null }); return }
    }
    val cards = listOf(
        ToolCard(
            "AI Vocal Rescue",
            "NEW: finds buried/subsonic-masked vocals, auto-sets its controls from analysis, isolates + amplifies, live transcript.",
            target = Tab.RESCUE
        ),
        ToolCard(
            "Chromatic Tuner",
            "3K Audio Tuner mega-app module: autocorrelation pitch, note + cents, on-device mic.",
            subpage = "tuner"
        ),
        ToolCard(
            "Studio EQ",
            "Touch EQ + high-pass/low-pass + presets, applied live to playback (the v1.1.0 EQ, kept).",
            target = Tab.EQ
        ),
        ToolCard(
            "Noise Machine",
            "3K Audio Noise Machine module: white / pink / brown noise generated on-device.",
            subpage = "noise"
        ),
        ToolCard(
            "Studio (engine chain)",
            "Upload the Master and run the full Legion GPU engine chain in parallel.",
            target = Tab.PROCESS
        ),
        ToolCard(
            "Isolator / Voice / Noise engines",
            "UVR vocal isolation, ClearerVoice speech extraction, SepFormer separation, DeepFilterNet denoise — run in Process, A/B in Compare.",
            target = Tab.COMPARE
        ),
        ToolCard(
            "Words",
            "Faster-Whisper vs WhisperX timestamped transcripts with the cross-verified merged view.",
            target = Tab.WORDS
        )
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("3K Tools")
            Text(
                "The whole 3K Audio toolkit, consolidated into Audio Workbench — one app, one repo.",
                color = AwMuted
            )
        }
        items(cards.size) { index ->
            val card = cards[index]
            AwCard(modifier = Modifier.clickable {
                card.subpage?.let { subpage = it } ?: card.target?.let { onNavigate(it) }
            }) {
                Column {
                    Text(card.title, fontSize = 22.sp, fontWeight = FontWeight.Black, color = AwNeonPurple)
                    Text(card.description, color = AwMuted, fontSize = 14.sp)
                    Text(
                        "Open \u2192",
                        color = AwPlasmaCyan, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
        item {
            Text(
                "Web-era modules not ported as separate screens are folded in: Frequency Isolator \u2192 " +
                    "the Rescue EQ + UVR isolation; Voice Changer / Live Mic \u2192 engine chain in Process; " +
                    "the standalone 10-band Graphic EQ \u2192 the touch EQ. See CONSOLIDATION.md in the repo.",
                color = AwMuted, fontSize = 11.sp
            )
        }
    }
}
