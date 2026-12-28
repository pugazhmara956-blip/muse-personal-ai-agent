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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.muse.agent.ui.MuseUiState
import com.muse.agent.ui.theme.MuseBlue
import com.muse.agent.ui.theme.MuseBorder
import com.muse.agent.ui.theme.MuseCyan
import com.muse.agent.ui.theme.MuseMuted
import com.muse.agent.ui.theme.MuseRed
import com.muse.agent.ui.theme.MuseSurface
import com.muse.agent.ui.theme.MuseSurfaceAlt
import com.muse.agent.ui.theme.MuseText

@Composable
fun MemoryScreen(
    state: MuseUiState,
    onAdd: (category: String, key: String, value: String) -> Unit,
    onDelete: (String) -> Unit
) {
    var key by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("note") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Personal Memory", style = MaterialTheme.typography.titleLarge, color = MuseText)
        Text(
            "Synced across Android & Windows. Passwords, API keys, and sensitive data are automatically blocked.",
            style = MaterialTheme.typography.bodySmall,
            color = MuseMuted
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(MuseSurface)
                .border(1.dp, MuseBorder, RoundedCornerShape(14.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text("Memory Label (e.g. preferred_language)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("Value (e.g. Tamil and English)") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    if (key.isNotBlank() && value.isNotBlank()) {
                        onAdd(category, key.trim(), value.trim())
                        key = ""
                        value = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = MuseBlue),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Memory")
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.memories, key = { it.id }) { m ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MuseSurfaceAlt)
                        .border(1.dp, MuseBorder, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(m.category.uppercase(), color = MuseCyan, style = MaterialTheme.typography.labelSmall)
                        Text(m.key, color = MuseText, fontWeight = FontWeight.SemiBold)
                        Text(m.value, color = MuseMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { onDelete(m.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete memory", tint = MuseRed)
                    }
                }
            }
        }
    }
}
