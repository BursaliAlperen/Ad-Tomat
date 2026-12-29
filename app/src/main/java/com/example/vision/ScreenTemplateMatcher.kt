package com.example.vision

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class TemplateKind(val key: String, val label: String, val allowMultiple: Boolean) {
    WHEEL("wheel", "1 Çark", false),
    FREE("free", "2 Ücretsiz", false),
    CLOSE_X("close_x", "3 X / Kapat", true),
    CLAIM("claim", "4 Dokun ve Al", false)
}

data class MatchResult(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val score: Float,
    val label: String
)

/**
 * Pure Kotlin ARGB piksel tamponu — birim testlerde Android donanımı olmadan da çalışır.
 */
class PixelBuffer(
    val width: Int,
    val height: Int,
    val argb: IntArray
) {
    val luma: FloatArray = FloatArray(width * height) { idx ->
        val c = argb[idx]
        val r = (c ushr 16) and 0xFF
        val g = (c ushr 8) and 0xFF
        val b = c and 0xFF
        0.299f * r + 0.587f * g + 0.114f * b
    }

    fun meanRgb(): FloatArray {
        if (argb.isEmpty()) return floatArrayOf(0f, 0f, 0f)
        var sr = 0.0
        var sg = 0.0
        var sb = 0.0
        val step = max(1, argb.size / 400)
        var count = 0
        var i = 0
        while (i < argb.size) {
            val c = argb[i]
            sr += (c ushr 16) and 0xFF
            sg += (c ushr 8) and 0xFF
            sb += c and 0xFF
            count++
            i += step
        }
        return floatArrayOf((sr / count).toFloat(), (sg / count).toFloat(), (sb / count).toFloat())
    }

    companion object {
        fun fromBitmap(bitmap: Bitmap, maxLongSide: Int = 0): PixelBuffer {
            val src = if (maxLongSide > 0 && max(bitmap.width, bitmap.height) > maxLongSide) {
                val scale = maxLongSide.toFloat() / max(bitmap.width, bitmap.height).toFloat()
                val nw = (bitmap.width * scale).toInt().coerceAtLeast(1)
                val nh = (bitmap.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, nw, nh, true)
            } else {
                bitmap
            }
            val pixels = IntArray(src.width * src.height)
            src.getPixels(pixels, 0, src.width, 0, 0, src.width, src.height)
            if (src !== bitmap) src.recycle()
            return PixelBuffer(
                width = if (src !== bitmap) (bitmap.width * (maxLongSide.toFloat() / max(bitmap.width, bitmap.height))).toInt().coerceAtLeast(1) else bitmap.width,
                height = if (src !== bitmap) (bitmap.height * (maxLongSide.toFloat() / max(bitmap.width, bitmap.height))).toInt().coerceAtLeast(1) else bitmap.height,
                argb = pixels
            ).let {
                // Güvenli: gerçek ölçü src üzerinden zaten alındı
                if (pixels.size != it.width * it.height) {
                    val scale = maxLongSide.toFloat() / max(bitmap.width, bitmap.height).toFloat()
                    val rw = (bitmap.width * scale).toInt().coerceAtLeast(1)
                    val rh = pixels.size / rw
                    PixelBuffer(rw, rh.coerceAtLeast(1), pixels)
                } else {
                    it
                }
            }
        }

        fun fromBitmapExact(bitmap: Bitmap, targetW: Int, targetH: Int): PixelBuffer {
            val w = targetW.coerceAtLeast(1)
            val h = targetH.coerceAtLeast(1)
            val src = if (bitmap.width == w && bitmap.height == h) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            }
            val pixels = IntArray(src.width * src.height)
            src.getPixels(pixels, 0, src.width, 0, 0, src.width, src.height)
            val result = PixelBuffer(src.width, src.height, pixels)
            if (src !== bitmap) src.recycle()
            return result
        }
    }
}

/**
 * Gerçek ekran görüntüsü (AccessibilityService.takeScreenshot) üzerinde:
 * 1) Kullanıcının kırptığı şablonları (Çark, Ücretsiz, X) hızlı NCC + renk benzerliği ile bulur.
 * 2) Şablon olmadan da ekranın herhangi bir yerindeki yüksek kontrastlı X / × / ✕ şekillerini otomatik tespit eder.
 */
object ScreenTemplateMatcher {

