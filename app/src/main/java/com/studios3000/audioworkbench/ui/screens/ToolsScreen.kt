package com.studios3000.audioworkbench.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    val target: Tab
)

/**
 * 3K Tools: the absorbed 3K Audio module home. Every card routes to the real
 * screen that runs that engine — no dead buttons.
 */
@Composable
fun ToolsScreen(onNavigate: (Tab) -> Unit) {
    val cards = listOf(
        ToolCard(
            "Studio",
            "The processing home: upload the Master and run the full GPU engine chain.",
            Tab.PROCESS
        ),
        ToolCard(
            "Isolator",
            "UVR vocal isolation. Run it in Process, then A/B the UVR version in Compare.",
            Tab.COMPARE
        ),
        ToolCard(
            "Voice",
            "ClearerVoice speech extraction. Run it in Process, then compare the ClearerVoice version.",
            Tab.COMPARE
        ),
        ToolCard(
            "Noise",
            "DeepFilterNet noise suppression. Run it in Process, then compare the cleaned version.",
            Tab.COMPARE
        ),
        ToolCard(
            "EQ",
            "Per-version gain and level balancing lives in Compare — set each version 0–200% and A/B instantly.",
            Tab.COMPARE
        )
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("3K Tools")
            Text(
                "The 3K Audio toolkit, rebuilt inside Audio Workbench and powered by the Legion backend engines.",
                color = AwMuted
            )
        }
        items(cards.size) { index ->
            val card = cards[index]
            AwCard(modifier = Modifier.clickable { onNavigate(card.target) }) {
                Column {
                    Text(card.title, fontSize = 22.sp, fontWeight = FontWeight.Black, color = AwNeonPurple)
                    Text(card.description, color = AwMuted, fontSize = 14.sp)
                    Text(
                        "Open ${card.target.label} →",
                        color = AwPlasmaCyan, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
        item {
            Text(
                "On-device tools from 3K Audio (live pickup, bone conduction, haptics) arrive in the " +
                    "next build — this build runs the full GPU toolchain on the Legion backend.",
                color = AwMuted, fontSize = 11.sp
            )
        }
    }
}
