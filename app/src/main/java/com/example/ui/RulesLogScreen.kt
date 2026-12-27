package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.detector.ContextProfile
import com.example.detector.DecisionFilter
import com.example.detector.SmartDecisionRecord
import com.example.detector.SmartDecisionSource

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RulesLogScreen(
    state: MainUiState,
    onSelectProfile: (ContextProfile) -> Unit,
    onToggleAutoProfile: (Boolean) -> Unit,
    onToggleOcrFallback: (Boolean) -> Unit,
    onSetFilter: (DecisionFilter) -> Unit,
    onBlacklistDecision: (SmartDecisionRecord) -> Unit,
    onRemoveBlacklistRule: (String) -> Unit,
    onClearMemory: () -> Unit,
    onAddMarker: (String) -> Boolean,
    onRemoveMarker: (String) -> Unit,
    onResetDefaults: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var newMarkerInput by remember { mutableStateOf("") }

    val filteredDecisions = remember(state.smartDecisions, state.decisionFilter) {
        when (state.decisionFilter) {
            DecisionFilter.ALL -> state.smartDecisions
            DecisionFilter.AUTO_CLOSE -> state.smartDecisions.filter { it.breakdown.totalScore >= 70 && !it.wasBlocked }
            DecisionFilter.OBSERVE -> state.smartDecisions.filter { it.breakdown.totalScore in 45..69 && !it.wasBlocked }
            DecisionFilter.MEMORY -> state.smartDecisions.filter {
                it.source == SmartDecisionSource.MEMORY_FAST_PATH || it.source == SmartDecisionSource.USER_TAUGHT
            }
            DecisionFilter.REDIRECT -> state.smartDecisions.filter { it.source == SmartDecisionSource.REDIRECT_GUARD }
            DecisionFilter.OCR -> state.smartDecisions.filter { it.source == SmartDecisionSource.VISION_OCR_FALLBACK }
            DecisionFilter.BLOCKED -> state.smartDecisions.filter { it.wasBlocked || it.source == SmartDecisionSource.BLACKLISTED }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddDialog = false
                newMarkerInput = ""
            },
            title = { Text("Yeni Reklam İşaretçisi") },
            text = {
                OutlinedTextField(
                    value = newMarkerInput,
                    onValueChange = { newMarkerInput = it },
                    label = { Text("Metin veya açıklama") },
                    placeholder = { Text("Örn: Sponsorlu") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_marker_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (onAddMarker(newMarkerInput)) {
                            newMarkerInput = ""
                            showAddDialog = false
                        }
                    },
                    enabled = newMarkerInput.isNotBlank(),
                    modifier = Modifier.testTag("confirm_add_marker_button")
                ) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false; newMarkerInput = "" }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Bağlamsal Profiller + OCR Yedek
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Bağlamsal Profiller", style = MaterialTheme.typography.titleLarge)
                        }
                        IconButton(onClick = onResetDefaults, modifier = Modifier.testTag("reset_defaults_button")) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = stringResource(R.string.btn_reset_defaults))
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(ContextProfile.GAME, ContextProfile.NORMAL, ContextProfile.READING_VIDEO).forEach { profile ->
                            FilterChip(
                                selected = state.preferredProfile == profile,
                                onClick = { onSelectProfile(profile) },
                                label = { Text(profile.title) },
                                modifier = Modifier.testTag("profile_chip_${profile.name.lowercase()}")
                            )
                        }
                    }

                    Text(
                        text = "Etkin: ${state.effectiveProfile.title} (${state.profileReason}) · ${state.effectiveProfile.description}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Otomatik Profil Ayarı", style = MaterialTheme.typography.titleSmall)
                            Text("Pil < %15, yön, saat ve kickout sayısına göre ayarla.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = state.autoProfileEnabled, onCheckedChange = onToggleAutoProfile)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("OCR Yedek Katmanı (Akıllı Tetik)", style = MaterialTheme.typography.titleSmall)
                            Text("Sadece boş ağaç / Unity / şüpheli tam ekranda çalışır.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = state.ocrFallbackEnabled,
                            onCheckedChange = onToggleOcrFallback,
                            modifier = Modifier.testTag("ocr_fallback_switch")
                        )
                    }
                }
            }
        }

        // Öğrenen Kapatma Hafızası + Kara Liste
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Kapatma Hafızası (${state.learnedSignatures.size}/200)", style = MaterialTheme.typography.titleMedium)
                        }
                        TextButton(onClick = onClearMemory) { Text("Sıfırla") }
                    }
                    if (state.learnedSignatures.isEmpty()) {
                        Text(
                            text = "Henüz öğrenilmiş imza yok. Test çalıştırın veya baloncuktan Öğretme Modu kullanın.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.learnedSignatures.take(10).forEach { sig ->
                                val tag = buildString {
                                    if (sig.learnedByUser) append("★ ")
                                    append(sig.text.ifBlank { sig.contentDescription.ifBlank { sig.windowName } })
                                    append(" (×${sig.hitCount})")
                                    if (sig.isDisabled()) append(" · 24s pasif")
                                }
                                InputChip(
                                    selected = !sig.isDisabled(),
                                    onClick = {},
                                    label = { Text(tag, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    if (state.blacklistRules.isNotEmpty()) {
                        Text("Kara Liste (${state.blacklistRules.size})", style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.blacklistRules.forEach { rule ->
                                InputChip(
                                    selected = false,
                                    onClick = { onRemoveBlacklistRule(rule.key) },
                                    label = { Text("${rule.packageName}: ${rule.label}", style = MaterialTheme.typography.labelSmall) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Kaldır", modifier = Modifier.size(16.dp)) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // İşaretçiler
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.section_markers), style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { showAddDialog = true }, modifier = Modifier.testTag("add_marker_button")) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.btn_add_marker))
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.config.adMarkers.forEach { marker ->
                            InputChip(
                                selected = true,
                                onClick = { onRemoveMarker(marker) },
                                label = { Text(marker, style = MaterialTheme.typography.bodySmall) },
                                trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }
        }

        // Filtreli Son 100 Akıllı Karar Günlüğü
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Akıllı Karar Günlüğü (${filteredDecisions.size}/${state.smartDecisions.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (state.smartDecisions.isNotEmpty()) {
                        TextButton(onClick = onClearLogs, modifier = Modifier.testTag("clear_logs_button")) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Temizle")
                        }
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DecisionFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = state.decisionFilter == filter,
                            onClick = { onSetFilter(filter) },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("log_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (filteredDecisions.isEmpty()) {
            item {
                Text(
                    text = "Seçili filtrede akıllı karar kaydı yok.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(filteredDecisions, key = { it.id }) { record ->
                SmartDecisionLogCard(
                    record = record,
                    onBlacklistClick = { onBlacklistDecision(record) }
                )
            }
        }
    }
}