    /**
     * Ekran görüntüsünü küçülterek şablon arar ve koordinatları ORİJİNAL ekran pikselinde döndürür.
     */
    fun findTemplateInScreen(
        screen: PixelBuffer,
        template: PixelBuffer,
        templateSourceScreenW: Int,
        templateSourceScreenH: Int,
        threshold: Float = 0.76f,
        label: String = "Şablon",
        searchCornersOnly: Boolean = false,
        allowMultiScale: Boolean = false
    ): MatchResult? {
        if (screen.width < 16 || screen.height < 16 || template.width < 6 || template.height < 6) {
            return null
        }

        // Şablonu ekran ölçeğine göre ORANTILI ayarla (farklı en-boy oranlarında esnetme yapma)
        val uniformBaseScale = if (templateSourceScreenW > 0 && templateSourceScreenH > 0) {
            val sx = screen.width.toFloat() / templateSourceScreenW.toFloat()
            val sy = screen.height.toFloat() / templateSourceScreenH.toFloat()
            min(sx, sy)
        } else if (templateSourceScreenW > 0) {
            screen.width.toFloat() / templateSourceScreenW.toFloat()
        } else if (templateSourceScreenH > 0) {
            screen.height.toFloat() / templateSourceScreenH.toFloat()
        } else {
            1f
        }
        val baseScaleX = uniformBaseScale
        val baseScaleY = uniformBaseScale

        val scaleMultipliers = if (allowMultiScale) {
            val isLegacyMaxSide = max(template.width, template.height) == 160 && templateSourceScreenW <= 0
            if (isLegacyMaxSide) {
                listOf(1.0f, 1.45f, 1.90f, 2.35f, 0.80f)
            } else if (templateSourceScreenW <= 0 && templateSourceScreenH <= 0) {
                // Önceden kırpılmış küçük görseller için geniş ölçek aralığı
                listOf(1.0f, 0.75f, 0.58f, 0.45f, 1.25f)
            } else {
                listOf(1.0f, 0.85f, 1.15f, 0.72f, 1.32f)
            }
        } else {
            listOf(1.0f)
        }

        val regions = if (searchCornersOnly) {
            cornerRegions(screen.width, screen.height, xFrac = 0.30f, yFrac = 0.32f)
        } else {
            listOf(intArrayOf(0, 0, screen.width, screen.height))
        }

        var best: MatchResult? = null
        for (mult in scaleMultipliers) {
            val expectedTw = (template.width * baseScaleX * mult).toInt()
            val expectedTh = (template.height * baseScaleY * mult).toInt()
            if (expectedTw < 8 || expectedTh < 8 || expectedTw >= screen.width - 2 || expectedTh >= screen.height - 2) {
                continue
            }
            val resizedTemplate = if (expectedTw == template.width && expectedTh == template.height) {
                template
            } else {
                resizeBilinear(template, expectedTw, expectedTh)
            }
            for (reg in regions) {
                val hit = findTemplate(
                    screen = screen,
                    template = resizedTemplate,
                    region = reg,
                    threshold = threshold,
                    label = label
                )
                if (hit != null && (best == null || hit.score > best.score)) {
                    best = hit
                    if (best.score >= 0.92f) return best
                }
            }
        }
        return best
    }

