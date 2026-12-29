package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AmberTertiaryDark
import com.example.ui.theme.EmeraldContainerLight
import com.example.ui.theme.EmeraldPrimaryLight
import com.example.ui.theme.HeroAccentMint
import com.example.ui.theme.StatusErrorLight
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Uygulama içi Mobizen tarzı yuvarlak yüzen baloncuk önizlemesi.
 * Sürüklenirken altta "X" kapatma hedefi çıkar; üzerine bırakıldığında baloncuk kapanır.
 */
@Composable
fun MobizenPreviewBubble(
    visible: Boolean,
    engineEnabled: Boolean,
    onToggleEnabled: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    var isDragging by remember { mutableStateOf(false) }
    var isOverCloseTarget by remember { mutableStateOf(false) }
    var offsetX by remember { mutableFloatStateOf(-1f) }
    var offsetY by remember { mutableFloatStateOf(-1f) }

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val bubbleSizeDp = 58.dp
    val bubbleSizePx = with(density) { bubbleSizeDp.toPx() }
    val edgeMarginPx = with(density) { 14.dp.toPx() }
    val dismissBottomPadDp = 36.dp
    val dismissSizeDp = 64.dp
    val dismissRadiusPx = with(density) { 80.dp.toPx() }

    val bubbleAlpha by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0.9f,
        label = "mobizen_bubble_alpha"
    )
    val closeScale by animateFloatAsState(
        targetValue = if (isOverCloseTarget) 1.24f else 1f,
        label = "mobizen_close_scale"
    )

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val topMinPx = with(density) { 72.dp.toPx() }
        val bottomMaxPx = with(density) { (maxHeight - bubbleSizeDp - 24.dp).toPx() }.coerceAtLeast(topMinPx)

        val closeCenterX = maxW / 2f
        val closeCenterY = maxH - with(density) { (dismissBottomPadDp + dismissSizeDp / 2).toPx() }

        if (offsetX < 0f) offsetX = (maxW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        if (offsetY < 0f) offsetY = (maxH * 0.72f).coerceIn(topMinPx, bottomMaxPx)

        // Alt ortadaki Mobizen X kapatma dairesi (baloncuğu kapatmak için sürükle)
        AnimatedVisibility(
            visible = isDragging,
            enter = fadeIn() + scaleIn(initialScale = 0.7f),
            exit = fadeOut() + scaleOut(targetScale = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = dismissBottomPadDp)
        ) {
            Surface(
                modifier = Modifier
                    .size(dismissSizeDp)
                    .scale(closeScale)
                    .testTag("bubble_dismiss_target"),
                shape = CircleShape,
                color = if (isOverCloseTarget) StatusErrorLight else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                border = BorderStroke(
                    width = if (isOverCloseTarget) 3.dp else 2.dp,
                    color = Color.White.copy(alpha = if (isOverCloseTarget) 1f else 0.75f)
                ),
                shadowElevation = 10.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.cd_dismiss_bubble),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        val bubbleGradient = if (engineEnabled) {
            Brush.linearGradient(listOf(EmeraldPrimaryLight, Color(0xFF004D3F)))
        } else {
            Brush.linearGradient(listOf(Color(0xFF455550), Color(0xFF2B3834)))
        }
        val ringColor = if (engineEnabled) EmeraldContainerLight else Color.White.copy(alpha = 0.55f)
        val dotColor = if (engineEnabled) HeroAccentMint else AmberTertiaryDark

        // Yuvarlak Mobizen tarzı baloncuk
        Box(
            modifier = Modifier
                .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                .size(bubbleSizeDp)
                .alpha(bubbleAlpha)
                .shadow(elevation = 10.dp, shape = CircleShape)
                .background(bubbleGradient, shape = CircleShape)
                .border(2.5.dp, ringColor, CircleShape)
                .pointerInput(maxW, maxH) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            isOverCloseTarget = false
                        },
                        onDragEnd = {
                            val shouldDismiss = isOverCloseTarget
                            isDragging = false
                            isOverCloseTarget = false
                            if (shouldDismiss) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onDismiss()
                            } else {
                                offsetX = if (offsetX + bubbleSizePx / 2f < maxW / 2f) {
                                    edgeMarginPx
                                } else {
                                    (maxW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
                                }
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                            isOverCloseTarget = false
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val nextX = (offsetX + dragAmount.x).coerceIn(edgeMarginPx, (maxW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx))
                            val nextY = (offsetY + dragAmount.y).coerceIn(topMinPx, bottomMaxPx + with(density) { 10.dp.toPx() })
                            val cx = nextX + bubbleSizePx / 2f
                            val cy = nextY + bubbleSizePx / 2f
                            val hovering = hypot(cx - closeCenterX, cy - closeCenterY) <= dismissRadiusPx
                            if (hovering != isOverCloseTarget) {
                                isOverCloseTarget = hovering
                                if (hovering) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            if (hovering) {
                                offsetX = closeCenterX - bubbleSizePx / 2f
                                offsetY = closeCenterY - bubbleSizePx / 2f
                            } else {
                                offsetX = nextX
                                offsetY = nextY
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onToggleEnabled() })
                }
                .testTag("floating_control_bubble"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (engineEnabled) Icons.Rounded.SkipNext else Icons.Rounded.Pause,
                contentDescription = stringResource(R.string.cd_shield_status),
                tint = Color.White,
                modifier = Modifier.size(30.dp)
            )
            // Üst sağ canlı durum noktası
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 3.dp)
                    .size(12.dp)
                    .background(dotColor, CircleShape)
                    .border(1.5.dp, Color(0xFF070F0D), CircleShape)
            )
        }
    }
}
