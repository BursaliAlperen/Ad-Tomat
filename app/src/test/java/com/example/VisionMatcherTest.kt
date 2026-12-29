package com.example

import com.example.detector.NodeRect
import com.example.detector.UiNode
import com.example.rewarded.RewardedAdSessionController
import com.example.vision.PixelBuffer
import com.example.vision.ScreenTemplateMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VisionMatcherTest {

    private fun makeBuffer(w: Int, h: Int, fillArgb: Int): Pair<IntArray, PixelBuffer> {
        val arr = IntArray(w * h) { fillArgb }
        return arr to PixelBuffer(w, h, arr)
    }

    private fun drawX(arr: IntArray, w: Int, cx: Int, cy: Int, radius: Int, color: Int, thickness: Int = 2) {
        for (d in -radius..radius) {
            for (t in -thickness / 2..thickness / 2) {
                val x1 = cx + d
                val y1 = cy + d + t
                val x2 = cx + d
                val y2 = cy - d + t
                if (x1 in 0 until w && y1 in 0 until arr.size / w) arr[y1 * w + x1] = color
                if (x2 in 0 until w && y2 in 0 until arr.size / w) arr[y2 * w + x2] = color
            }
        }
    }

    @Test
    fun `auto close X detector finds white X on dark top-right corner`() {
        val w = 640
        val h = 400
        val arr = IntArray(w * h) { 0xFF1A1A1A.toInt() }
        // Draw crisp white X in top-right corner
        val targetX = 604
        val targetY = 34
        drawX(arr, w, targetX, targetY, radius = 9, color = 0xFFFFFFFF.toInt(), thickness = 2)

        val buf = PixelBuffer(w, h, arr)
        val hit = ScreenTemplateMatcher.findAutoCloseXInCorners(buf)
        assertNotNull("Expected white X on dark corner to be detected", hit)
        assertTrue("Expected X near $targetX, got ${hit!!.x}", abs(hit.x - targetX) <= 6)
        assertTrue("Expected Y near $targetY, got ${hit.y}", abs(hit.y - targetY) <= 6)
        assertTrue(hit.label.contains("Sağ Üst"))
    }

    @Test
    fun `auto close X detector finds dark grey X on white Play Store top-right corner`() {
        val w = 640
        val h = 400
        val arr = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        val targetX = 600
        val targetY = 38
        drawX(arr, w, targetX, targetY, radius = 9, color = 0xFF424242.toInt(), thickness = 2)

        val buf = PixelBuffer(w, h, arr)
        val hit = ScreenTemplateMatcher.findAutoCloseXInCorners(buf)
        assertNotNull("Expected dark X on white sheet to be detected", hit)
        assertTrue(abs(hit!!.x - targetX) <= 6)
        assertTrue(abs(hit.y - targetY) <= 6)
    }

    @Test
    fun `auto close X detector ignores solid square and plain background`() {
        val w = 640
        val h = 400
        val arr = IntArray(w * h) { 0xFF222222.toInt() }
        // Solid bright square in top-right corner (NOT an X!)
        for (y in 20..44) {
            for (x in 580..604) {
                arr[y * w + x] = 0xFFFFFFFF.toInt()
            }
        }
        val hit = ScreenTemplateMatcher.findAutoCloseXInCorners(PixelBuffer(w, h, arr))
        assertNull("Solid square must NOT be mistaken for an X close button", hit)
    }

    @Test
    fun `template matcher locates green free button at exact center and rejects wrong color`() {
        val sw = 320
        val sh = 200
        val screenArr = IntArray(sw * sh) { 0xFF1E2235.toInt() }
        // Draw green rectangle with white inner stripe (ÜCRETSİZ-like button)
        val bx = 220
        val by = 160
        val bw = 48
        val bh = 20
        for (y in by until by + bh) {
            for (x in bx until bx + bw) {
                screenArr[y * sw + x] = if (y in by + 8..by + 11 && x in bx + 10..bx + 38) {
                    0xFFFFFFFF.toInt()
                } else {
                    0xFF2E9E5B.toInt()
                }
            }
        }
        // Build identical template crop
        val tmplArr = IntArray(bw * bh)
        for (y in 0 until bh) {
            for (x in 0 until bw) {
                tmplArr[y * bw + x] = screenArr[(by + y) * sw + (bx + x)]
            }
        }
        val hit = ScreenTemplateMatcher.findTemplate(
            screen = PixelBuffer(sw, sh, screenArr),
            template = PixelBuffer(bw, bh, tmplArr),
            threshold = 0.85f,
            label = "2 Ücretsiz"
        )
        assertNotNull(hit)
        assertTrue(abs(hit!!.x - (bx + bw / 2)) <= 2)
        assertTrue(abs(hit.y - (by + bh / 2)) <= 2)
        assertTrue(hit.score >= 0.90f)
    }

    @Test
    fun `play store popup closer catches X on tall Galaxy Tab 2560x1600 sheet`() {
        val ctrl = RewardedAdSessionController()
        // Root window is full dimmed screen 0..2560 x 0..1600; sheet X is at y=470 (~0.29 of height)
        val fullDimmed = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 2560, 1600),
            children = listOf(
                UiNode("com.android.vending:id/search_btn", "ImageView", contentDescription = "Ara", isClickable = true, bounds = NodeRect(1740, 440, 1820, 520)),
                UiNode("com.android.vending:id/btn_x", "ImageView", contentDescription = null, isClickable = true, bounds = NodeRect(1840, 440, 1920, 520))
            )
        )
        val chosen = ctrl.findPopupCloseNode(fullDimmed, fullDimmed.bounds)
        assertNotNull("Expected fallback X on centered Galaxy Tab Play Store dialog", chosen)
        assertEquals("com.android.vending:id/btn_x", chosen?.id)
    }

    @Test
    fun `alpha-masked template matcher ignores transparent corners over changed background`() {
        val sw = 200
        val sh = 140
        // Screen has a completely different dark purple background
        val screenArr = IntArray(sw * sh) { 0xFF4B286D.toInt() }
        val bx = 90
        val by = 60
        val tw = 40
        val th = 40
        // Draw vivid orange/gold circular wheel center on the screen
        for (y in 0 until th) {
            for (x in 0 until tw) {
                val dx = x - tw / 2
                val dy = y - th / 2
                if (dx * dx + dy * dy <= 16 * 16) {
                    screenArr[(by + y) * sw + (bx + x)] = if (dx * dx + dy * dy <= 6 * 6) {
                        0xFFFFD54F.toInt()
                    } else {
                        0xFF00C853.toInt()
                    }
                }
            }
        }
        // Build template with alpha=0 outside the circle
        val tmplArr = IntArray(tw * th)
        for (y in 0 until th) {
            for (x in 0 until tw) {
                val dx = x - tw / 2
                val dy = y - th / 2
                tmplArr[y * tw + x] = if (dx * dx + dy * dy <= 16 * 16) {
                    if (dx * dx + dy * dy <= 6 * 6) 0xFFFFD54F.toInt() else 0xFF00C853.toInt()
                } else {
                    0x00000000 // transparent background
                }
            }
        }
        val hit = ScreenTemplateMatcher.findTemplate(
            screen = PixelBuffer(sw, sh, screenArr),
            template = PixelBuffer(tw, th, tmplArr),
            threshold = 0.85f,
            label = "1 Çark"
        )
        assertNotNull("Expected transparent circular wheel to match on new background", hit)
        assertTrue(abs(hit!!.x - (bx + tw / 2)) <= 2)
        assertTrue(abs(hit.y - (by + th / 2)) <= 2)
    }

    @Test
    fun `auto close detector finds bottom-left back arrow on AdMob end card`() {
        val w = 640
        val h = 400
        val arr = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Draw dark grey left arrow "←" in bottom-left corner (like Google reklamları footer)
        val cx = 28
        val cy = 360
        for (d in -6..6) arr[cy * w + (cx + d)] = 0xFF424242.toInt()
        for (d in 1..5) {
            arr[(cy - d) * w + (cx - 6 + d)] = 0xFF424242.toInt()
            arr[(cy + d) * w + (cx - 6 + d)] = 0xFF424242.toInt()
        }
        val hit = ScreenTemplateMatcher.findAutoCloseXInCorners(
            screen = PixelBuffer(w, h, arr),
            allowBottomLeftArrow = true
        )
        assertNotNull("Expected bottom-left ← arrow to be detected inside verified ad", hit)
        assertTrue(hit!!.label.contains("Sol Alt"))
    }

    @Test
    fun `auto close detector NEVER clicks top-left game back arrow like ŞANSLI ÇARK`() {
        val w = 640
        val h = 400
        val arr = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Draw dark grey left arrow "←" in TOP-LEFT corner (game back button!)
        val cx = 28
        val cy = 28
        for (d in -6..6) arr[cy * w + (cx + d)] = 0xFF202020.toInt()
        for (d in 1..5) {
            arr[(cy - d) * w + (cx - 6 + d)] = 0xFF202020.toInt()
            arr[(cy + d) * w + (cx - 6 + d)] = 0xFF202020.toInt()
        }
        assertNull(
            "Top-left game back arrow must NOT be clicked with allowBottomLeftArrow=false",
            ScreenTemplateMatcher.findAutoCloseXInCorners(PixelBuffer(w, h, arr), allowBottomLeftArrow = false)
        )
        assertNull(
            "Top-left game back arrow must NOT be clicked even with allowBottomLeftArrow=true",
            ScreenTemplateMatcher.findAutoCloseXInCorners(PixelBuffer(w, h, arr), allowBottomLeftArrow = true)
        )
    }

    @Test
    fun `findCenterPopupCloseX detects Google Play mini-sheet X at tablet coordinates`() {
        val w = 768
        val h = 458
        // Dark scrim background with centered white Play Store card
        val arr = IntArray(w * h) { 0xFF141414.toInt() }
        for (y in 96 until h) {
            for (x in 176 until 592) {
                arr[y * w + x] = 0xFFFFFFFF.toInt()
            }
        }
        // Dark grey X at (0.744, 0.260) -> (571, 119), radius ~7px
        val cx = (w * 0.744f).toInt()
        val cy = (h * 0.260f).toInt()
        val r = 7
        for (d in -r..r) {
            arr[(cy + d) * w + (cx + d)] = 0xFF424242.toInt()
            arr[(cy + d) * w + (cx + d + 1)] = 0xFF424242.toInt()
            arr[(cy + d) * w + (cx - d)] = 0xFF424242.toInt()
            arr[(cy + d) * w + (cx - d + 1)] = 0xFF424242.toInt()
        }
        val hit = ScreenTemplateMatcher.findCenterPopupCloseX(PixelBuffer(w, h, arr))
        assertNotNull("Expected centered Google Play sheet X to be detected", hit)
        assertTrue("Expected X near $cx, got ${hit!!.x}", abs(hit.x - cx) <= 6)
        assertTrue("Expected Y near $cy, got ${hit.y}", abs(hit.y - cy) <= 6)
    }

    @Test
    fun `auto close detector finds dark X inside white circular badge on dark game background`() {
        val w = 768
        val h = 458
        // Dark brown playable ad background (like Lords Mobile playable ad)
        val arr = IntArray(w * h) { 0xFF4A3520.toInt() }
        val cx = (w * 0.958f).toInt()
        val cy = (h * 0.056f).toInt()
        val circleR = 11
        for (y in (cy - circleR)..(cy + circleR)) {
            for (x in (cx - circleR)..(cx + circleR)) {
                if (x in 0 until w && y in 0 until h) {
                    val dx = x - cx
                    val dy = y - cy
                    if (dx * dx + dy * dy <= circleR * circleR) {
                        arr[y * w + x] = 0xFFFFFFFF.toInt()
                    }
                }
            }
        }
        val xr = 6
        for (d in -xr..xr) {
            arr[(cy + d) * w + (cx + d)] = 0xFF2B2B2B.toInt()
            arr[(cy + d) * w + (cx + d + 1)] = 0xFF2B2B2B.toInt()
            arr[(cy + d) * w + (cx - d)] = 0xFF2B2B2B.toInt()
            arr[(cy + d) * w + (cx - d + 1)] = 0xFF2B2B2B.toInt()
        }
        val hit = ScreenTemplateMatcher.findAutoCloseXInCorners(
            screen = PixelBuffer(w, h, arr),
            allowBottomLeftArrow = false
        )
        assertNotNull("Expected white-circle dark X badge in top-right corner to be detected", hit)
        assertTrue("Expected X near $cx, got ${hit!!.x}", abs(hit.x - cx) <= 6)
        assertTrue("Expected Y near $cy, got ${hit.y}", abs(hit.y - cy) <= 6)
    }

    @Test
    fun `auto close detector rejects Leaderboard podium icon and plus sign in top-right corner`() {
        val w = 768
        val h = 458
        val arr = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Draw dark "+" sign in top-right corner (must NOT match X)
        val px = 720
        val py = 40
        for (d in -6..6) {
            arr[py * w + (px + d)] = 0xFF222222.toInt()
            arr[(py + d) * w + px] = 0xFF222222.toInt()
        }
        // Draw simple leaderboard podium bars next to it
        for (y in 40..52) for (x in 670..676) arr[y * w + x] = 0xFF333333.toInt()
        for (y in 34..52) for (x in 678..684) arr[y * w + x] = 0xFF333333.toInt()
        for (y in 44..52) for (x in 686..692) arr[y * w + x] = 0xFF333333.toInt()

        assertNull(
            "Leaderboard podium / plus sign must NOT trigger auto-close X",
            ScreenTemplateMatcher.findAutoCloseXInCorners(PixelBuffer(w, h, arr), allowBottomLeftArrow = false)
        )
    }

    @Test
    fun `findAutoCloseXAnywhere detects X button placed in the center of the screen`() {
        val w = 768
        val h = 458
        val arr = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Place a crisp dark grey X near the middle of the screen (NOT in corners or Play Store popup zone)
        val targetX = 385
        val targetY = 239
        drawX(arr, w, targetX, targetY, radius = 8, color = 0xFF333333.toInt(), thickness = 2)

        val buf = PixelBuffer(w, h, arr)
        assertNull(
            "Corner-only scanner should not find a center X",
            ScreenTemplateMatcher.findAutoCloseXInCorners(buf)
        )
        val hit = ScreenTemplateMatcher.findAutoCloseXAnywhere(buf)
        assertNotNull("Full-screen X scanner must find X anywhere on screen", hit)
        assertTrue("Expected X near $targetX, got ${hit!!.x}", abs(hit.x - targetX) <= 3)
        assertTrue("Expected Y near $targetY, got ${hit.y}", abs(hit.y - targetY) <= 3)
        assertTrue(hit.label.contains("Tüm Ekran"))
    }

    @Test
    fun `findAutoCloseXAnywhere ignores center plus sign and solid square`() {
        val w = 768
        val h = 458
        val arr = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        // Draw dark "+" in center
        val px = 380
        val py = 220
        for (d in -8..8) {
            arr[py * w + (px + d)] = 0xFF222222.toInt()
            arr[(py + d) * w + px] = 0xFF222222.toInt()
        }
        // Draw solid square next to it
        for (y in 210..230) for (x in 430..450) arr[y * w + x] = 0xFF222222.toInt()

        assertNull(
            "Center plus sign and solid square must NOT trigger full-screen auto-X",
            ScreenTemplateMatcher.findAutoCloseXAnywhere(PixelBuffer(w, h, arr))
        )
    }

    @Test
    fun `findTemplateInScreen with allowMultiScale recovers legacy 160px downscaled X crop`() {
        // Simulate a 2560x1600 tablet screen scaled down to 768x480 for scanning (0.30x)
        val sw = 768
        val sh = 480
        val screenArr = IntArray(sw * sh) { 0xFFFFFFFF.toInt() }
        // Suppose on the 2560x1600 screen, the user cropped a 300x300 area containing a dark X
        // On the 768x480 scan buffer, that crop is 90x90 pixels!
        val trueSize = 90
        val cx = 360
        val cy = 280
        // Draw dark backdrop with a crisp white circular X badge (matches real ad X buttons!)
        val leftX = cx - trueSize / 2
        val topY = cy - trueSize / 2
        for (y in topY until topY + trueSize) {
            for (x in leftX until leftX + trueSize) {
                screenArr[y * sw + x] = 0xFF1F2430.toInt()
            }
        }
        val badgeR = 30
        for (y in (cy - badgeR)..(cy + badgeR)) {
            for (x in (cx - badgeR)..(cx + badgeR)) {
                val dx = x - cx
                val dy = y - cy
                if (dx * dx + dy * dy <= badgeR * badgeR) {
                    screenArr[y * sw + x] = 0xFFFFFFFF.toInt()
                }
            }
        }
        drawX(screenArr, sw, cx, cy, radius = 15, color = 0xFF2B2B2B.toInt(), thickness = 4)

        // Extract exact 90x90 crop from screen, then resize it to 160x160 to simulate the legacy bug
        // where saveCroppedTemplate saved a 160x160 image alongside unscaled 2560x1600 source dims!
        val trueCropArr = IntArray(trueSize * trueSize)
        for (y in 0 until trueSize) {
            for (x in 0 until trueSize) {
                trueCropArr[y * trueSize + x] = screenArr[(topY + y) * sw + (leftX + x)]
            }
        }
        val legacyTemplate160 = ScreenTemplateMatcher.resizeBilinear(
            PixelBuffer(trueSize, trueSize, trueCropArr),
            newW = 160,
            newH = 160
        )

        // Without multi-scale: template shrinks to 160*(768/2560)=48px instead of 90px -> fails!
        val withoutMulti = ScreenTemplateMatcher.findTemplateInScreen(
            screen = PixelBuffer(sw, sh, screenArr),
            template = legacyTemplate160,
            templateSourceScreenW = 2560,
            templateSourceScreenH = 1600,
            threshold = 0.72f,
            label = "3 X / Kapat",
            searchCornersOnly = false,
            allowMultiScale = false
        )
        assertNull("Legacy 160px crop should fail without multi-scale recovery", withoutMulti)

        // With multi-scale: recovers the 90px size (1.90x * 48px ≈ 91px) and finds it anywhere on screen!
        val withMulti = ScreenTemplateMatcher.findTemplateInScreen(
            screen = PixelBuffer(sw, sh, screenArr),
            template = legacyTemplate160,
            templateSourceScreenW = 2560,
            templateSourceScreenH = 1600,
            threshold = 0.72f,
            label = "3 X / Kapat",
            searchCornersOnly = false,
            allowMultiScale = true
        )
        assertNotNull("Legacy 160px crop MUST match with allowMultiScale=true", withMulti)
        assertTrue("Expected X near $cx, got ${withMulti!!.x}", abs(withMulti.x - cx) <= 6)
        assertTrue("Expected Y near $cy, got ${withMulti.y}", abs(withMulti.y - cy) <= 6)
    }
}