    /**
     * Kaba-ince (coarse-to-fine) gri tonlama NCC + renk ortalaması kontrolü.
     */
    fun findTemplate(
        screen: PixelBuffer,
        template: PixelBuffer,
        region: IntArray? = null,
        threshold: Float = 0.76f,
        label: String = "Şablon"
    ): MatchResult? {
        val tw = template.width
        val th = template.height
        if (tw > screen.width || th > screen.height || tw < 4 || th < 4) return null

        val minX = (region?.getOrNull(0) ?: 0).coerceIn(0, screen.width - tw)
        val minY = (region?.getOrNull(1) ?: 0).coerceIn(0, screen.height - th)
        val maxX = ((region?.getOrNull(2) ?: screen.width) - tw).coerceIn(minX, screen.width - tw)
        val maxY = ((region?.getOrNull(3) ?: screen.height) - th).coerceIn(minY, screen.height - th)

        // Şablon istatistikleri (şeffaf arka plan pikselleri alpha < 128 yok sayılır!)
        val sampleStep = max(1, min(tw, th) / 14)
        val sampleOffsetsX = ArrayList<Int>()
        val sampleOffsetsY = ArrayList<Int>()
        val tmplVals = ArrayList<Float>()
        var tSum = 0.0
        var y = 0
        while (y < th) {
            var x = 0
            while (x < tw) {
                val idx = y * tw + x
                val alpha = (template.argb[idx] ushr 24) and 0xFF
                if (alpha >= 128) {
                    sampleOffsetsX.add(x)
                    sampleOffsetsY.add(y)
                    val v = template.luma[idx]
                    tmplVals.add(v)
                    tSum += v
                }
                x += sampleStep
            }
            y += sampleStep
        }
        val n = tmplVals.size
        if (n < 9) return null
        val tMean = (tSum / n).toFloat()
        var tVar = 0.0
        val tCentered = FloatArray(n)
        for (i in 0 until n) {
            val d = tmplVals[i] - tMean
            tCentered[i] = d
            tVar += d * d
        }
        if (tVar < 25.0) return null // tamamen düz renk şablon reddedilir
        val tNorm = sqrt(tVar).toFloat()
        // Renk ortalamasını da sadece opak piksellerden al
        var tSr = 0.0; var tSg = 0.0; var tSb = 0.0
        for (i in 0 until n) {
            val c = template.argb[sampleOffsetsY[i] * tw + sampleOffsetsX[i]]
            tSr += (c ushr 16) and 0xFF
            tSg += (c ushr 8) and 0xFF
            tSb += c and 0xFF
        }
        val tmplMeanRgb = floatArrayOf((tSr / n).toFloat(), (tSg / n).toFloat(), (tSb / n).toFloat())

        fun evalAt(sx: Int, sy: Int): Float {
            var sSum = 0.0
            val sVals = FloatArray(n)
            for (i in 0 until n) {
                val px = sx + sampleOffsetsX[i]
                val py = sy + sampleOffsetsY[i]
                val v = screen.luma[py * screen.width + px]
                sVals[i] = v
                sSum += v
            }
            val sMean = (sSum / n).toFloat()
            var num = 0.0
            var sVar = 0.0
            for (i in 0 until n) {
                val d = sVals[i] - sMean
                num += d * tCentered[i]
                sVar += d * d
            }
            if (sVar < 16.0) return 0f
            val ncc = (num / (sqrt(sVar) * tNorm)).toFloat()
            if (ncc < threshold - 0.05f) return ncc

            // Renk koruma (yeşil ÜCRETSİZ / renkli Çark yanlış gri alana yapışmasın)
            var sr = 0.0
            var sg = 0.0
            var sb = 0.0
            val colorStride = max(1, n / 24)
            var cc = 0
            var i = 0
            while (i < n) {
                val c = screen.argb[(sy + sampleOffsetsY[i]) * screen.width + (sx + sampleOffsetsX[i])]
                sr += (c ushr 16) and 0xFF
                sg += (c ushr 8) and 0xFF
                sb += c and 0xFF
                cc++
                i += colorStride
            }
            val dr = abs((sr / cc).toFloat() - tmplMeanRgb[0])
            val dg = abs((sg / cc).toFloat() - tmplMeanRgb[1])
            val db = abs((sb / cc).toFloat() - tmplMeanRgb[2])
            val avgColorDiff = (dr + dg + db) / 3f
            val colorPenalty = (avgColorDiff / 180f).coerceIn(0f, 0.35f)
            return ncc - colorPenalty * 0.45f
        }

        // İnce X çizgilerinin kaba adımda atlanmaması için coarseStep en fazla 3 piksel
        val coarseStep = max(1, min(tw, th) / 10).coerceAtMost(3)
        var bestScore = -1f
        var bestX = minX
        var bestY = minY

        var sy = minY
        while (sy <= maxY) {
            var sx = minX
            while (sx <= maxX) {
                val sc = evalAt(sx, sy)
                if (sc > bestScore) {
                    bestScore = sc
                    bestX = sx
                    bestY = sy
                }
                sx += coarseStep
            }
            sy += coarseStep
        }

        // İnce arama (coarse en iyisinin çevresinde piksel piksel)
        val rMinX = (bestX - coarseStep).coerceAtLeast(minX)
        val rMaxX = (bestX + coarseStep).coerceAtMost(maxX)
        val rMinY = (bestY - coarseStep).coerceAtLeast(minY)
        val rMaxY = (bestY + coarseStep).coerceAtMost(maxY)
        for (ry in rMinY..rMaxY) {
            for (rx in rMinX..rMaxX) {
                val sc = evalAt(rx, ry)
                if (sc > bestScore) {
                    bestScore = sc
                    bestX = rx
                    bestY = ry
                }
            }
        }

        return if (bestScore >= threshold) {
            MatchResult(
                x = bestX + tw / 2,
                y = bestY + th / 2,
                width = tw,
                height = th,
                score = bestScore.coerceIn(0f, 1f),
                label = label
            )
        } else {
            null
        }
    }

