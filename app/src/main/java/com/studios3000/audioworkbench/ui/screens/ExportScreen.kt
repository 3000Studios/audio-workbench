package com.studios3000.audioworkbench.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.studios3000.audioworkbench.data.Engines
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.ui.components.AwCard
import com.studios3000.audioworkbench.ui.components.SectionTitle
import com.studios3000.audioworkbench.ui.theme.AwElectricBlue
import com.studios3000.audioworkbench.ui.theme.AwMuted
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ExportScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // CreateDocument: the user picks where export.zip lands; we stream the
    // backend zip into that Uri.
    val createDoc = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val zipFile: File? = vm.downloadExportZipToCache()
            if (zipFile != null) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        zipFile.inputStream().use { input -> input.copyTo(out) }
                    }
                }.onFailure {
                    vm.statusMessage = "Saving export failed: ${it.message}"
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionTitle("Export")
            Text(
                "Downloads export.zip from the backend: every processed WAV plus the merged " +
                    "transcript as .md and .json.",
                color = AwMuted
            )
        }
        item {
            Button(
                onClick = { createDoc.launch("audio-workbench-export.zip") },
                enabled = vm.jobId != null,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AwElectricBlue)
            ) {
                Text("DOWNLOAD EXPORT.ZIP", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            if (vm.jobId == null) {
                Text("Process a recording first.", color = AwMuted, fontSize = 12.sp)
            }
        }
        item { SectionTitle("Share a single version") }
        item {
            AwCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Engines.VERSION_KEYS
                        .filter { vm.isVersionReady(it) }
                        .forEach { version ->
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val file = vm.cachedVersionFile(version) ?: return@launch
                                        val uri = FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            file
                                        )
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "audio/*"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(
                                            Intent.createChooser(intent, "Share ${Engines.versionLabel(version)}")
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(52.dp)
                            ) {
                                Text("Share ${Engines.versionLabel(version)} WAV")
                            }
                        }
                    if (Engines.VERSION_KEYS.none { vm.isVersionReady(it) }) {
                        Text("No finished versions to share yet.", color = AwMuted)
                    }
                }
            }
        }
    }
}
