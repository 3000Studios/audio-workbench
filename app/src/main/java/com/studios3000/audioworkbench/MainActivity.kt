package com.studios3000.audioworkbench

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.studios3000.audioworkbench.state.AppViewModel
import com.studios3000.audioworkbench.state.Tab
import com.studios3000.audioworkbench.ui.screens.CompareScreen
import com.studios3000.audioworkbench.ui.screens.EqScreen
import com.studios3000.audioworkbench.ui.screens.ExportScreen
import com.studios3000.audioworkbench.ui.screens.LibraryScreen
import com.studios3000.audioworkbench.ui.screens.ProcessScreen
import com.studios3000.audioworkbench.ui.screens.RescueScreen
import com.studios3000.audioworkbench.ui.screens.ToolsScreen
import com.studios3000.audioworkbench.ui.screens.WordsScreen
import com.studios3000.audioworkbench.ui.theme.AudioWorkbenchTheme

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            AudioWorkbenchTheme {
                AudioWorkbenchApp(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    /** ACTION_SEND / ACTION_VIEW with an audio Uri -> import as a Master. */
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) {
            vm.importFromUri(uri)
        }
    }
}

private fun Tab.icon(): ImageVector = when (this) {
    Tab.LIBRARY -> Icons.Filled.LibraryMusic
    Tab.PROCESS -> Icons.Filled.PlayCircle
    Tab.COMPARE -> Icons.Filled.CompareArrows
    Tab.EQ -> Icons.Filled.GraphicEq
    Tab.WORDS -> Icons.Filled.TextFields
    Tab.EXPORT -> Icons.Filled.Share
    Tab.TOOLS -> Icons.Filled.Build
    Tab.RESCUE -> Icons.Filled.GraphicEq
}

@Composable
fun AudioWorkbenchApp(vm: AppViewModel) {
    var currentTab by remember { mutableStateOf(Tab.LIBRARY) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(vm.statusMessage) {
        vm.statusMessage?.let { snackbarHostState.showSnackbar(it) }
    }
    LaunchedEffect(Unit) { vm.checkBackend() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = { Icon(tab.icon(), contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (currentTab) {
                Tab.LIBRARY -> LibraryScreen(vm)
                Tab.PROCESS -> ProcessScreen(vm)
                Tab.COMPARE -> CompareScreen(vm)
                Tab.EQ -> EqScreen(vm)
                Tab.RESCUE -> RescueScreen(vm)
                Tab.WORDS -> WordsScreen(vm)
                Tab.EXPORT -> ExportScreen(vm)
                Tab.TOOLS -> ToolsScreen(onNavigate = { currentTab = it })
            }
        }
    }
}