    /**
     * Şablon olmadan da reklamların 4 köşesindeki belirgin X / × / ✕ şeklini (koyu üstünde beyaz
     * veya açık üstünde koyu/gri) iki çapraz çizgi ve 4 boş ara bölge karşıtlığıyla otomatik bulur.
     * Öncelik: Sağ üst → Sol üst → Sol alt → Sağ alt.
     */
    fun findAutoCloseXInCorners(
        screen: PixelBuffer,
        allowBottomLeftArrow: Boolean = false
    ): MatchResult? {
        val w = screen.width
        val h = screen.height
        if (w < 80 || h < 80) return null

        val regions = cornerRegions(w, h, xFrac = 0.22f, yFrac = 0.24f)
        val minDim = min(w, h)
        // Köşe X ikonu tipik olarak kısa kenarın %1.2..%5.5 büyüklüğündedir (4px Play/AppLovin X dahil)
        val candidateRadii = linkedSetOf(
            4,
            5,
            6,
            (minDim * 0.018f).toInt().coerceAtLeast(7),
            (minDim * 0.024f).toInt().coerceAtLeast(9),
            (minDim * 0.032f).toInt().coerceAtLeast(11)
        ).toList()

        for ((regionIndex, reg) in regions.withIndex()) {
            val rLeft = reg[0]
            val rTop = reg[1]
            val rRight = reg[2]
            val rBottom = reg[3]
            var bestInCorner: MatchResult? = null

            for (radius in candidateRadii) {
                val step = if (radius <= 6) 1 else max(2, radius / 3)
                var cy = rTop + radius + 1
                while (cy < rBottom - radius - 1) {
                    var cx = rLeft + radius + 1
                    while (cx < rRight - radius - 1) {
                        val score = scoreCrossGlyph(screen, cx, cy, radius)
                        if (score >= 0.86f && (bestInCorner == null || score > bestInCorner.score)) {
                            val cornerName = when (regionIndex) {
                                0 -> "Sağ Üst"
                                1 -> "Sol Üst"
                                2 -> "Sol Alt"
                                else -> "Sağ Alt"
                            }
                            bestInCorner = MatchResult(
                                x = cx,
                                y = cy,
                                width = radius * 2,
                                height = radius * 2,
                                score = score,
                                label = "Oto-X ($cornerName)"
                            )
                        }
                        cx += step
                    }
                    cy += step
                }
            }
            if (bestInCorner != null) {
                return bestInCorner
            }
        }

        // Sadece doğrulanmış reklam penceresindeyken Google reklamları alt-bar SOL ALT "←" okunu ara!
        // Sol üst oyun geri butonu (ör: ŞANSLI ÇARK "←") ASLA tıklanmaz.
        if (allowBottomLeftArrow) {
            val bottomLeft = regions[2]
            val arrowR = (minDim * 0.018f).toInt().coerceAtLeast(5)
            var cy = bottomLeft[1] + arrowR + 2
            while (cy < bottomLeft[3] - arrowR - 2) {
                var cx = bottomLeft[0] + arrowR + 2
                while (cx < bottomLeft[2] - arrowR - 2) {
                    val arrowScore = scoreLeftArrowGlyph(screen, cx, cy, arrowR)
                    if (arrowScore >= 0.80f) {
                        return MatchResult(
                            x = cx,
                            y = cy,
                            width = arrowR * 2,
                            height = arrowR * 2,
                            score = arrowScore,
                            label = "Oto-Ok ← (Sol Alt)"
                        )
                    }
                    cx += 3
                }
                cy += 3
            }
        }
        return null
    }

