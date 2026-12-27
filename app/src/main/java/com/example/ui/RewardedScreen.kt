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
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.rewarded.RewardAutomationMode
import com.example.rewarded.RewardedEventFilter
import com.example.rewarded.RewardedEventLog
import com.example.rewarded.RewardedSessionState
import com.example.rewarded.RewardedUiSnapshot
import com.example.rewarded.TaughtButtonSignature
import com.example.rewarded.TaughtButtonType
import com.example.ui.theme.DebounceColor
import com.example.ui.theme.PriorityOneColor
import com.example.ui.theme.PriorityThreeColor
import com.example.ui.theme.PriorityTwoColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RewardedScreen(
    snapshot: RewardedUiSnapshot,
    rewardedOnlyMode: Boolean,
    taughtButtons: List<TaughtButtonSignature>,
    onToggleRewardedOnly: (Boolean) -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectMode: (RewardAutomationMode) -> Unit,
    onToggleAskConfirm: (Boolean) -> Unit,
    onUpdateDailyLimit: (Int) -> Unit,
    onRunFullFlow: () -> Unit,
    onRunMediumScorePrompt: () -> Unit,
    onRunPurchaseBlacklistTest: () -> Unit,
    onRunBannerGuardTest: () -> Unit,
    onRunNoRewardTest: () -> Unit,
    onTeachButton: (TaughtButtonType) -> Unit,
    onRemoveTaught: (String) -> Unit,
    onResetStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeFilter by remember { mutableStateOf(RewardedEventFilter.ALL) }

    val filteredEvents = remember(snapshot.events, activeFilter) {
        when (activeFilter) {
            RewardedEventFilter.ALL -> snapshot.events
            RewardedEventFilter.REWARD_GRANTED -> snapshot.events.filter { it.rewardGranted }
            RewardedEventFilter.CLOSED -> snapshot.events.filter { it.state == RewardedSessionState.COOLDOWN }
            RewardedEventFilter.CANCELLED -> snapshot.events.filter { it.isFailureOrCancel }
            RewardedEventFilter.CONFIRM_ASKED -> snapshot.events.filter { it.isConfirmationOrBlocked }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Durum ve Otomasyon Kartı
        item {
            val stateColor = when (snapshot.state) {
                RewardedSessionState.IDLE -> MaterialTheme.colorScheme.outline
                RewardedSessionState.AD_PLAYING, RewardedSessionState.WAIT_FOR_CLOSE_OR_SKIP -> PriorityThreeColor
                RewardedSessionState.CLAIMING_REWARD, RewardedSessionState.COOLDOWN -> PriorityOneColor
                else -> PriorityTwoColor
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.5.dp, stateColor.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CardGiftcard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                            Column {
                                Text("Ödüllü Otomasyon", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    text = if (snapshot.activeNetworkLabel.isNotBlank()) {
                                        "${snapshot.state.label} · ${snapshot.activeNetworkLabel}"
                                    } else {
                                        snapshot.state.label
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = stateColor
                                )
                            }
                        }
                        Switch(
                            checked = snapshot.enabled,
                            onCheckedChange = onToggleEnabled,
                            modifier = Modifier.testTag("rewarded_enabled_switch")
                        )
                    }

                    Text(
                        text = snapshot.statusDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (snapshot.countdownRemainingSec != null && snapshot.countdownRemainingSec > 0) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = PriorityThreeColor.copy(alpha = 0.16f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Timer, contentDescription = null, tint = PriorityThreeColor, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Geri sayım: ${snapshot.countdownRemainingSec} sn (erken kapatma engelli)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = PriorityThreeColor
                                )
                            }
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RewardAutomationMode.entries.forEach { mode ->
                            FilterChip(
                                selected = snapshot.mode == mode,
                                onClick = { onSelectMode(mode) },
                                label = { Text(mode.label, style = MaterialTheme.typography.labelLarge) },
                                modifier = Modifier.testTag("reward_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Sadece Ödüllü Modu", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Açıkken normal banner, interstitial ve yönlendirme kapatması devre dışıdır.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = rewardedOnlyMode,
                            onCheckedChange = onToggleRewardedOnly,
                            modifier = Modifier.testTag("rewarded_only_mode_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Skor 55–74 için 'Tıkla?' onayı", style = MaterialTheme.typography.titleSmall)
                            Text("Baloncuk üzerinden onay sor.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = snapshot.askConfirmationForMediumScore, onCheckedChange = onToggleAskConfirm)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Günlük Limit", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${snapshot.todayCompletedCount} / ${snapshot.dailyLimit}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = snapshot.dailyLimit.toFloat(),
                            onValueChange = { onUpdateDailyLimit(it.toInt()) },
                            valueRange = 5f..50f,
                            modifier = Modifier.testTag("reward_daily_limit_slider")
                        )
                    }
                }
            }
        }

        // İstatistikler
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RewardStatTile("Tetiklenen", snapshot.stats.triggeredWatchAds.toString(), PriorityTwoColor, Modifier.weight(1f))
                    RewardStatTile("Kapatılan", snapshot.stats.closedRewardedAds.toString(), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    RewardStatTile("Ödül Alınan", snapshot.stats.rewardsGranted.toString(), PriorityOneColor, Modifier.weight(1f))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RewardStatTile("İptal / Hata", snapshot.stats.failedOrCancelled.toString(), MaterialTheme.colorScheme.error, Modifier.weight(1f))
                    RewardStatTile("Ort. Süre", "${snapshot.stats.averageDurationSec} sn", DebounceColor, Modifier.weight(1f))
                    RewardStatTile("Kalan Hak", "${(snapshot.dailyLimit - snapshot.todayCompletedCount).coerceAtLeast(0)}", PriorityThreeColor, Modifier.weight(1f))
                }
            }
        }

        // Test Senaryoları
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ödüllü Otomasyon Testleri", style = MaterialTheme.typography.titleMedium)

                    Button(
                        onClick = onRunFullFlow,
                        modifier = Modifier.fillMaxWidth().testTag("run_reward_full_flow_button")
                    ) {
                        Icon(Icons.Rounded.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Tam Akış (Geri Sayım 3s → Ödül)")
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onRunMediumScorePrompt,
                            modifier = Modifier.weight(1f).testTag("run_reward_confirm_test")
                        ) { Text("Onay (64)", maxLines = 1) }
                        FilledTonalButton(
                            onClick = onRunPurchaseBlacklistTest,
                            modifier = Modifier.weight(1f).testTag("run_reward_blacklist_test")
                        ) {
                            Icon(Icons.Rounded.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Satın Al", maxLines = 1)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = onRunBannerGuardTest,
                            modifier = Modifier.weight(1f).testTag("run_reward_banner_test")
                        ) { Text("Banner Koru", maxLines = 1) }
                        OutlinedButton(
                            onClick = onRunNoRewardTest,
                            modifier = Modifier.weight(1f).testTag("run_reward_noreward_test")
                        ) { Text("Ödül Yok (10s)", maxLines = 1) }
                    }
                }
            }
        }

        // Öğretilen Buton İmzaları
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Öğretilen Buton İmzaları (${taughtButtons.size})", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onTeachButton(TaughtButtonType.WATCH_AD) },
                            modifier = Modifier.weight(1f).testTag("teach_watch_ad_button")
                        ) {
                            Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Watch Ad Öğret", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onTeachButton(TaughtButtonType.CLOSE_OR_SKIP) },
                            modifier = Modifier.weight(1f).testTag("teach_close_skip_button")
                        ) {
                            Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Close/Skip Öğret", maxLines = 1)
                        }
                    }
                    if (taughtButtons.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            taughtButtons.forEach { sig ->
                                InputChip(
                                    selected = true,
                                    onClick = { onRemoveTaught(sig.id) },
                                    label = { Text("${sig.type.label}: ${sig.text.ifBlank { sig.resourceId }}", style = MaterialTheme.typography.labelSmall) },
                                    trailingIcon = { Icon(Icons.Rounded.Close, contentDescription = "Kaldır", modifier = Modifier.size(14.dp)) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Son 100 Ödüllü Olay + Filtre + Sıfırla
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Ödüllü Olaylar (${filteredEvents.size}/${snapshot.events.size})", style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onResetStats, modifier = Modifier.testTag("reset_reward_stats_button")) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sıfırla")
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RewardedEventFilter.entries.forEach { filter ->
                        FilterChip(
                            selected = activeFilter == filter,
                            onClick = { activeFilter = filter },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("reward_filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }
        }

        if (filteredEvents.isEmpty()) {
            item {
                Text(
                    text = "Seçili filtrede ödüllü reklam olayı yok.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        } else {
            items(filteredEvents, key = { it.id }) { event ->
                RewardedEventRow(event)
            }
        }
    }
}

@Composable
private fun RewardStatTile(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, color = color, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RewardedEventRow(event: RewardedEventLog) {
    val timeText = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(event.timestampMs))
    val accent = when {
        event.rewardGranted -> PriorityOneColor
        event.isFailureOrCancel -> MaterialTheme.colorScheme.error
        event.isConfirmationOrBlocked -> PriorityThreeColor
        else -> PriorityTwoColor
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = RoundedCornerShape(8.dp), color = accent.copy(alpha = 0.16f)) {
                Text(
                    text = "${event.score}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(event.action, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(event.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (event.durationSec > 0 || event.rewardGranted) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (event.rewardGranted) {
                            Icon(Icons.Rounded.Verified, contentDescription = null, tint = PriorityOneColor, modifier = Modifier.size(13.dp))
                        }
                        Text(
                            text = buildString {
                                append(event.title)
                                if (event.durationSec > 0) append(" · ${event.durationSec} sn")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
            }
        }
    }
}
