package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.detector.AdScenario
import com.example.detector.ClosePriority
import com.example.detector.SmartDecisionRecord
import com.example.detector.SmartEngineState
import com.example.ui.theme.DebounceColor
import com.example.ui.theme.HeroAccentMint
import com.example.ui.theme.HeroBackgroundDark
import com.example.ui.theme.PriorityOneColor
import com.example.ui.theme.PriorityThreeColor
import com.example.ui.theme.PriorityTwoColor

@Composable
fun DashboardScreen(
    state: MainUiState,
    systemAccessibilityActive: Boolean,
    overlayPermissionGranted: Boolean,
    bubbleServiceRunning: Boolean,
    onToggleEngine: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleSystemBubble: () -> Unit,
    onLaunchScenario: (AdScenario) -> Unit,
    onBlacklistDecision: (SmartDecisionRecord) -> Unit,
    onNavigateToSandbox: () -> Unit,
    onNavigateToLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            HeroStatusCard(
                state = state,
                systemAccessibilityActive = systemAccessibilityActive,
                onToggleEngine = onToggleEngine,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings
            )
        }

        item {
            SmartStateStripCard(state = state)
        }

        item {
            MetricsGrid(stats = state.stats)
        }

        item {
            SystemServicesControlCard(
                systemAccessibilityActive = systemAccessibilityActive,
                overlayPermissionGranted = overlayPermissionGranted,
                bubbleServiceRunning = bubbleServiceRunning,
                onOpenAccessibilitySettings = onOpenAccessibilitySettings,
                onToggleSystemBubble = onToggleSystemBubble
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.quick_test_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Baloncuğa uzun basıp Öğretme Modu açabilir, çift tıklayıp son 20 kararı görebilirsiniz.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onNavigateToSandbox,
                    modifier = Modifier.testTag("open_all_scenarios_button")
                ) {
                    Text("Lab")
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        item {
            val quickScenarios = listOf(
                AdScenario.ADMOB_BANNER,
                AdScenario.INTERSTITIAL_LEFT,
                AdScenario.REWARDED_CLOSE_TEXT,
                AdScenario.FULLSCREEN_NO_BUTTON
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickScenarioTile(quickScenarios[0], { onLaunchScenario(quickScenarios[0]) }, Modifier.weight(1f))
                    QuickScenarioTile(quickScenarios[1], { onLaunchScenario(quickScenarios[1]) }, Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickScenarioTile(quickScenarios[2], { onLaunchScenario(quickScenarios[2]) }, Modifier.weight(1f))
                    QuickScenarioTile(quickScenarios[3], { onLaunchScenario(quickScenarios[3]) }, Modifier.weight(1f))
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Son Akıllı Kararlar",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (state.smartDecisions.isNotEmpty()) {
                    TextButton(onClick = onNavigateToLogs) {
                        Text("Tümünü Gör")
                    }
                }
            }
        }

        if (state.smartDecisions.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.empty_log_message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(state.smartDecisions.take(3), key = { it.id }) { record ->
                SmartDecisionLogCard(
                    record = record,
                    onBlacklistClick = { onBlacklistDecision(record) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroStatusCard(
    state: MainUiState,
    systemAccessibilityActive: Boolean,
    onToggleEngine: (Boolean) -> Unit,
    onOpenAccessibilitySettings: () -> Unit
) {
    val engineEnabled = state.config.enabled
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = HeroBackgroundDark),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.hero_shield_banner_1798392836520),
                contentDescription = stringResource(R.string.cd_hero_banner),
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
                alpha = if (engineEnabled) 0.92f else 0.42f
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (engineEnabled) HeroAccentMint.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.12f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = stringResource(R.string.cd_shield_status),
                                tint = if (engineEnabled) HeroAccentMint else Color.White.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .padding(10.dp)
                                    .size(26.dp)
                            )
                        }
                        Column {
                            Text(
                                text = if (engineEnabled) "Smart Engine Aktif" else "Smart Engine Duraklatıldı",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color.White
                            )
                            Text(
                                text = if (systemAccessibilityActive) {
                                    stringResource(R.string.status_system_service_on)
                                } else {
                                    "${state.effectiveProfile.title} · Eşik ≥ ${state.effectiveProfile.autoCloseThreshold}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Switch(
                        checked = engineEnabled,
                        onCheckedChange = onToggleEngine,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = HeroBackgroundDark,
                            checkedTrackColor = HeroAccentMint,
                            uncheckedThumbColor = Color.White,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.28f)
                        ),
                        modifier = Modifier.testTag("engine_toggle_switch")
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    HeroSpecChip(Icons.Rounded.Memory, "Hafıza: ${state.learnedSignatures.size}/200")
                    HeroSpecChip(Icons.Rounded.BatteryStd, "Pil: %${state.deviceContext.batteryPercent}")
                    HeroSpecChip(Icons.Rounded.Bolt, "OCR: ${if (state.ocrFallbackEnabled) "Hazır" else "Kapalı"}")
                }

                Button(
                    onClick = onOpenAccessibilitySettings,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HeroAccentMint,
                        contentColor = HeroBackgroundDark
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_accessibility_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = stringResource(R.string.cd_open_settings),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.open_accessibility_settings),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroSpecChip(icon: ImageVector, label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Color.White.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = HeroAccentMint, modifier = Modifier.size(13.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}

@Composable
private fun SmartStateStripCard(state: MainUiState) {
    val snap = state.stateSnapshot
    val stateColor = when (snap.state) {
        SmartEngineState.TARGET_FOREGROUND -> PriorityOneColor
        SmartEngineState.AD_SUSPECTED, SmartEngineState.GRACE_VERIFY -> PriorityThreeColor
        SmartEngineState.CLOSING_AD -> PriorityTwoColor
        SmartEngineState.REDIRECT_DETECTED, SmartEngineState.RETURNING_TO_TARGET -> MaterialTheme.colorScheme.error
        SmartEngineState.COOLDOWN -> DebounceColor
        SmartEngineState.IDLE -> MaterialTheme.colorScheme.outline
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, stateColor.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Durum Makinesi",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = stateColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = snap.state.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = stateColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Text(
                text = snap.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Profil nedeni: ${state.profileReason} · Niyet: ${state.lastUserIntentSummary}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetricsGrid(stats: EngineStats) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile("Kapatılan", stats.totalClosed.toString(), MaterialTheme.colorScheme.primary, Modifier.weight(1f))
            MetricTile("Hafıza Hızlı", stats.memoryFastHits.toString(), PriorityOneColor, Modifier.weight(1f))
            MetricTile("OCR Yedek", stats.ocrFallbackHits.toString(), DebounceColor, Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile("Yönlendirme", stats.redirectsBlocked.toString(), MaterialTheme.colorScheme.error, Modifier.weight(1f))
            MetricTile("Gözlem Modu", stats.observedCount.toString(), PriorityThreeColor, Modifier.weight(1f))
            MetricTile("Anti-Loop", stats.throttledOrDebounced.toString(), PriorityTwoColor, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = value, style = MaterialTheme.typography.headlineMedium, color = accent)
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SystemServicesControlCard(
    systemAccessibilityActive: Boolean,
    overlayPermissionGranted: Boolean,
    bubbleServiceRunning: Boolean,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleSystemBubble: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Policy, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(22.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sistem Servisleri (Kişisel APK)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = buildString {
                            append("Erişilebilirlik: ")
                            append(if (systemAccessibilityActive) "Açık" else "Kapalı")
                            append(" · Yüzen Baloncuk İzni: ")
                            append(if (overlayPermissionGranted) "Açık" else "Kapalı")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenAccessibilitySettings,
                    modifier = Modifier.weight(1f).testTag("card_open_accessibility_button")
                ) {
                    Text(if (systemAccessibilityActive) "Servis Açık" else "Servisi Aç", maxLines = 1)
                }
                Button(
                    onClick = onToggleSystemBubble,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (bubbleServiceRunning) PriorityOneColor else MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier.weight(1f).testTag("card_toggle_bubble_service_button")
                ) {
                    Text(
                        text = when {
                            !overlayPermissionGranted -> "İzin Ver"
                            bubbleServiceRunning -> "Baloncuk Kapat"
                            else -> "Baloncuk Aç"
                        },
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickScenarioTile(
    scenario: AdScenario,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val badgeColor = when (scenario.expectedPriority) {
        ClosePriority.PRIORITY_1_CORNER_CLICKABLE -> PriorityOneColor
        ClosePriority.PRIORITY_2_CLOSE_SYMBOL -> PriorityTwoColor
        ClosePriority.PRIORITY_3_BACK_FALLBACK -> PriorityThreeColor
    }
    Card(
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("quick_scenario_${scenario.windowSignature}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = RoundedCornerShape(6.dp), color = badgeColor.copy(alpha = 0.16f)) {
                    Text(
                        text = scenario.expectedPriority.code,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            Text(
                text = scenario.shortTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = scenario.markerText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