    /**
     * Google Play Store mini penceresi gibi ekran ortasında açılan dialog kartının
     * sağ üst bölgesindeki "X" ikonunu (ör: tabletlerde x≈0.74, y≈0.26) bulur.
     */
    fun findCenterPopupCloseX(screen: PixelBuffer): MatchResult? {
        val w = screen.width
        val h = screen.height
        if (w < 80 || h < 80) return null

        val rLeft = (w * 0.56f).toInt().coerceIn(0, w - 1)
        val rRight = (w * 0.90f).toInt().coerceIn(rLeft + 1, w)
        val rTop = (h * 0.14f).toInt().coerceIn(0, h - 1)
        val rBottom = (h * 0.44f).toInt().coerceIn(rTop + 1, h)
        val minDim = min(w, h)
        val candidateRadii = linkedSetOf(
            4,
            (minDim * 0.012f).toInt().coerceAtLeast(5),
            (minDim * 0.016f).toInt().coerceAtLeast(7),
            (minDim * 0.022f).toInt().coerceAtLeast(9),
            (minDim * 0.028f).toInt().coerceAtLeast(11)
        ).toList()

        var best: MatchResult? = null
        for (radius in candidateRadii) {
            val step = if (radius <= 6) 1 else max(2, radius / 3)
            var cy = rTop + radius + 1
            while (cy < rBottom - radius - 1) {
                var cx = rLeft + radius + 1
                while (cx < rRight - radius - 1) {
                    val score = scorePopupCrossGlyph(screen, cx, cy, radius)
                    if (score >= 0.68f && (best == null || score > best.score)) {
                        best = MatchResult(
                            x = cx,
                            y = cy,
                            width = radius * 2,
                            height = radius * 2,
                            score = score,
                            label = "Popup-X (Play)"
                        )
                    }
                    cx += step
                }
                cy += step
            }
        }
        return best
    }

    /**
     * Şablon eşleşmediğinde ve köşelerde bulunamadığında EKRANIN HERHANGİ bir yerindeki
     * (orta, kenar, üst-orta, alt-orta dahil) yüksek kontrastlı X / × / ✕ kapatma butonunu bulur.
     * Yanlış tıklamayı önlemek için sıkı eşik (0.88f) ve birebir merkez kontrast ön elemesi kullanır.
     */
    fun findAutoCloseXAnywhere(screen: PixelBuffer): MatchResult? {
        val w = screen.width
        val h = screen.height
        if (w < 80 || h < 80) return null

        val luma = screen.luma
        val minDim = min(w, h)
        val candidateRadii = linkedSetOf(
            4,
            (minDim * 0.012f).toInt().coerceAtLeast(5),
            (minDim * 0.017f).toInt().coerceAtLeast(7),
            (minDim * 0.024f).toInt().coerceAtLeast(10),
            (minDim * 0.032f).toInt().coerceAtLeast(13)
        ).toList()

        var best: MatchResult? = null
        for (radius in candidateRadii) {
            val g1 = max(2, (radius * 0.65f + 0.5f).toInt())
            val g2 = max(g1 + 1, (radius * 0.92f + 0.5f).toInt())
            val margin = max(radius, g2) + 1
            if (margin * 2 >= w || margin * 2 >= h) continue
            val step = if (radius <= 6) 1 else 2

            var cy = margin
            val maxY = h - margin
            val maxX = w - margin
            while (cy < maxY) {
                val rowMid = cy * w
                val rowTop = (cy - g1) * w
                val rowBot = (cy + g1) * w
                var cx = margin
                while (cx < maxX) {
                    val bgInner = (luma[rowTop + cx] + luma[rowBot + cx] +
                        luma[rowMid + cx - g1] + luma[rowMid + cx + g1]) * 0.25f
                    if (abs(luma[rowMid + cx] - bgInner) >= 38f) {
                        val score = scoreCrossGlyph(screen, cx, cy, radius)
                        if (score >= 0.72f) {
                            var localBestScore = score
                            var localBestX = cx
                            var localBestY = cy
                            if (step > 1) {
                                for (dy in -1..1) {
                                    val ry = cy + dy
                                    if (ry < margin || ry >= maxY) continue
                                    for (dx in -1..1) {
                                        if (dx == 0 && dy == 0) continue
                                        val rx = cx + dx
                                        if (rx < margin || rx >= maxX) continue
                                        val rs = scoreCrossGlyph(screen, rx, ry, radius)
                                        if (rs > localBestScore) {
                                            localBestScore = rs
                                            localBestX = rx
                                            localBestY = ry
                                        }
                                    }
                                }
                            }
                            if (localBestScore >= 0.88f && (best == null || localBestScore > best.score)) {
                                best = MatchResult(
                                    x = localBestX,
                                    y = localBestY,
                                    width = radius * 2,
                                    height = radius * 2,
                                    score = localBestScore,
                                    label = "Oto-X (Tüm Ekran)"
                                )
                                if (best.score >= 0.96f) return best
                            }
                        }
                    }
                    cx += step
                }
                cy += step
            }
        }
        return best
    }

