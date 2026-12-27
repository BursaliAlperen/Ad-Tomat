package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.detector.SmartDecisionRecord
import com.example.rewarded.RewardAutomationMode
import com.example.rewarded.RewardButtonMatch
import com.example.rewarded.TaughtButtonType
import com.example.ui.theme.DebounceColor
import com.example.ui.theme.PriorityOneColor
import com.example.ui.theme.PriorityThreeColor
import kotlin.math.roundToInt

/**
 * Uygulama içi sürüklenebilir, kenara yapışan ve düşük opaklıkta bekleyen kontrol baloncuğu.
 * SYSTEM_ALERT_WINDOW izni gerektirmez (Creator Program uyumlu).
 * - Tek tık: Duraklat / Devam (+15 sn mola seçeneği)
 * - Uzun bas: Öğretme Modu (Watch Ad / Close-Skip) + Ödüllü otomasyon anahtarı
 * - Çift tık: Son 20 akıllı karar mini paneli
 * - Orta skor (55–74): "Tıkla?" onay penceresi
 */
@Composable
fun FloatingControlBubbleOverlay(
    engineEnabled: Boolean,
    teachModeActive: Boolean,
    rewardedEnabled: Boolean,
    rewardedMode: RewardAutomationMode,
    rewardedBubbleLabel: String,
    pendingRewardConfirm: RewardButtonMatch?,
    recentDecisions: List<SmartDecisionRecord>,
    onSingleTapPauseResume: () -> Unit,
    onQuickPause15s: () -> Unit,
    onToggleTeachMode: () -> Unit,
    onToggleRewardedEnabled: (Boolean) -> Unit,
    onToggleRewardedMode: () -> Unit,
    onTeachRewardButton: (TaughtButtonType) -> Unit,
    onConfirmRewardClick: () -> Unit,
    onDismissRewardConfirm: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showMiniLogPanel by remember { mutableStateOf(false) }
    var showQuickBreakChip by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(-1f) }
    var offsetY by remember { mutableFloatStateOf(-1f) }

    val density = LocalDensity.current
    val bubbleSizeDp = 56.dp
    val bubbleSizePx = with(density) { bubbleSizeDp.toPx() }
    val edgeMarginPx = with(density) { 12.dp.toPx() }

    val targetAlpha by animateFloatAsState(
        targetValue = if (isDragging || teachModeActive || showMiniLogPanel || pendingRewardConfirm != null) 1f else 0.8f,
        label = "bubble_alpha"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val bottomClearancePx = with(density) { 112.dp.toPx() }
        val topClearancePx = with(density) { 80.dp.toPx() }

        if (offsetX < 0f) offsetX = (maxW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        if (offsetY < 0f) offsetY = (maxH - bubbleSizePx - bottomClearancePx).coerceAtLeast(topClearancePx)

        // Skor 55–74 için "Tıkla?" onay kartı
        AnimatedVisibility(
            visible = pendingRewardConfirm != null,
            enter = fadeIn() + scaleIn(initialScale = 0.92f),
            exit = fadeOut() + scaleOut(targetScale = 0.92f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 104.dp)
        ) {
            if (pendingRewardConfirm != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("reward_confirm_prompt_card"),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                    border = BorderStroke(1.5.dp, PriorityThreeColor),
                    elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Tıkla? · ${pendingRewardConfirm.matchedLabel} (Skor ${pendingRewardConfirm.breakdown.total})",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = pendingRewardConfirm.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = onDismissRewardConfirm) { Text("Vazgeç") }
                            Spacer(Modifier.width(8.dp))
                            Button(onClick = onConfirmRewardClick, modifier = Modifier.testTag("confirm_reward_click_button")) {
                                Text("Evet, Tıkla")
                            }
                        }
                    }
                }
            }
        }

        // Çift tık: son 20 karar mini paneli + Ödüllü otomasyon anahtarı & öğretme
        AnimatedVisibility(
            visible = showMiniLogPanel,
            enter = fadeIn() + scaleIn(initialScale = 0.92f),
            exit = fadeOut() + scaleOut(targetScale = 0.92f),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .testTag("floating_mini_log_panel"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Akıllı Baloncuk Paneli", style = MaterialTheme.typography.titleMedium)
                            Text("Ödüllü kontrol + son 20 karar", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { showMiniLogPanel = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Mini paneli kapat")
                        }
                    }

                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Ödüllü Otomasyon", style = MaterialTheme.typography.titleSmall)
                                Switch(checked = rewardedEnabled, onCheckedChange = onToggleRewardedEnabled)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = onToggleRewardedMode) { Text(rewardedMode.label, style = MaterialTheme.typography.labelSmall) }
                                TextButton(onClick = { onTeachRewardButton(TaughtButtonType.WATCH_AD) }) { Text("Watch Ad Öğret", style = MaterialTheme.typography.labelSmall) }
                                TextButton(onClick = { onTeachRewardButton(TaughtButtonType.CLOSE_OR_SKIP) }) { Text("Skip Öğret", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                    }

                    if (recentDecisions.isEmpty()) {
                        Text(
                            text = "Henüz karar kaydı yok.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.heightIn(max = 220.dp)) {
                            items(recentDecisions.take(20), key = { it.id }) { item ->
                                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = (if (item.breakdown.totalScore >= 70) PriorityOneColor else PriorityThreeColor).copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = "${item.breakdown.totalScore}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (item.breakdown.totalScore >= 70) PriorityOneColor else PriorityThreeColor,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(item.selectedAction, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${item.candidateLabel} · ${item.source.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Hızlı 15 sn mola seçeneği
        AnimatedVisibility(
            visible = showQuickBreakChip && !showMiniLogPanel && pendingRewardConfirm == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 98.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 6.dp
            ) {
                Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { showQuickBreakChip = false; onQuickPause15s() }) { Text("15 sn Mola Ver") }
                    TextButton(onClick = { showQuickBreakChip = false }) { Text("Kapat") }
                }
            }
        }

        // Baloncuk üstünde canlı ödüllü durum rozeti
        AnimatedVisibility(
            visible = rewardedBubbleLabel.isNotBlank() && !showMiniLogPanel,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 72.dp, start = 16.dp, end = 16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, PriorityThreeColor.copy(alpha = 0.7f)),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = rewardedBubbleLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }

        val bubbleColor = when {
            teachModeActive -> DebounceColor
            engineEnabled -> PriorityOneColor
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .size(bubbleSizeDp)
                .alpha(targetAlpha)
                .shadow(elevation = 8.dp, shape = CircleShape)
                .background(bubbleColor, shape = CircleShape)
                .pointerInput(maxW, maxH) {
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = {
                            isDragging = false
                            offsetX = if (offsetX + bubbleSizePx / 2f < maxW / 2f) {
                                edgeMarginPx
                            } else {
                                (maxW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                            }
                        },
                        onDragCancel = { isDragging = false },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount.x).coerceIn(edgeMarginPx, (maxW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
                            offsetY = (offsetY + dragAmount.y).coerceIn(topClearancePx, (maxH - bubbleSizePx - bottomClearancePx).coerceAtLeast(topClearancePx))
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            onSingleTapPauseResume()
                            showQuickBreakChip = engineEnabled
                        },
                        onDoubleTap = {
                            showQuickBreakChip = false
                            showMiniLogPanel = !showMiniLogPanel
                        },
                        onLongPress = {
                            showQuickBreakChip = false
                            onToggleTeachMode()
                        }
                    )
                }
                .testTag("floating_control_bubble"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when {
                    teachModeActive -> Icons.Rounded.School
                    engineEnabled -> Icons.Rounded.Shield
                    else -> Icons.Rounded.Pause
                },
                contentDescription = "Akıllı kontrol baloncuğu",
                tint = if (teachModeActive || engineEnabled) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}
