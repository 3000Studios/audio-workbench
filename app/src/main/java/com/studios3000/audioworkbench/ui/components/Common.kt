package com.studios3000.audioworkbench.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.ui.theme.AwAmber
import com.studios3000.audioworkbench.ui.theme.AwCyberGreen
import com.studios3000.audioworkbench.ui.theme.AwDanger
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwPanel
import com.studios3000.audioworkbench.ui.theme.AwPanelRaised
import com.studios3000.audioworkbench.ui.theme.AwPlasmaCyan

@Composable
fun AwCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = AwPanel),
        shape = RoundedCornerShape(16.dp)
    ) {
        Box(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        color = AwPlasmaCyan,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

/** queued / running / done / failed / unavailable chip. */
@Composable
fun StatusChip(status: String) {
    val (label, color) = when (status.lowercase()) {
        "done" -> "DONE" to AwCyberGreen
        "running" -> "RUNNING" to AwPlasmaCyan
        "queued" -> "QUEUED" to AwMuted
        "failed" -> "FAILED" to AwDanger
        "unavailable" -> "UNAVAILABLE" to AwAmber
        else -> status.uppercase() to AwMuted
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(AwPanelRaised)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        if (status.equals("running", ignoreCase = true)) {
            CircularProgressIndicator(
                modifier = Modifier.size(12.dp),
                color = color,
                strokeWidth = 2.dp
            )
            Box(Modifier.size(6.dp))
        }
        Text(label, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

fun formatDuration(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000 -> "%.1f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}

fun statusColor(status: String): Color = when (status.lowercase()) {
    "done" -> AwCyberGreen
    "running" -> AwPlasmaCyan
    "failed" -> AwDanger
    "unavailable" -> AwAmber
    else -> AwMuted
}
