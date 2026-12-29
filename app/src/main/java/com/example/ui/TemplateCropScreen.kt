package com.example.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.HeroAccentMint
import com.example.ui.theme.HeroBackgroundDark
import com.example.vision.TemplateKind
import kotlin.math.abs
import kotlin.math.min

/**
 * Kullanıcının ekran görüntüsü (canlı yakalanan veya galeriden seçilen) üzerinde
 * sürükleyip boyutlandırılabilir kutuyla "1 Çark", "2 Ücretsiz" veya "3 X / Kapat"
 * şablonu kırpmasını sağlayan tam ekran editör.
 */
@Composable
fun TemplateCropScreen(
    sourceBitmap: Bitmap,
    initialKind: TemplateKind = TemplateKind.CLOSE_X,
    onSave: (kind: TemplateKind, cropped: Bitmap, srcW: Int, srcH: Int) -> Unit,
    onCancel: () -> Unit
) {
    BackHandler(onBack = onCancel)

    var selectedKind by remember { mutableStateOf(initialKind) }
    val density = LocalDensity.current

    // Görsel üstünde normalize kırpma kutusu (0f..1f)
    var leftF by remember(initialKind) {
        mutableFloatStateOf(
            when (initialKind) {
                TemplateKind.WHEEL -> 0.88f
                TemplateKind.FREE -> 0.68f
                TemplateKind.CLOSE_X -> 0.82f
                TemplateKind.CLAIM -> 0.30f
            }
        )
    }
    var topF by remember(initialKind) {
        mutableFloatStateOf(
            when (initialKind) {
                TemplateKind.WHEEL -> 0.12f
                TemplateKind.FREE -> 0.85f
                TemplateKind.CLOSE_X -> 0.04f
                TemplateKind.CLAIM -> 0.65f
            }
        )
    }
    var rightF by remember(initialKind) {
        mutableFloatStateOf(
            when (initialKind) {
                TemplateKind.WHEEL -> 0.99f
                TemplateKind.FREE -> 0.88f
                TemplateKind.CLOSE_X -> 0.96f
                TemplateKind.CLAIM -> 0.70f
            }
        )
    }
    var bottomF by remember(initialKind) {
        mutableFloatStateOf(
            when (initialKind) {
                TemplateKind.WHEEL -> 0.28f
                TemplateKind.FREE -> 0.97f
                TemplateKind.CLOSE_X -> 0.20f
                TemplateKind.CLAIM -> 0.85f
            }
        )
    }

    val croppedPreview = remember(sourceBitmap, leftF, topF, rightF, bottomF) {
        runCatching {
            val sx = (leftF * sourceBitmap.width).toInt().coerceIn(0, sourceBitmap.width - 8)
            val sy = (topF * sourceBitmap.height).toInt().coerceIn(0, sourceBitmap.height - 8)
            val sw = ((rightF - leftF) * sourceBitmap.width).toInt().coerceIn(8, sourceBitmap.width - sx)
            val sh = ((bottomF - topF) * sourceBitmap.height).toInt().coerceIn(8, sourceBitmap.height - sy)
            Bitmap.createBitmap(sourceBitmap, sx, sy, sw, sh)
        }.getOrNull()
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF060B0A)),
        color = Color(0xFF060B0A)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // Üst Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = onCancel, modifier = Modifier.testTag("btn_crop_cancel")) {
                        Icon(Icons.Rounded.Close, contentDescription = "İptal", tint = Color.White)
                    }
                    Column {
                        Text(
                            text = "Ekrandan Hedef Kırp",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Text(
                            text = "Kutuyu sürükleyin veya köşelerden boyutlandırın",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }
                }
            }

            // Tür Seçici
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TemplateKind.entries.forEach { kind ->
                    val active = selectedKind == kind
                    FilterChip(
                        selected = active,
                        onClick = {
                            selectedKind = kind
                            when (kind) {
                                TemplateKind.WHEEL -> {
                                    leftF = 0.88f; topF = 0.12f; rightF = 0.99f; bottomF = 0.28f
                                }
                                TemplateKind.FREE -> {
                                    leftF = 0.68f; topF = 0.85f; rightF = 0.88f; bottomF = 0.97f
                                }
                                TemplateKind.CLOSE_X -> {
                                    leftF = 0.82f; topF = 0.04f; rightF = 0.96f; bottomF = 0.20f
                                }
                                TemplateKind.CLAIM -> {
                                    leftF = 0.30f; topF = 0.65f; rightF = 0.70f; bottomF = 0.85f
                                }
                            }
                        },
                        label = { Text(kind.label, style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = HeroAccentMint,
                            selectedLabelColor = HeroBackgroundDark,
                            containerColor = Color.White.copy(alpha = 0.10f),
                            labelColor = Color.White
                        ),
                        modifier = Modifier.testTag("chip_crop_${kind.key}")
                    )
                }
            }

            // Kırpma Tuvali
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val imgAspect = sourceBitmap.width.toFloat() / sourceBitmap.height.toFloat().coerceAtLeast(1f)
                val fitScale = min(boxW / sourceBitmap.width.toFloat(), boxH / sourceBitmap.height.toFloat())
                val dispW = sourceBitmap.width * fitScale
                val dispH = sourceBitmap.height * fitScale
                val dispLeft = (boxW - dispW) / 2f
                val dispTop = (boxH - dispH) / 2f
                val handleRadiusPx = with(density) { 26.dp.toPx() }
                val minFrac = 0.025f

                val imgBitmap = remember(sourceBitmap) { sourceBitmap.asImageBitmap() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(dispW, dispH, dispLeft, dispTop) {
                            var mode = 0 // 0=none, 1=move, 2=TL, 3=TR, 4=BL, 5=BR
                            detectDragGestures(
                                onDragStart = { start ->
                                    val cL = dispLeft + leftF * dispW
                                    val cT = dispTop + topF * dispH
                                    val cR = dispLeft + rightF * dispW
                                    val cB = dispTop + bottomF * dispH
                                    mode = when {
                                        abs(start.x - cL) <= handleRadiusPx && abs(start.y - cT) <= handleRadiusPx -> 2
                                        abs(start.x - cR) <= handleRadiusPx && abs(start.y - cT) <= handleRadiusPx -> 3
                                        abs(start.x - cL) <= handleRadiusPx && abs(start.y - cB) <= handleRadiusPx -> 4
                                        abs(start.x - cR) <= handleRadiusPx && abs(start.y - cB) <= handleRadiusPx -> 5
                                        start.x in cL..cR && start.y in cT..cB -> 1
                                        else -> {
                                            // Boş alana dokunup sürüklerse kutuyu oraya taşı
                                            val curW = (rightF - leftF).coerceAtLeast(0.08f)
                                            val curH = (bottomF - topF).coerceAtLeast(0.08f)
                                            val nx = ((start.x - dispLeft) / dispW).coerceIn(0f, 1f)
                                            val ny = ((start.y - dispTop) / dispH).coerceIn(0f, 1f)
                                            leftF = (nx - curW / 2f).coerceIn(0f, 1f - curW)
                                            topF = (ny - curH / 2f).coerceIn(0f, 1f - curH)
                                            rightF = leftF + curW
                                            bottomF = topF + curH
                                            1
                                        }
                                    }
                                },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val dfx = drag.x / dispW.coerceAtLeast(1f)
                                    val dfy = drag.y / dispH.coerceAtLeast(1f)
                                    when (mode) {
                                        1 -> {
                                            val w = rightF - leftF
                                            val h = bottomF - topF
                                            leftF = (leftF + dfx).coerceIn(0f, 1f - w)
                                            topF = (topF + dfy).coerceIn(0f, 1f - h)
                                            rightF = leftF + w
                                            bottomF = topF + h
                                        }
                                        2 -> {
                                            leftF = (leftF + dfx).coerceIn(0f, rightF - minFrac)
                                            topF = (topF + dfy).coerceIn(0f, bottomF - minFrac)
                                        }
                                        3 -> {
                                            rightF = (rightF + dfx).coerceIn(leftF + minFrac, 1f)
                                            topF = (topF + dfy).coerceIn(0f, bottomF - minFrac)
                                        }
                                        4 -> {
                                            leftF = (leftF + dfx).coerceIn(0f, rightF - minFrac)
                                            bottomF = (bottomF + dfy).coerceIn(topF + minFrac, 1f)
                                        }
                                        5 -> {
                                            rightF = (rightF + dfx).coerceIn(leftF + minFrac, 1f)
                                            bottomF = (bottomF + dfy).coerceIn(topF + minFrac, 1f)
                                        }
                                    }
                                },
                                onDragEnd = { mode = 0 },
                                onDragCancel = { mode = 0 }
                            )
                        }
                ) {
                    Image(
                        bitmap = imgBitmap,
                        contentDescription = "Kırpılacak ekran görüntüsü",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cL = dispLeft + leftF * dispW
                        val cT = dispTop + topF * dispH
                        val cR = dispLeft + rightF * dispW
                        val cB = dispTop + bottomF * dispH
                        val dimColor = Color.Black.copy(alpha = 0.56f)

                        // Karartma maskesi
                        drawRect(dimColor, Offset(dispLeft, dispTop), Size(dispW, (cT - dispTop).coerceAtLeast(0f)))
                        drawRect(dimColor, Offset(dispLeft, cB), Size(dispW, (dispTop + dispH - cB).coerceAtLeast(0f)))
                        drawRect(dimColor, Offset(dispLeft, cT), Size((cL - dispLeft).coerceAtLeast(0f), (cB - cT).coerceAtLeast(0f)))
                        drawRect(dimColor, Offset(cR, cT), Size((dispLeft + dispW - cR).coerceAtLeast(0f), (cB - cT).coerceAtLeast(0f)))

                        // Kırpma çerçevesi
                        drawRect(
                            color = HeroAccentMint,
                            topLeft = Offset(cL, cT),
                            size = Size((cR - cL).coerceAtLeast(1f), (cB - cT).coerceAtLeast(1f)),
                            style = Stroke(width = 3.dp.toPx())
                        )

                        // Köşe tutamaçları
                        val r = 9.dp.toPx()
                        listOf(
                            Offset(cL, cT),
                            Offset(cR, cT),
                            Offset(cL, cB),
                            Offset(cR, cB)
                        ).forEach { corner ->
                            drawCircle(color = HeroAccentMint, radius = r, center = corner)
                            drawCircle(color = Color.White, radius = r * 0.45f, center = corner)
                        }
                    }

                    // İpucu etiketi (sol alt küçük)
                    if (imgAspect > 0f) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "Sadece ikonu/butonu sıkıca çerçeveleyin",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Alt Önizleme + Kaydet
            Surface(
                color = Color(0xFF0E1816),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                border = BorderStroke(1.dp, HeroAccentMint.copy(alpha = 0.28f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        if (croppedPreview != null) {
                            Image(
                                bitmap = remember(croppedPreview) { croppedPreview.asImageBitmap() },
                                contentDescription = "Kırpılan önizleme",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Rounded.Crop, contentDescription = null, tint = HeroAccentMint)
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedKind.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White
                        )
                        Text(
                            text = croppedPreview?.let { "${it.width}×${it.height} px · ekranda görünce oto tıklar" }
                                ?: "Alan seçin",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                    }

                    Button(
                        onClick = {
                            croppedPreview?.let { bmp ->
                                onSave(selectedKind, bmp, sourceBitmap.width, sourceBitmap.height)
                            }
                        },
                        enabled = croppedPreview != null,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HeroAccentMint,
                            contentColor = HeroBackgroundDark
                        ),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("btn_crop_save")
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Kaydet", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
