package com.muse.agent.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.muse.agent.data.models.MuseSettings
import com.muse.agent.ui.MuseUiState
import com.muse.agent.ui.theme.MuseBlue
import com.muse.agent.ui.theme.MuseBorder
import com.muse.agent.ui.theme.MuseCyan
import com.muse.agent.ui.theme.MuseGreen
import com.muse.agent.ui.theme.MuseMuted
import com.muse.agent.ui.theme.MuseSurface
import com.muse.agent.ui.theme.MuseSurfaceAlt
import com.muse.agent.ui.theme.MuseText

@Composable
fun SettingsScreen(
    state: MuseUiState,
    onSave: (MuseSettings) -> Unit,
    onReconnect: () -> Unit
) {
    val context = LocalContext.current
    var backendUrl by remember(state.settings.backendUrl) { mutableStateOf(state.settings.backendUrl) }
    var deviceName by remember(state.settings.deviceName) { mutableStateOf(state.settings.deviceName) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings & Privacy", style = MaterialTheme.typography.titleLarge, color = MuseText)

        // Backend Connection
        SectionCard("Backend Connection (No API keys in APK)") {
            Text(
                "GEMINI_API_KEY lives securely on your backend server, never inside the Android APK.",
                color = MuseMuted,
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedTextField(
                value = backendUrl,
                onValueChange = { backendUrl = it },
                label = { Text("Backend URL (e.g. http://192.168.1.50:8000)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = deviceName,
                onValueChange = { deviceName = it },
                label = { Text("Device Name") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(
                onClick = {
                    onSave(state.settings.copy(backendUrl = backendUrl.trim(), deviceName = deviceName.trim()))
                    onReconnect()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MuseBlue),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save & Reconnect") }
        }

        // Voice & Privacy Controls
        SectionCard("Voice Assistant & Privacy") {
            ToggleRow("Mute Microphone", state.settings.micMuted) {
                onSave(state.settings.copy(micMuted = it))
            }
            ToggleRow("Auto-speak replies (TTS)", state.settings.autoSpeakReplies) {
                onSave(state.settings.copy(autoSpeakReplies = it))
            }
            ToggleRow("Continuous conversation", state.settings.continuousVoice) {
                onSave(state.settings.copy(continuousVoice = it))
            }
            ToggleRow("Foreground \"Hey MUSE\" service", state.settings.wakePhraseEnabled) {
                onSave(state.settings.copy(wakePhraseEnabled = it))
            }
            Text(
                "Speaking Speed: ${"%.1f".format(state.settings.speechRate)}x",
                color = MuseCyan,
                style = MaterialTheme.typography.labelMedium
            )
            Slider(
                value = state.settings.speechRate,
                onValueChange = { onSave(state.settings.copy(speechRate = it)) },
                valueRange = 0.7f..1.6f
            )
            Text(
                "Android restriction notice: True always-listening screen-off hotword requires privileged system permissions. MUSE uses an Android-compliant foreground microphone service with a visible notification and Stop button.",
                color = MuseMuted,
                style = MaterialTheme.typography.bodySmall
            )
        }

        // Android Automation Permissions (Explicit Opt-In)
        SectionCard("Android Automation (Opt-In)") {
            Text(
                "Accessibility Service: ${if (state.accessibilityEnabled) "ENABLED" else "OFF"}",
                color = if (state.accessibilityEnabled) MuseGreen else MuseMuted,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Transparent disclosure: Only reads/interacts with screen elements when you explicitly request an Android action. Never reads password fields.",
                color = MuseMuted,
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                colors = ButtonDefaults.buttonColors(containerColor = MuseSurfaceAlt),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Open Accessibility Settings") }

            Spacer(Modifier.height(4.dp))
            Text(
                "Notification Listener: ${if (state.notificationsEnabled) "ENABLED" else "OFF"}",
                color = if (state.notificationsEnabled) MuseGreen else MuseMuted,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "OTP / verification code notifications are automatically ignored.",
                color = MuseMuted,
                style = MaterialTheme.typography.bodySmall
            )
            Button(
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                colors = ButtonDefaults.buttonColors(containerColor = MuseSurfaceAlt),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Open Notification Access") }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MuseSurface)
            .border(1.dp, MuseBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontWeight = FontWeight.Bold, color = MuseText)
        content()
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = MuseText, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
