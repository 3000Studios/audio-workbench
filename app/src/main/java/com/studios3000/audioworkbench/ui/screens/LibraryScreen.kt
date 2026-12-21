package com.studios3000.audioworkbench.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studios3000.audioworkbench.data.Engines
import com.studios3000.audioworkbench.data.RecordingItem
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.components.formatDuration
import com.studios3000.audioworkbench.ui.components.formatSize
import com.studios3000.audioworkbench.ui.theme.AwCyberGreen
import com.studios3000.audioworkbench.ui.theme.AwElectricBlue
import com.studios3000.audioworkbench.ui.theme.AwMuted
import com.studios3000.audioworkbench.ui.theme.AwPlasmaCyan

@Composable
fun LibraryScreen(vm: AppViewModel) {
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) vm.importFromUri(uri)
    }
    var urlDraft by remember(vm.backendUrl) { mutableStateOf(vm.backendUrl) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("3000 STUDIOS", color = AwPlasmaCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text("Audio Workbench", fontSize = 30.sp, fontWeight = FontWeight.Black)
            Text(
                "Import once. The imported file is stored as the Master — original, untouched — " +
                    "and every engine works from that copy.",
                color = AwMuted, fontSize = 14.sp
            )
        }
        item {
            Button(
                onClick = { picker.launch(arrayOf("audio/*")) },
                modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AwElectricBlue)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text("  IMPORT AUDIO", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                "You can also share an audio file into this app from any other app — it lands here as a Master.",
                color = AwMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
            )
        }
        item {
            AwCard {
                Column {
                    SectionTitle("Backend")
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        label = { Text("Backend URL (Legion)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            vm.updateBackendUrl(urlDraft)
                            vm.checkBackend()
                        }) { Text("Save & Test") }
                        Button(
                            onClick = { vm.checkBackend() },
                            colors = ButtonDefaults.buttonColors(containerColor = AwElectricBlue)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Text(" Check")
                        }
                    }
                    val online = vm.backendOnline
                    if (online != null) {
                        Text(
                            if (online) "● Backend online" else "● Backend unreachable",
                            color = if (online) AwCyberGreen else AwMuted,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }
        }
        item { SectionTitle("Recordings") }
        if (vm.recordings.isEmpty()) {
            item {
                Text(
                    "No recordings yet. Import an audio file to create your first Master.",
                    color = AwMuted
                )
            }
        } else {
            items(vm.recordings, key = { it.id }) { item ->
                RecordingRow(vm, item)
            }
        }
    }
}

@Composable
private fun RecordingRow(vm: AppViewModel, item: RecordingItem) {
    val selected = vm.selectedRecording?.id == item.id
    AwCard(modifier = Modifier.clickable { vm.selectRecording(item) }) {
        Column {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(item.displayName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (selected) Icon(Icons.Filled.CheckCircle, contentDescription = "Selected", tint = AwCyberGreen)
            }
            Text("Master — original, untouched", color = AwPlasmaCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(
                "${formatDuration(item.durationMs)}  •  ${formatSize(item.sizeBytes)}",
                color = AwMuted, fontSize = 13.sp
            )
            if (selected) {
                // Local transport: the Master plays straight from its file on
                // this device — no backend, no PROCESS ALL required.
                val isLoadedMaster = vm.loadedMasterId == item.id && vm.activeVersion == Engines.MASTER
                val playingThis = isLoadedMaster && vm.isPlaying
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (isLoadedMaster && vm.player.currentMediaItem != null) {
                            vm.togglePlayPause()
                        } else {
                            vm.playVersion(Engines.MASTER, keepPosition = false)
                        }
                    }) {
                        Icon(
                            if (playingThis) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playingThis) "Pause Master" else "Play Master",
                            tint = AwPlasmaCyan
                        )
                    }
                    Text(
                        if (isLoadedMaster) {
                            "${formatDuration(vm.positionMs)} / ${formatDuration(vm.durationMs)}"
                        } else {
                            "Play the Master — no processing needed"
                        },
                        color = AwMuted, fontSize = 13.sp
                    )
                }
            }
        }
    }
}
