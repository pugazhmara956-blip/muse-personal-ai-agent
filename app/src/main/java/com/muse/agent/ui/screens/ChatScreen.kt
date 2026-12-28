package com.muse.agent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.muse.agent.data.models.VoiceLanguage
import com.muse.agent.ui.MuseUiState
import com.muse.agent.ui.theme.MuseAmber
import com.muse.agent.ui.theme.MuseBlue
import com.muse.agent.ui.theme.MuseBorder
import com.muse.agent.ui.theme.MuseCyan
import com.muse.agent.ui.theme.MuseMuted
import com.muse.agent.ui.theme.MusePurple
import com.muse.agent.ui.theme.MuseSurface
import com.muse.agent.ui.theme.MuseSurfaceAlt
import com.muse.agent.ui.theme.MuseText

@Composable
fun ChatScreen(
    state: MuseUiState,
    onSend: (String) -> Unit,
    onVoiceTap: () -> Unit,
    onAttachTap: () -> Unit,
    onLanguageChange: (VoiceLanguage) -> Unit,
    onClearChat: () -> Unit,
    onApprove: (String, Boolean) -> Unit
) {
    var draft by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        // Language & clear bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VoiceLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = state.settings.language == lang,
                        onClick = { onLanguageChange(lang) },
                        label = { Text(lang.label, maxLines = 1) }
                    )
                }
            }
            IconButton(onClick = onClearChat) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear chat", tint = MuseMuted)
            }
        }

        // Pending high-risk action approvals
        if (state.approvals.isNotEmpty()) {
            state.approvals.take(2).forEach { apr ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MuseSurface)
                        .border(1.dp, MuseAmber, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        "Approval needed: ${apr.targetDevice}.${apr.action}",
                        color = MuseAmber,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(apr.reason, color = MuseText, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onApprove(apr.id, true) },
                            colors = ButtonDefaults.buttonColors(containerColor = MuseBlue)
                        ) { Text("Approve") }
                        Button(
                            onClick = { onApprove(apr.id, false) },
                            colors = ButtonDefaults.buttonColors(containerColor = MuseSurfaceAlt)
                        ) { Text("Reject") }
                    }
                }
            }
        }

        // Messages
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.messages.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Ask MUSE anything in English or தமிழ்.\nI can answer questions, search the web, write code, and control paired devices.",
                            color = MuseMuted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            items(state.messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 310.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (isUser) Brush.linearGradient(listOf(MuseBlue, MusePurple))
                                else Brush.linearGradient(listOf(MuseSurfaceAlt, MuseSurface))
                            )
                            .border(
                                width = if (isUser) 0.dp else 1.dp,
                                color = if (isUser) Color.Transparent else MuseBorder,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .padding(12.dp)
                    ) {
                        Text(msg.content, color = MuseText, style = MaterialTheme.typography.bodyMedium)
                        if (msg.toolSummary.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                msg.toolSummary,
                                color = MuseCyan,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        }

        if (state.pendingAttachment != null) {
            Text(
                "Attached: ${state.pendingAttachment.filename}",
                color = MuseCyan,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onAttachTap) {
                Icon(Icons.Default.AttachFile, contentDescription = "Attach file or image", tint = MuseMuted)
            }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Ask MUSE...") },
                modifier = Modifier.weight(1f),
                singleLine = false,
                maxLines = 3
            )
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onVoiceTap) {
                Icon(Icons.Default.Mic, contentDescription = "Voice input", tint = MuseCyan)
            }
            IconButton(
                onClick = {
                    if (draft.isNotBlank()) {
                        onSend(draft)
                        draft = ""
                    }
                },
                enabled = !state.isSending
            ) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = MuseBlue)
            }
        }
    }
}
