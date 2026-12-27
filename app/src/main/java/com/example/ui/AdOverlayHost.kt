package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.detector.AdScenario
import com.example.detector.CloseCorner
import com.example.ui.theme.DebounceColor
import com.example.ui.theme.PriorityOneColor
import com.example.ui.theme.PriorityThreeColor

@Composable
fun AdOverlayHost(
    overlayState: ActiveOverlayState?,
    teachModeActive: Boolean,
    onManualClose: (AdScenario, String?) -> Unit
) {
    BackHandler(enabled = overlayState != null) {
        if (overlayState != null) onManualClose(overlayState.scenario, null)
    }

    AnimatedVisibility(
        visible = overlayState != null && overlayState.stage != OverlayStage.CLOSING,
        enter = fadeIn() + scaleIn(initialScale = 0.94f),
        exit = fadeOut() + scaleOut(targetScale = 0.94f)
    ) {
        if (overlayState == null) return@AnimatedVisibility
        val scenario = overlayState.scenario
        val isMatched = overlayState.stage == OverlayStage.MATCHED
        val isObserving = overlayState.stage == OverlayStage.OBSERVING

        val highlightColor = when {
            teachModeActive -> DebounceColor
            isObserving -> PriorityThreeColor
            else -> PriorityOneColor
        }

        val closeNodeId = overlayState.rootNode.children.firstOrNull()
            ?.children?.firstOrNull { it.isClickable }?.id

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (scenario.isFullScreen) 0.88f else 0.52f))
                .testTag("simulated_ad_overlay")
        ) {
            when (scenario) {
                AdScenario.ADMOB_BANNER -> {
                    BannerAdSurface(
                        overlayState = overlayState,
                        highlightColor = highlightColor,
                        onDismiss = { onManualClose(scenario, closeNodeId) },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    )
                }

                AdScenario.OVERLAY_BOTTOM_LEFT -> {
                    OverlayDialogAdSurface(
                        overlayState = overlayState,
                        highlightColor = highlightColor,
                        onDismiss = { onManualClose(scenario, closeNodeId) },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 20.dp)
                            .widthIn(max = 460.dp)
                    )
                }

                else -> {
                    FullScreenAdSurface(
                        overlayState = overlayState,
                        highlightColor = highlightColor,
                        teachModeActive = teachModeActive,
                        onDismiss = { onManualClose(scenario, closeNodeId) }
                    )
                }
            }

            EngineLiveHudPill(
                overlayState = overlayState,
                teachModeActive = teachModeActive,
                highlightColor = highlightColor,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = if (scenario.isFullScreen) 76.dp else 20.dp, start = 20.dp, end = 20.dp)
            )

            if (!isMatched && overlayState.stage != OverlayStage.SCANNING && scenario == AdScenario.FULLSCREEN_NO_BUTTON) {
                Button(
                    onClick = { onManualClose(scenario, null) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 24.dp)
                        .testTag("overlay_manual_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Geri Dön")
                }
            }
        }
    }
}

@Composable
private fun EngineLiveHudPill(
    overlayState: ActiveOverlayState,
    teachModeActive: Boolean,
    highlightColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.96f),
        border = BorderStroke(1.5.dp, highlightColor.copy(alpha = 0.85f)),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                teachModeActive -> {
                    Icon(
                        imageVector = Icons.Rounded.School,
                        contentDescription = null,
                        tint = DebounceColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Öğretme Modu · Kapatma düğmesine dokunun",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                overlayState.stage == OverlayStage.SCANNING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Hafıza + 6 sinyalli skor hesaplanıyor...",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                overlayState.stage == OverlayStage.MATCHED -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = highlightColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = overlayState.decisionLabel.ifBlank { "Eşleşti, kapatılıyor..." },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                overlayState.stage == OverlayStage.OBSERVING -> {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = null,
                        tint = PriorityThreeColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = overlayState.decisionLabel.ifBlank { "Gözlem modu" },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                else -> {
                    Icon(
                        imageVector = Icons.Rounded.Radar,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = overlayState.decisionLabel.ifBlank { "Manuel kapatma bekliyor" },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun FullScreenAdSurface(
    overlayState: ActiveOverlayState,
    highlightColor: Color,
    teachModeActive: Boolean,
    onDismiss: () -> Unit
) {
    val scenario = overlayState.scenario
    val isHighlighted = overlayState.stage == OverlayStage.MATCHED || teachModeActive

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(16.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer,
            modifier = Modifier.align(
                if (scenario.corner == CloseCorner.TOP_LEFT) Alignment.TopEnd else Alignment.TopStart
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Text(
                    text = scenario.markerText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }

        when (scenario) {
            AdScenario.INTERSTITIAL_LEFT -> CloseCornerButton(
                isHighlighted = isHighlighted,
                highlightColor = highlightColor,
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopStart)
            )
            AdScenario.INTERSTITIAL_RIGHT -> CloseCornerButton(
                isHighlighted = isHighlighted,
                highlightColor = highlightColor,
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd)
            )
            AdScenario.REWARDED_CLOSE_TEXT -> TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .border(
                        width = if (isHighlighted) 3.dp else 1.dp,
                        color = if (isHighlighted) highlightColor else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .testTag("overlay_close_text_button")
            ) {
                Text(
                    text = "Kapat",
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isHighlighted) highlightColor else MaterialTheme.colorScheme.onSurface
                )
            }
            else -> Unit
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(
                    width = if (isHighlighted && scenario == AdScenario.FULLSCREEN_NO_BUTTON) 3.dp else 1.dp,
                    color = if (isHighlighted && scenario == AdScenario.FULLSCREEN_NO_BUTTON) highlightColor else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(24.dp)
                )
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AdsClick,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(30.dp)
                )
            }
            Text(
                text = "Örnek ${scenario.adTypeLabel} Penceresi",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = scenario.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (overlayState.actionNote != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = highlightColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = overlayState.actionNote,
                        style = MaterialTheme.typography.labelMedium,
                        color = highlightColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun BannerAdSurface(
    overlayState: ActiveOverlayState,
    highlightColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHighlighted = overlayState.stage == OverlayStage.MATCHED
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(12.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.5.dp, if (isHighlighted) highlightColor else MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = overlayState.scenario.markerText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Text(
                    text = "Simüle Alt Banner Reklamı",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = overlayState.actionNote ?: "Popup · 1080×360px · sağ üst kapatma düğmesi",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CloseCornerButton(
                isHighlighted = isHighlighted,
                highlightColor = highlightColor,
                onClick = onDismiss
            )
        }
    }
}

@Composable
private fun OverlayDialogAdSurface(
    overlayState: ActiveOverlayState,
    highlightColor: Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHighlighted = overlayState.stage == OverlayStage.MATCHED
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.5.dp, if (isHighlighted) highlightColor else MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .padding(20.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Text(
                    text = overlayState.scenario.markerText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "TYPE_APPLICATION_OVERLAY",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = overlayState.actionNote ?: "Sol alt köşedeki küçük kapatma butonu hedefleniyor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CloseCornerButton(
                isHighlighted = isHighlighted,
                highlightColor = highlightColor,
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
    }
}

@Composable
private fun CloseCornerButton(
    isHighlighted: Boolean,
    highlightColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .border(
                width = if (isHighlighted) 3.dp else 1.dp,
                color = if (isHighlighted) highlightColor else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape
            )
            .background(
                color = if (isHighlighted) highlightColor.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = CircleShape
            )
            .testTag("overlay_close_corner_button")
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = stringResource(R.string.cd_close_ad),
            tint = if (isHighlighted) highlightColor else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp)
        )
    }
}