    private fun scoreLeftArrowGlyph(screen: PixelBuffer, cx: Int, cy: Int, r: Int): Float {
        val w = screen.width
        val h = screen.height
        if (cx - r - 1 < 0 || cx + r + 1 >= w || cy - r - 1 < 0 || cy + r + 1 >= h) return 0f
        val luma = screen.luma
        fun px(x: Int, y: Int): Float = luma[y * w + x]
        fun peak(x: Int, y: Int, bg: Float, pol: Float): Float {
            var best = -999f
            for (dy in -1..1) {
                for (dx in -1..1) {
                    val v = (px((x + dx).coerceIn(0, w - 1), (y + dy).coerceIn(0, h - 1)) - bg) * pol
                    if (v > best) best = v
                }
            }
            return best
        }

        val bg = (px(cx, cy - r) + px(cx, cy + r) + px(cx + r, cy - r) + px(cx + r, cy + r)) * 0.25f
        val spread = max(
            max(abs(px(cx, cy - r) - bg), abs(px(cx, cy + r) - bg)),
            max(abs(px(cx + r, cy - r) - bg), abs(px(cx + r, cy + r) - bg))
        )
        if (spread > 28f) return 0f

        val centerPeakPos = peak(cx, cy, bg, 1f)
        val centerPeakNeg = peak(cx, cy, bg, -1f)
        val pol = if (centerPeakPos >= centerPeakNeg) 1f else -1f
        if (max(centerPeakPos, centerPeakNeg) < 30f) return 0f

        val stemLeft = peak(cx - r / 2, cy, bg, pol)
        val stemRight = peak(cx + r / 2, cy, bg, pol)
        val upWing = peak(cx - r / 2, cy - r / 2, bg, pol)
        val downWing = peak(cx - r / 2, cy + r / 2, bg, pol)
        val rightEmptyUp = abs(px(cx + r / 2, cy - r / 2) - bg)
        val rightEmptyDn = abs(px(cx + r / 2, cy + r / 2) - bg)

        if (stemLeft < 24f || stemRight < 20f || upWing < 20f || downWing < 20f) return 0f
        if (rightEmptyUp > 30f || rightEmptyDn > 30f) return 0f

        return ((stemLeft + stemRight + upWing + downWing) / 4f / 110f).coerceIn(0f, 1f)
    }

    /**
     * Google Play kartının sağ üstündeki küçük gri X için toleranslı dedektör.
     * Küçük, anti-aliased ikonlarda katı genel X dedektörünün iç örnekleme noktaları
     * çizginin üstüne denk gelebildiğinden ayrı değerlendirilir.
     */
    private fun scorePopupCrossGlyph(screen: PixelBuffer, cx: Int, cy: Int, r: Int): Float {
        val w = screen.width
        val h = screen.height
        if (r < 3 || cx - r - 1 < 0 || cx + r + 1 >= w ||
            cy - r - 1 < 0 || cy + r + 1 >= h) return 0f
        val luma = screen.luma
        fun px(x: Int, y: Int): Float = luma[y * w + x]
        fun nearDark(x: Int, y: Int, bg: Float): Boolean {
            var darkest = 255f
            for (dy in -1..1) for (dx in -1..1) {
                darkest = min(darkest, px(x + dx, y + dy))
            }
            return bg - darkest >= 34f
        }
        val bg = (px(cx-r, cy) + px(cx+r, cy) + px(cx, cy-r) + px(cx, cy+r)) * 0.25f
        if (bg < 125f) return 0f // Play kartı açık zeminli olmalı
        val center = bg - px(cx, cy)
        if (center < 24f) return 0f
        var diagHits = 0
        var diagTotal = 0
        for (k in 1..r) {
            diagTotal += 4
            if (nearDark(cx-k, cy-k, bg)) diagHits++
            if (nearDark(cx+k, cy+k, bg)) diagHits++
            if (nearDark(cx+k, cy-k, bg)) diagHits++
            if (nearDark(cx-k, cy+k, bg)) diagHits++
        }
        var cardinalDark = 0
        for (k in (r/2).coerceAtLeast(2)..r) {
            if (bg - px(cx-k, cy) > 42f) cardinalDark++
            if (bg - px(cx+k, cy) > 42f) cardinalDark++
            if (bg - px(cx, cy-k) > 42f) cardinalDark++
            if (bg - px(cx, cy+k) > 42f) cardinalDark++
        }
        val ratio = diagHits.toFloat() / diagTotal.toFloat()
        if (ratio < 0.62f || cardinalDark > r) return 0f
        return (0.55f * ratio + 0.45f * (center / 120f).coerceIn(0f, 1f))
    }

