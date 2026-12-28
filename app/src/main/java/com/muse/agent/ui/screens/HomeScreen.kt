package com.muse.agent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.muse.agent.ui.MuseUiState
import com.muse.agent.ui.components.MuseOrb
import com.muse.agent.ui.components.orbAccentLabel
import com.muse.agent.ui.theme.MuseAmber
import com.muse.agent.ui.theme.MuseBlue
import com.muse.agent.ui.theme.MuseBorder
import com.muse.agent.ui.theme.MuseCyan
import com.muse.agent.ui.theme.MuseGreen
import com.muse.agent.ui.theme.MuseMuted
import com.muse.agent.ui.theme.MuseSurface
import com.muse.agent.ui.theme.MuseSurfaceAlt
import com.muse.agent.ui.theme.MuseText

@Composable
fun HomeScreen(
    state: MuseUiState,
    onOrbTap: () -> Unit,
    onQuickPrompt: (String) -> Unit,
    onNavigate: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "MUSE",
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 6.sp,
            color = MuseText
        )
        Text(
            text = "Personal Autonomous AI Agent",
            style = MaterialTheme.typography.bodySmall,
            color = MuseMuted
        )

        Spacer(Modifier.height(24.dp))

        MuseOrb(
            state = state.orbState,
            size = 196.dp,
            onClick = onOrbTap
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = if (state.partialTranscript.isNotBlank()) state.partialTranscript else orbAccentLabel(state.orbState),
            color = MuseCyan,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(20.dp))

        // Live status dashboard strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatusPill(
                title = "Gemini",
                value = when {
                    state.health.geminiConfigured -> "Active"
                    state.settings.geminiApiKey.isNotBlank() -> "Direct AI"
                    state.health.reachable -> "No Key"
                    else -> "Setup"
                },
                accent = if (state.health.geminiConfigured || state.settings.geminiApiKey.isNotBlank()) MuseGreen else MuseAmber,
                modifier = Modifier.weight(1f).clickable { onNavigate("settings") }
            )
            StatusPill(
                title = "Sync",
                value = if (state.wsConnected) "Paired" else "Local",
                accent = if (state.wsConnected) MuseCyan else MuseMuted,
                modifier = Modifier.weight(1f).clickable { onNavigate("devices") }
            )
            StatusPill(
                title = "Memories",
                value = "${state.memories.size}",
                accent = MuseBlue,
                modifier = Modifier.weight(1f).clickable { onNavigate("memory") }
            )
        }

        Spacer(Modifier.height(16.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = MuseSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MuseBorder, RoundedCornerShape(16.dp))
        ) {
            Column(Modifier.padding(14.dp)) {
                Text("Phone Status", color = MuseMuted, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    state.phoneStatusText.ifBlank { "Reading device status..." },
                    color = MuseText,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            "Try asking MUSE",
            modifier = Modifier.fillMaxWidth(),
            color = MuseMuted,
            style = MaterialTheme.typography.labelLarge
        )
        Spacer(Modifier.height(8.dp))

        val prompts = listOf(
            "Search Amazon for a laptop under 50000 rupees",
            "Explain quantum computing simply",
            "வணக்கம் MUSE, எனக்கு உதவ முடியுமா?",
            "Open Canva and help design a coloring book cover",
            "Check my Windows laptop system status"
        )
        prompts.forEach { p ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MuseSurfaceAlt)
                    .border(1.dp, MuseBorder, RoundedCornerShape(12.dp))
                    .clickable { onQuickPrompt(p) }
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                Text(p, color = MuseText, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StatusPill(
    title: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MuseSurface)
            .border(1.dp, MuseBorder, RoundedCornerShape(14.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = MuseMuted, style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(4.dp))
        Text(value, color = accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
    }
}
