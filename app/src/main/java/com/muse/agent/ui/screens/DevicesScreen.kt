package com.muse.agent.ui.screens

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.muse.agent.ui.MuseUiState
import com.muse.agent.ui.theme.MuseBlue
import com.muse.agent.ui.theme.MuseBorder
import com.muse.agent.ui.theme.MuseGreen
import com.muse.agent.ui.theme.MuseMuted
import com.muse.agent.ui.theme.MuseRed
import com.muse.agent.ui.theme.MuseSurface
import com.muse.agent.ui.theme.MuseSurfaceAlt
import com.muse.agent.ui.theme.MuseText
import org.json.JSONObject

@Composable
fun DevicesScreen(
    state: MuseUiState,
    onPair: (String) -> Unit,
    onRevoke: (String) -> Unit,
    onTriggerAction: (String, String, JSONObject) -> Unit,
    onRefresh: () -> Unit
) {
    var pairingInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Devices & Control", style = MaterialTheme.typography.titleLarge, color = MuseText)
            TextButton(onClick = onRefresh) { Text("Refresh") }
        }

        // Pairing card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MuseSurface)
                .border(1.dp, MuseBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Pair with Windows / Backend", fontWeight = FontWeight.Bold, color = MuseText)
            Text(
                "Paste the 8-character pairing code (e.g. ABCD-1234) or QR JSON payload from the MUSE dashboard.",
                style = MaterialTheme.typography.bodySmall,
                color = MuseMuted
            )
            OutlinedTextField(
                value = pairingInput,
                onValueChange = { pairingInput = it },
                label = { Text("Pairing Code or QR JSON") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(
                onClick = {
                    if (pairingInput.isNotBlank()) {
                        onPair(pairingInput)
                        pairingInput = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = MuseBlue),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Connect & Pair Device")
            }
        }

        // Quick Laptop & Browser Control Dashboard
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MuseSurface)
                .border(1.dp, MuseBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Quick Remote Actions", fontWeight = FontWeight.Bold, color = MuseText)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onTriggerAction("windows", "get_system_status", JSONObject()) },
                    colors = ButtonDefaults.buttonColors(containerColor = MuseSurfaceAlt),
                    modifier = Modifier.weight(1f)
                ) { Text("Laptop Status") }
                Button(
                    onClick = { onTriggerAction("windows", "capture_screenshot", JSONObject()) },
                    colors = ButtonDefaults.buttonColors(containerColor = MuseSurfaceAlt),
                    modifier = Modifier.weight(1f)
                ) { Text("Screenshot") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onTriggerAction("chrome", "list_tabs", JSONObject()) },
                    colors = ButtonDefaults.buttonColors(containerColor = MuseSurfaceAlt),
                    modifier = Modifier.weight(1f)
                ) { Text("Chrome Tabs") }
                Button(
                    onClick = { onTriggerAction("chrome", "inspect_active_tab", JSONObject()) },
                    colors = ButtonDefaults.buttonColors(containerColor = MuseSurfaceAlt),
                    modifier = Modifier.weight(1f)
                ) { Text("Inspect Page") }
            }
        }

        Text("Paired Devices", style = MaterialTheme.typography.titleMedium, color = MuseText)
        if (state.devices.isEmpty()) {
            Text(
                "No devices paired yet. MUSE still works independently on Android for AI chats once your backend URL is set.",
                color = MuseMuted,
                style = MaterialTheme.typography.bodySmall
            )
        } else {
            state.devices.forEach { d ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MuseSurfaceAlt)
                        .border(1.dp, MuseBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(d.name, color = MuseText, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${d.deviceType} • ${if (d.isRevoked) "Disconnected" else if (d.online) "Online" else "Offline"}",
                            color = if (d.isRevoked) MuseRed else if (d.online) MuseGreen else MuseMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (!d.isRevoked) {
                        TextButton(onClick = { onRevoke(d.id) }) {
                            Text("Disconnect", color = MuseRed)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
