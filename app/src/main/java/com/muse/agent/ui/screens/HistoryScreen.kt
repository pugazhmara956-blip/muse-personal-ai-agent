package com.muse.agent.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.muse.agent.ui.MuseUiState
import com.muse.agent.ui.theme.MuseAmber
import com.muse.agent.ui.theme.MuseBlue
import com.muse.agent.ui.theme.MuseBorder
import com.muse.agent.ui.theme.MuseGreen
import com.muse.agent.ui.theme.MuseMuted
import com.muse.agent.ui.theme.MuseRed
import com.muse.agent.ui.theme.MuseSurface
import com.muse.agent.ui.theme.MuseSurfaceAlt
import com.muse.agent.ui.theme.MuseText

@Composable
fun HistoryScreen(
    state: MuseUiState,
    onApprove: (String, Boolean) -> Unit,
    onRefresh: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Task History", style = MaterialTheme.typography.titleLarge, color = MuseText)
            TextButton(onClick = onRefresh) { Text("Refresh") }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.approvals, key = { "apr_${it.id}" }) { apr ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MuseSurface)
                        .border(1.dp, MuseAmber, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("AWAITING APPROVAL • ${apr.targetDevice}.${apr.action}", color = MuseAmber, fontWeight = FontWeight.Bold)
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

            if (state.tasks.isEmpty() && state.approvals.isEmpty()) {
                item {
                    Text(
                        "No automated tasks recorded yet. Ask MUSE to check your laptop or search a website in Chrome.",
                        color = MuseMuted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            items(state.tasks, key = { it.id }) { t ->
                val statusColor = when (t.status) {
                    "completed" -> MuseGreen
                    "failed", "rejected" -> MuseRed
                    else -> MuseAmber
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MuseSurfaceAlt)
                        .border(1.dp, MuseBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${t.targetDevice}.${t.action}", color = MuseText, fontWeight = FontWeight.SemiBold)
                        Text(t.status.uppercase(), color = statusColor, style = MaterialTheme.typography.labelSmall)
                    }
                    if (!t.errorMessage.isNullOrBlank()) {
                        Text(t.errorMessage, color = MuseMuted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
