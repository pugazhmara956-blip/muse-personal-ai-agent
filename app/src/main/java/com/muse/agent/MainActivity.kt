package com.muse.agent

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.muse.agent.ui.MuseViewModel
import com.muse.agent.ui.screens.ChatScreen
import com.muse.agent.ui.screens.DevicesScreen
import com.muse.agent.ui.screens.HistoryScreen
import com.muse.agent.ui.screens.HomeScreen
import com.muse.agent.ui.screens.MemoryScreen
import com.muse.agent.ui.screens.SettingsScreen
import com.muse.agent.ui.theme.MuseBg
import com.muse.agent.ui.theme.MuseSurface
import com.muse.agent.ui.theme.MuseTheme

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private val viewModel: MuseViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MuseTheme {
                val state by viewModel.state.collectAsState()
                var currentTab by remember { mutableStateOf("home") }
                val snackbarHostState = remember { SnackbarHostState() }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions()
                ) { viewModel.refreshAll() }

                val filePickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let { viewModel.attachFile(it) } }

                LaunchedEffect(Unit) {
                    val perms = buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    permissionLauncher.launch(perms.toTypedArray())
                }

                LaunchedEffect(state.statusBanner) {
                    state.statusBanner?.let {
                        snackbarHostState.showSnackbar(it)
                        viewModel.setBanner(null)
                    }
                }

                val tabs = listOf(
                    NavTab("home", "MUSE", Icons.Default.AutoAwesome),
                    NavTab("chat", "Chat", Icons.Default.ChatBubble),
                    NavTab("devices", "Devices", Icons.Default.Devices),
                    NavTab("memory", "Memory", Icons.Default.Psychology),
                    NavTab("history", "Tasks", Icons.Default.History),
                    NavTab("settings", "Settings", Icons.Default.Settings)
                )

                Scaffold(
                    containerColor = MuseBg,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar(containerColor = MuseSurface) {
                            tabs.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentTab == tab.route,
                                    onClick = { currentTab = tab.route },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) }
                                )
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (currentTab) {
                            "home" -> HomeScreen(
                                state = state,
                                onOrbTap = viewModel::onOrbTap,
                                onQuickPrompt = { prompt ->
                                    currentTab = "chat"
                                    viewModel.sendMessage(prompt)
                                },
                                onNavigate = { currentTab = it }
                            )
                            "chat" -> ChatScreen(
                                state = state,
                                onSend = viewModel::sendMessage,
                                onVoiceTap = viewModel::onOrbTap,
                                onAttachTap = {
                                    filePickerLauncher.launch(arrayOf("image/*", "application/pdf", "text/*"))
                                },
                                onLanguageChange = viewModel::setLanguage,
                                onClearChat = viewModel::clearChat,
                                onApprove = viewModel::decideApproval
                            )
                            "devices" -> DevicesScreen(
                                state = state,
                                onPair = viewModel::pairWithCode,
                                onRevoke = viewModel::revokeDevice,
                                onTriggerAction = viewModel::triggerRemoteAction,
                                onRefresh = viewModel::refreshAll
                            )
                            "memory" -> MemoryScreen(
                                state = state,
                                onAdd = viewModel::addMemory,
                                onDelete = viewModel::deleteMemory
                            )
                            "history" -> HistoryScreen(
                                state = state,
                                onApprove = viewModel::decideApproval,
                                onRefresh = viewModel::refreshAll
                            )
                            "settings" -> SettingsScreen(
                                state = state,
                                onSave = viewModel::updateSettings,
                                onReconnect = {
                                    viewModel.connectRealtime()
                                    viewModel.refreshAll()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAll()
    }
}
