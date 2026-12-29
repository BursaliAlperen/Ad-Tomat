package com.example

import com.example.detector.NodeRect
import com.example.detector.UiNode
import com.example.rewarded.AdTextPatterns
import com.example.rewarded.RewardedAdNetworkDetector
import com.example.service.AutoAdCloserService
import com.example.service.AutomationTapPoints
import com.example.service.InstalledAppItem
import com.example.service.TargetAppStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RealAutoFlowTest {

    @Test
    fun `default tap points match Blobs landscape screenshots`() {
        val defaults = AutomationTapPoints()
        assertEquals(0.950f, defaults.wheelXRatio, 0.001f)
        assertEquals(0.190f, defaults.wheelYRatio, 0.001f)
        assertEquals(0.781f, defaults.freeXRatio, 0.001f)
        assertEquals(0.922f, defaults.freeYRatio, 0.001f)
    }

    @Test
    fun `clamped tap points stay safely within screen bounds`() {
        val outOfRange = AutomationTapPoints(
            wheelXRatio = 1.5f,
            wheelYRatio = -0.2f,
            freeXRatio = 0.01f,
            freeYRatio = 2.0f
        ).clamped()
        assertEquals(0.98f, outOfRange.wheelXRatio, 0.0001f)
        assertEquals(0.05f, outOfRange.wheelYRatio, 0.0001f)
        assertEquals(0.05f, outOfRange.freeXRatio, 0.0001f)
        assertEquals(0.95f, outOfRange.freeYRatio, 0.0001f)
    }

    @Test
    fun `target app store defaults keep screen on and auto wheel free loop enabled`() {
        val ctx = RuntimeEnvironment.getApplication()
        assertTrue(TargetAppStore.loadKeepScreenOn(ctx))
        assertTrue(TargetAppStore.loadAutoWheelFreeLoop(ctx))
        assertTrue(TargetAppStore.loadAutoClickWatchAd(ctx))
    }

    @Test
    fun `target app store saves loads and resets custom tap points`() {
        val ctx = RuntimeEnvironment.getApplication()
        val custom = AutomationTapPoints(0.88f, 0.24f, 0.72f, 0.89f)
        TargetAppStore.saveTapPoints(ctx, custom)

        val loaded = TargetAppStore.loadTapPoints(ctx)
        assertEquals(0.88f, loaded.wheelXRatio, 0.001f)
        assertEquals(0.24f, loaded.wheelYRatio, 0.001f)
        assertEquals(0.72f, loaded.freeXRatio, 0.001f)
        assertEquals(0.89f, loaded.freeYRatio, 0.001f)

        val reset = TargetAppStore.resetTapPoints(ctx)
        assertEquals(AutomationTapPoints.DEFAULT_WHEEL_X, reset.wheelXRatio, 0.001f)
        assertEquals(AutomationTapPoints.DEFAULT_FREE_Y, reset.freeYRatio, 0.001f)
    }

    @Test
    fun `service state setters update real automation flags cleanly`() {
        AutoAdCloserService.setKeepScreenOn(false)
        AutoAdCloserService.setAutoWheelFreeLoop(false)
        AutoAdCloserService.setTapPoints(AutomationTapPoints(0.9f, 0.2f, 0.7f, 0.9f))

        assertEquals(false, AutoAdCloserService.keepScreenOn.value)
        assertEquals(false, AutoAdCloserService.autoWheelFreeLoop.value)
        assertEquals(0.9f, AutoAdCloserService.tapPoints.value.wheelXRatio, 0.001f)

        // Restore defaults
        AutoAdCloserService.setKeepScreenOn(true)
        AutoAdCloserService.setAutoWheelFreeLoop(true)
        AutoAdCloserService.setTapPoints(AutomationTapPoints())
    }

    @Test
    fun `findBlobsPackage matches exact com_hi_hi1android or Blobs label under com_hi`() {
        val exactApps = listOf(
            InstalledAppItem("com.hi.other", "Other Game", null),
            InstalledAppItem("com.hi.hi1android", "Blobs", null)
        )
        assertEquals("com.hi.hi1android", TargetAppStore.findBlobsPackage(exactApps))

        val variantApps = listOf(
            InstalledAppItem("com.hi.other", "Other Game", null),
            InstalledAppItem("com.hi.blobs2", "Blobs World", null)
        )
        assertEquals("com.hi.blobs2", TargetAppStore.findBlobsPackage(variantApps))

        val unrelatedApps = listOf(
            InstalledAppItem("com.hi.other", "Other Game", null),
            InstalledAppItem("com.example.chess", "Chess", null)
        )
        assertNull(TargetAppStore.findBlobsPackage(unrelatedApps))
    }

    @Test
    fun `autoSelectBlobsIfInstalled selects Blobs once and respects manual clear`() {
        val ctx = RuntimeEnvironment.getApplication()
        TargetAppStore.saveSelectedPackages(ctx, emptySet())
        TargetAppStore.markUserModifiedSelection(ctx, false)

        val apps = listOf(
            InstalledAppItem("com.android.chrome", "Chrome", null),
            InstalledAppItem("com.hi.hi1android", "Blobs", null)
        )
        val selected = TargetAppStore.autoSelectBlobsIfInstalled(ctx, apps)
        assertEquals("com.hi.hi1android", selected)
        assertEquals(setOf("com.hi.hi1android"), TargetAppStore.loadSelectedPackages(ctx))

        // After user explicitly clears selection, it must NOT re-select Blobs
        TargetAppStore.saveSelectedPackages(ctx, emptySet())
        TargetAppStore.markUserModifiedSelection(ctx, true)
        assertNull(TargetAppStore.autoSelectBlobsIfInstalled(ctx, apps))
        assertTrue(TargetAppStore.loadSelectedPackages(ctx).isEmpty())
    }

    @Test
    fun `confirmed in-app ad overlay rejects Blobs lucky wheel screen and accepts real Google end-card`() {
        val detector = RewardedAdNetworkDetector()
        val wheelScreen = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 1340, 800),
            children = listOf(
                UiNode("t1", "TextView", text = "ŞANSLI ÇARK", bounds = NodeRect(80, 20, 320, 70)),
                UiNode("t2", "TextView", text = "Büyük Ödül: 57,501", bounds = NodeRect(100, 120, 360, 170)),
                UiNode("t3", "TextView", text = "Ödül Kaydı", bounds = NodeRect(420, 120, 560, 170)),
                UiNode("t4", "TextView", text = "ÜCRETSİZ", bounds = NodeRect(940, 710, 1140, 760))
            )
        )
        assertFalse(detector.isConfirmedInAppAdOverlay(wheelScreen, 1340, 800))

        val googleEndCard = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 1340, 800),
            children = listOf(
                UiNode("f1", "TextView", text = "Google reklamları", bounds = NodeRect(500, 700, 800, 760)),
                UiNode("c1", "Button", text = "Yükleyin", bounds = NodeRect(850, 320, 1150, 410))
            )
        )
        assertTrue(detector.isConfirmedInAppAdOverlay(googleEndCard, 1340, 800))

        val playableAd = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 1340, 800),
            children = listOf(
                UiNode("c1", "Button", text = "Yükleyin", bounds = NodeRect(890, 660, 1080, 760)),
                UiNode("d1", "TextView", text = "Contains optional in-app purchases", bounds = NodeRect(240, 720, 900, 780))
            )
        )
        assertTrue(detector.isConfirmedInAppAdOverlay(playableAd, 1340, 800))
    }

    @Test
    fun `claim tap prompt matches Dokun ve Al and excludes purchase or exit dialogs`() {
        assertTrue(AdTextPatterns.isClaimTapPrompt("Dokun ve Al"))
        assertTrue(AdTextPatterns.isClaimTapPrompt("DOKUN VE AL!"))
        assertTrue(AdTextPatterns.isClaimTapPrompt("Tap to Claim"))
        assertTrue(AdTextPatterns.isClaimTapPrompt("Ekrana dokun"))
        assertFalse(AdTextPatterns.isClaimTapPrompt("Blobs'tan çıkılsın mı?"))
        assertFalse(AdTextPatterns.isClaimTapPrompt("Satın Al"))
        assertFalse(AdTextPatterns.isClaimTapPrompt("ÜCRETSİZ"))
    }
}
