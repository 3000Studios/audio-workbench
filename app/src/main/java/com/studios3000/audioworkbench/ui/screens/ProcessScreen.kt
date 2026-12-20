package com.studios3000.audioworkbench.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.data.Engines
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.components.StatusChip
import com.studios3000.audioworkbench.ui.theme.AwDanger
import com.studios3000.audioworkbench.ui.theme.AwElectricBlue
import com.studios3000.audioworkbench.ui.theme.AwMuted

@Composable
fun ProcessScreen(vm: AppViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("Process")
            val rec = vm.selectedRecording
            Text(
                if (rec != null) "Selected: ${rec.displayName}" else "No recording selected — pick one in Library.",
                color = AwMuted
            )
        }
        item {
            Button(
                onClick = { vm.processAll() },
                enabled = vm.selectedRecording != null && !vm.processing,
                modifier = Modifier.fillMaxWidth().height(72.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AwElectricBlue)
            ) {
                Text(
                    if (vm.processing) "PROCESSING…" else "PROCESS ALL",
                    fontSize = 20.sp, fontWeight = FontWeight.Black
                )
            }
            Text(
                "Uploads the Master to the Legion backend and runs every engine: " +
                    "ClearerVoice, UVR, SepFormer, DeepFilterNet, Faster-Whisper and WhisperX.",
                color = AwMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
            )
        }
        if (vm.jobId != null) {
            item { Text("Job: ${vm.jobId}", color = AwMuted, fontSize = 12.sp) }
        }
        vm.processError?.let { error ->
            item { Text(error, color = AwDanger, fontWeight = FontWeight.Bold) }
        }
        item { SectionTitle("Engines") }
        item {
            AwCard {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Engines.PROCESS_ROWS.forEach { (key, label) ->
                        val row = vm.engineRow(key)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, modifier = Modifier.weight(1f), fontSize = 15.sp)
                            StatusChip(row?.status ?: if (vm.jobId == null) "queued" else "queued")
                        }
                        val progress = row?.progress
                        if (row?.status == "running" && progress != null) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else if (row?.status == "running") {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        row?.durationSec?.let { d ->
                            Text("Output duration: ${"%.1f".format(d)}s", color = AwMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                "Status refreshes automatically every 2 seconds while a job runs.",
                color = AwMuted, fontSize = 12.sp
            )
        }
    }
}
