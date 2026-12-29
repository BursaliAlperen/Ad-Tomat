package com.example.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.Display
import com.example.vision.MatchResult
import com.example.vision.PixelBuffer
import com.example.vision.ScreenTemplateMatcher
import com.example.vision.TemplateKind
import com.example.vision.TemplateStorage
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.max

data class ScreenShotMatch(
    val tapX: Float,
    val tapY: Float,
    val score: Float,
    val label: String
)

/**
 * Android 11+ AccessibilityService.takeScreenshot() ile gerçek ekran görüntüsü alır
 * ve şablon eşleştirme + otomatik köşe X algılamayı orijinal ekran koordinatlarına ölçekler.
 */
object VisionCloseHelper {
    private const val MIN_CAPTURE_INTERVAL_MS = 90L
    private const val SCAN_MAX_LONG_SIDE = 768

    @Volatile
    private var lastCaptureAtMs: Long = 0L

    suspend fun captureBitmap(
        service: AccessibilityService,
        executor: Executor,
        force: Boolean = false
    ): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val now = System.currentTimeMillis()
        if (!force && (now - lastCaptureAtMs) < MIN_CAPTURE_INTERVAL_MS) return null
        lastCaptureAtMs = now

        return suspendCancellableCoroutine { cont ->
            runCatching {
                service.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    executor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            val bmp = runCatching {
                                val hw = Bitmap.wrapHardwareBuffer(
                                    screenshot.hardwareBuffer,
                                    screenshot.colorSpace
                                )
                                val sw = hw?.copy(Bitmap.Config.ARGB_8888, false)
                                hw?.recycle()
                                screenshot.hardwareBuffer.close()
                                sw
                            }.getOrNull()
                            if (cont.isActive) cont.resume(bmp)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    /**
     * Önce hızlı MediaProjection canlı karesini (380ms, rate-limit yok) dener;
     * başlatılmamışsa AccessibilityService.takeScreenshot() yedeğini kullanır.
     */
    suspend fun captureFrameWithRealSize(
        service: AccessibilityService,
        executor: Executor,
        force: Boolean = false
    ): Triple<Bitmap, Int, Int>? {
        if (!force && ScreenCaptureService.isCapturing.value) {
            ScreenCaptureService.copyLatestFrame()?.let { return it }
        }
        val bmp = captureBitmap(service, executor, force = force) ?: return null
        val (displayW, displayH) = readDisplaySize(service)
        return Triple(bmp, displayW, displayH)
    }

    private fun readDisplaySize(service: AccessibilityService): Pair<Int, Int> {
        val wm = service.getSystemService(AccessibilityService.WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            return bounds.width().coerceAtLeast(320) to bounds.height().coerceAtLeast(320)
        }
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(metrics)
        val width = metrics.widthPixels.takeIf { it > 0 } ?: service.resources.displayMetrics.widthPixels
        val height = metrics.heightPixels.takeIf { it > 0 } ?: service.resources.displayMetrics.heightPixels
        return width.coerceAtLeast(320) to height.coerceAtLeast(320)
    }

    fun downscaleForScan(full: Bitmap, realScreenW: Int = full.width, realScreenH: Int = full.height): Pair<PixelBuffer, Pair<Float, Float>> {
        val longSide = max(full.width, full.height)
        return if (longSide > SCAN_MAX_LONG_SIDE) {
            val scale = SCAN_MAX_LONG_SIDE.toFloat() / longSide.toFloat()
            val nw = (full.width * scale).toInt().coerceAtLeast(16)
            val nh = (full.height * scale).toInt().coerceAtLeast(16)
            val buf = PixelBuffer.fromBitmapExact(full, nw, nh)
            buf to (realScreenW.toFloat() / nw.toFloat() to realScreenH.toFloat() / nh.toFloat())
        } else {
            val buf = PixelBuffer.fromBitmapExact(full, full.width, full.height)
            buf to (realScreenW.toFloat() / full.width.toFloat() to realScreenH.toFloat() / full.height.toFloat())
        }
    }

    fun findCloseMatch(
        fullBitmap: Bitmap,
        allowAutoX: Boolean,
        realScreenW: Int = fullBitmap.width,
        realScreenH: Int = fullBitmap.height,
        allowBottomLeftArrow: Boolean = false,
        searchCenterPopupX: Boolean = false
    ): ScreenShotMatch? {
        val (buf, scales) = downscaleForScan(fullBitmap, realScreenW, realScreenH)
        val (sx, sy) = ScreenCoordinateMapper.scaleFactors(buf.width, buf.height, realScreenW, realScreenH)

        // ÖNCELİK: Google Play yönlendirme kartı ortada açılır ve gerçek kapatma X'i
        // kartın sağ üstündedir. Toolbar/overlay üzerindeki X şablonları bunu gölgelememeli.
        // Bu özel tarama kayıtlı şablonlardan bağımsız çalışır.
        if (searchCenterPopupX) {
            val popupHit = ScreenTemplateMatcher.findCenterPopupCloseX(buf)
            if (popupHit != null) {
                return ScreenShotMatch(
                    tapX = popupHit.x * sx,
                    tapY = popupHit.y * sy,
                    score = popupHit.score,
                    label = popupHit.label
                )
            }
        }

        // 1) Önce kullanıcının kırptığı X / Kapat şablonlarını TÜM EKRANDA ve çoklu ölçekte dene
        val savedX = TemplateStorage.templatesOf(TemplateKind.CLOSE_X)
        var best: MatchResult? = null
        for (tmpl in savedX) {
            val hit = ScreenTemplateMatcher.findTemplateInScreen(
                screen = buf,
                template = tmpl.buffer,
                templateSourceScreenW = tmpl.sourceScreenW,
                templateSourceScreenH = tmpl.sourceScreenH,
                threshold = 0.72f,
                label = "Kırpılmış X",
                searchCornersOnly = false,
                allowMultiScale = true
            )
            if (hit != null && (best == null || hit.score > best.score)) {
                best = hit
            }
        }
        if (best != null) {
            val center = ScreenCoordinateMapper.mapMatchCenter(
                best.x, best.y, best.width, best.height,
                buf.width, buf.height, realScreenW, realScreenH
            )
            return ScreenShotMatch(
                tapX = center.first,
                tapY = center.second,
                score = best.score,
                label = best.label
            )
        }

        // 3) Köşelerde hızlı otomatik X (ve sadece reklamdaysa sol-alt ← oku)
        if (allowAutoX) {
            val cornerHit = ScreenTemplateMatcher.findAutoCloseXInCorners(
                screen = buf,
                allowBottomLeftArrow = allowBottomLeftArrow
            )
            if (cornerHit != null) {
                return ScreenShotMatch(
                    tapX = cornerHit.x * sx,
                    tapY = cornerHit.y * sy,
                    score = cornerHit.score,
                    label = cornerHit.label
                )
            }

            // 4) Köşede yoksa EKRANIN HERHANGİ bir yerindeki net X butonunu bul!
            val anywhereHit = ScreenTemplateMatcher.findAutoCloseXAnywhere(buf)
            if (anywhereHit != null) {
                return ScreenShotMatch(
                    tapX = anywhereHit.x * sx,
                    tapY = anywhereHit.y * sy,
                    score = anywhereHit.score,
                    label = anywhereHit.label
                )
            }
        }
        return null
    }

    fun findTemplateMatch(
        fullBitmap: Bitmap,
        kind: TemplateKind,
        threshold: Float = 0.65f,
        realScreenW: Int = fullBitmap.width,
        realScreenH: Int = fullBitmap.height
    ): ScreenShotMatch? {
        val list = TemplateStorage.templatesOf(kind)
        if (list.isEmpty()) return null
        val (buf, scales) = downscaleForScan(fullBitmap, realScreenW, realScreenH)
        val (sx, sy) = ScreenCoordinateMapper.scaleFactors(buf.width, buf.height, realScreenW, realScreenH)

        var best: MatchResult? = null
        for (tmpl in list) {
            val hit = ScreenTemplateMatcher.findTemplateInScreen(
                screen = buf,
                template = tmpl.buffer,
                templateSourceScreenW = tmpl.sourceScreenW,
                templateSourceScreenH = tmpl.sourceScreenH,
                threshold = threshold,
                label = kind.label,
                searchCornersOnly = false,
                allowMultiScale = true
            )
            if (hit != null && (best == null || hit.score > best.score)) {
                best = hit
            }
        }
        return best?.let {
            val center = ScreenCoordinateMapper.mapMatchCenter(
                it.x, it.y, it.width, it.height,
                buf.width, buf.height, realScreenW, realScreenH
            )
            ScreenShotMatch(
                tapX = center.first,
                tapY = center.second,
                score = it.score,
                label = it.label
            )
        }
    }
}