    /**
     * (cx, cy) merkezli r yarıçapında SIKI simetrik X algılayıcı:
     * - Gerçek merkez pikselinde güçlü kontrast şart (içi boş kare/daire/← elenir).
     * - 4 çapraz kolda (NW, NE, SW, SE) kesintisiz çizgi şart.
     * - 4 ana yön boşluğu (N, S, E, W) KESİN boş arka plan olmalı (Sıralama / "+" / dolu ikonlar elenir).
     * - Hem düz arka plan (Play Store gri X) hem simetrik yuvarlak rozet (AppLovin beyaz daireli X) tanınır.
     */
    private fun scoreCrossGlyph(screen: PixelBuffer, cx: Int, cy: Int, r: Int): Float {
        val w = screen.width
        val h = screen.height
        if (cx - r - 1 < 0 || cx + r + 1 >= w || cy - r - 1 < 0 || cy + r + 1 >= h) return 0f
        val luma = screen.luma
        fun px(x: Int, y: Int): Float = luma[y * w + x]
        fun peakDiag(x: Int, y: Int, bg: Float, pol: Float): Float {
            var best = -999f
            for (dy in -1..1) {
                val yy = (y + dy).coerceIn(0, h - 1)
                for (dx in -1..1) {
                    val xx = (x + dx).coerceIn(0, w - 1)
                    val v = (px(xx, yy) - bg) * pol
                    if (v > best) best = v
                }
            }
            return best
        }

        val g1 = max(2, (r * 0.65f + 0.5f).toInt())
        val g2 = max(g1 + 1, (r * 0.92f + 0.5f).toInt())
        if (cx - g2 < 0 || cx + g2 >= w || cy - g2 < 0 || cy + g2 >= h) return 0f

        val iT = px(cx, cy - g1)
        val iB = px(cx, cy + g1)
        val iL = px(cx - g1, cy)
        val iR = px(cx + g1, cy)
        val bgInner = (iT + iB + iL + iR) * 0.25f
        val innerSpread = max(
            max(abs(iT - bgInner), abs(iB - bgInner)),
            max(abs(iL - bgInner), abs(iR - bgInner))
        )
        val maxInnerSpread = if (r <= 4) 22f else 30f
        if (innerSpread > maxInnerSpread) return 0f

        val oT = px(cx, cy - g2) - bgInner
        val oB = px(cx, cy + g2) - bgInner
        val oL = px(cx - g2, cy) - bgInner
        val oR = px(cx + g2, cy) - bgInner
        val maxOuterDiff = max(max(abs(oT), abs(oB)), max(abs(oL), abs(oR)))
        val oMean = (oT + oB + oL + oR) * 0.25f
        val outerSpread = max(
            max(abs(oT - oMean), abs(oB - oMean)),
            max(abs(oL - oMean), abs(oR - oMean))
        )
        val isUniformOuter = maxOuterDiff <= 34f
        val isCircularBadge = outerSpread <= 45f && innerSpread <= 24f &&
            (oT * oB >= 0f && oL * oR >= 0f)
        if (!isUniformOuter && !isCircularBadge) return 0f

        // Kesin merkez piksel kontrastı (boşluk, halka, ← ucu reddedilir)
        val cPos = px(cx, cy) - bgInner
        val cNeg = bgInner - px(cx, cy)
        val centerContrast = max(cPos, cNeg)
        if (centerContrast < 38f) return 0f
        val polarity = if (cPos >= cNeg) 1f else -1f

        var diagSum = 0f
        var diagHits = 0
        var diagCount = 0
        for (k in 1..r) {
            val nw = peakDiag(cx - k, cy - k, bgInner, polarity)
            val se = peakDiag(cx + k, cy + k, bgInner, polarity)
            val ne = peakDiag(cx + k, cy - k, bgInner, polarity)
            val sw = peakDiag(cx - k, cy + k, bgInner, polarity)
            val stepHits = (if (nw >= 32f) 1 else 0) +
                (if (se >= 32f) 1 else 0) +
                (if (ne >= 32f) 1 else 0) +
                (if (sw >= 32f) 1 else 0)
            if (k <= r - 1 && stepHits < 4) return 0f
            diagSum += nw + se + ne + sw
            diagHits += stepHits
            diagCount += 4
        }

        // SIKI ana yön boşluk kontrolü (N, S, E, W) — kalın anti-aliased X çizgilerini korur, "+", "←", "Sıralama"yı eler!
        val midLo = max(2, (r * 0.65f + 0.5f).toInt())
        val midHi = max(midLo, (r * 0.90f + 0.5f).toInt())
        val cardinalTol = if (r <= 4) 28f else max(36f, centerContrast * 0.28f)
        for (m in midLo..midHi) {
            if ((px(cx, cy - m) - bgInner) * polarity > cardinalTol) return 0f
            if ((px(cx, cy + m) - bgInner) * polarity > cardinalTol) return 0f
            if ((px(cx - m, cy) - bgInner) * polarity > cardinalTol) return 0f
            if ((px(cx + m, cy) - bgInner) * polarity > cardinalTol) return 0f
        }

        val hitRatio = diagHits.toFloat() / diagCount.toFloat()
        if (hitRatio < 0.85f) return 0f
        val contrastStrength = (diagSum / diagCount.toFloat() / 120f).coerceIn(0f, 1f)
        val flatness = 1f - (innerSpread / 34f).coerceIn(0f, 1f)
        return (0.50f * hitRatio + 0.35f * contrastStrength + 0.15f * flatness).coerceIn(0f, 1f)
    }

    private fun cornerRegions(w: Int, h: Int, xFrac: Float, yFrac: Float): List<IntArray> {
        val cw = (w * xFrac).toInt().coerceIn(48, w)
        val ch = (h * yFrac).toInt().coerceIn(48, h)
        return listOf(
            intArrayOf(w - cw, 0, w, ch),        // Sağ üst
            intArrayOf(0, 0, cw, ch),            // Sol üst
            intArrayOf(0, h - ch, cw, h),        // Sol alt
            intArrayOf(w - cw, h - ch, w, h)     // Sağ alt
        )
    }

    fun resizeNearest(src: PixelBuffer, newW: Int, newH: Int): PixelBuffer {
        val out = IntArray(newW * newH)
        for (y in 0 until newH) {
            val sy = (y * src.height) / newH
            for (x in 0 until newW) {
                val sx = (x * src.width) / newW
                out[y * newW + x] = src.argb[sy * src.width + sx]
            }
        }
        return PixelBuffer(newW, newH, out)
    }

    /**
     * İnce X çizgilerinin küçültülürken kaybolmaması için çift doğrusal (bilinear) ölçekleme.
     */
    fun resizeBilinear(src: PixelBuffer, newW: Int, newH: Int): PixelBuffer {
        if (newW == src.width && newH == src.height) return src
        val out = IntArray(newW * newH)
        val xRatio = if (newW > 1) (src.width - 1).toFloat() / (newW - 1).toFloat() else 0f
        val yRatio = if (newH > 1) (src.height - 1).toFloat() / (newH - 1).toFloat() else 0f
        for (y in 0 until newH) {
            val gy = y * yRatio
            val y0 = gy.toInt().coerceIn(0, src.height - 1)
            val y1 = (y0 + 1).coerceAtMost(src.height - 1)
            val dy = gy - y0
            for (x in 0 until newW) {
                val gx = x * xRatio
                val x0 = gx.toInt().coerceIn(0, src.width - 1)
                val x1 = (x0 + 1).coerceAtMost(src.width - 1)
                val dx = gx - x0

                val c00 = src.argb[y0 * src.width + x0]
                val c10 = src.argb[y0 * src.width + x1]
                val c01 = src.argb[y1 * src.width + x0]
                val c11 = src.argb[y1 * src.width + x1]

                val w00 = (1f - dx) * (1f - dy)
                val w10 = dx * (1f - dy)
                val w01 = (1f - dx) * dy
                val w11 = dx * dy

                val a = (((c00 ushr 24) and 0xFF) * w00 + ((c10 ushr 24) and 0xFF) * w10 + ((c01 ushr 24) and 0xFF) * w01 + ((c11 ushr 24) and 0xFF) * w11).toInt().coerceIn(0, 255)
                val r = (((c00 ushr 16) and 0xFF) * w00 + ((c10 ushr 16) and 0xFF) * w10 + ((c01 ushr 16) and 0xFF) * w01 + ((c11 ushr 16) and 0xFF) * w11).toInt().coerceIn(0, 255)
                val g = (((c00 ushr 8) and 0xFF) * w00 + ((c10 ushr 8) and 0xFF) * w10 + ((c01 ushr 8) and 0xFF) * w01 + ((c11 ushr 8) and 0xFF) * w11).toInt().coerceIn(0, 255)
                val b = ((c00 and 0xFF) * w00 + (c10 and 0xFF) * w10 + (c01 and 0xFF) * w01 + (c11 and 0xFF) * w11).toInt().coerceIn(0, 255)
                out[y * newW + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return PixelBuffer(newW, newH, out)
    }
}