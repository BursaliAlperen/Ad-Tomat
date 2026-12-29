package com.example

import com.example.detector.AdScenario
import com.example.detector.AntiLoopGuard
import com.example.detector.CloseMemoryStore
import com.example.detector.ConfidenceDecision
import com.example.detector.ContextProfile
import com.example.detector.ContextProfileManager
import com.example.detector.DeviceContextSnapshot
import com.example.detector.GuardDecision
import com.example.detector.HybridVisionFallback
import com.example.detector.IntentClassification
import com.example.detector.NodeRect
import com.example.detector.ScoringContext
import com.example.detector.SmartAdConfidenceEngine
import com.example.detector.SmartStateMachine
import com.example.detector.UiNode
import com.example.detector.UserIntentDetector
import com.example.detector.VisionTriggerInput
import com.example.detector.WindowType
import com.example.rewarded.AdTextPatterns
import com.example.rewarded.DetectedAdNetwork
import com.example.rewarded.RewardButtonDecision
import com.example.rewarded.RewardButtonDetector
import com.example.rewarded.RewardVerificationHelper
import com.example.rewarded.RewardedAdNetworkDetector
import com.example.rewarded.RewardedAdSessionController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartAndRewardedEngineTest {

    @Test
    fun `smart confidence engine scores obvious interstitial above 70`() {
        val engine = SmartAdConfidenceEngine()
        val tree = AdScenario.INTERSTITIAL_RIGHT.buildNodeTree()
        val result = engine.evaluate(
            root = tree,
            context = ScoringContext(
                packageName = "com.android.chrome",
                windowName = "interstitial_right_corner_v1",
                windowType = WindowType.FULLSCREEN_ACTIVITY,
                secondsSinceTargetEntered = 12L,
                millisSinceLastUserTap = 800L
            )
        )
        assertTrue("Expected score >= 70, got ${result.breakdown.totalScore}", result.breakdown.totalScore >= 70)
        assertEquals(ConfidenceDecision.AUTO_CLOSE, result.decision)
    }

    @Test
    fun `user intent detector grants 15s grace on home exit and catches redirect otherwise`() {
        var now = 10_000L
        val detector = UserIntentDetector { now }
        detector.recordHomeOrRecentsPress()
        val exitResult = detector.evaluateTransition("com.target", "com.launcher")
        assertEquals(IntentClassification.USER_EXIT, exitResult.classification)
        assertTrue(exitResult.suppressAutoReturn)
        assertEquals(15_000L, exitResult.gracePeriodMs)

        now = 30_000L
        val redirectResult = detector.evaluateTransition("com.target", "com.android.vending", "market://details?id=x")
        assertEquals(IntentClassification.LIKELY_REDIRECT, redirectResult.classification)
        assertFalse(redirectResult.suppressAutoReturn)
    }

    @Test
    fun `close memory store matches fast path and disables 24h after negative feedback`() {
        var now = 1_000L
        val store = CloseMemoryStore(prefs = null, clockMs = { now })
        val tree = AdScenario.ADMOB_BANNER.buildNodeTree()
        val closeBtn = tree.children.first().children.first { it.isClickable }
        val saved = store.recordSuccess("com.target", "banner_v1", closeBtn, "FrameLayout")
        assertNotNull(store.findMatchingNode(tree, "com.target", "banner_v1"))

        store.applyNegativeFeedback(saved.id)
        assertNull(store.findMatchingNode(tree, "com.target", "banner_v1"))

        now += CloseMemoryStore.NEGATIVE_COOLDOWN_MS + 100L
        assertNotNull(store.findMatchingNode(tree, "com.target", "banner_v1"))
    }

    @Test
    fun `state machine exponential cooldown follows 1_5s 3s 6s 15s`() {
        val sm = SmartStateMachine()
        assertEquals(1_500L, sm.enterCooldown())
        assertEquals(3_000L, sm.enterCooldown())
        assertEquals(6_000L, sm.enterCooldown())
        assertEquals(15_000L, sm.enterCooldown())
    }

    @Test
    fun `vision fallback triggers only when enabled and condition met with 4-10px jitter`() {
        val ocr = HybridVisionFallback()
        assertNull(ocr.scanCorners(VisionTriggerInput(false, true, true, true, simulatedCornerToken = "Skip")))
        val hit = ocr.scanCorners(VisionTriggerInput(true, true, false, false, simulatedCornerToken = "Atla", simulatedCornerIndex = 1))
        assertNotNull(hit)
        assertEquals("Sağ Üst", hit!!.cornerLabel)
        assertTrue(kotlin.math.abs(hit.jitterX) in 4..10)
        assertTrue(hit.preClickDelayMs in 120L..350L)
    }

    @Test
    fun `context profile auto switches to ECO under 15 percent battery`() {
        val mgr = ContextProfileManager()
        val (effective, _) = mgr.resolveEffectiveProfile(
            preferredProfile = ContextProfile.GAME,
            autoAdjustEnabled = true,
            snapshot = DeviceContextSnapshot(batteryPercent = 12, isLandscape = true, hourOfDay = 14, kickoutsLast5Min = 4)
        )
        assertEquals(ContextProfile.ECO, effective)
    }

    @Test
    fun `anti loop triggers 10s quiet wait after 3 consecutive failures`() {
        val now = 5_000L
        val guard = AntiLoopGuard(clockMs = { now })
        guard.recordClick("win", false)
        guard.recordClick("win", false)
        guard.recordClick("win", false)
        assertTrue(guard.canClickWindow("other_win") is GuardDecision.QuietWait)
    }

    @Test
    fun `countdown regex extracts seconds from TR and EN labels`() {
        assertEquals(5, AdTextPatterns.extractCountdownSeconds("Skip in 5"))
        assertEquals(12, AdTextPatterns.extractCountdownSeconds("12 saniye sonra atla"))
        assertEquals(8, AdTextPatterns.extractCountdownSeconds("Reklamı kapat (8)"))
    }

    @Test
    fun `reward button detector blocks purchase text and auto clicks strong watch ad button`() {
        val detector = RewardButtonDetector { 1_000L }
        val purchaseTree = UiNode(
            "r", "FrameLayout", bounds = NodeRect(0, 0, 1080, 2400),
            children = listOf(UiNode("b", "Button", text = "Satın Al - Reklamsız", isClickable = true, bounds = NodeRect(200, 1200, 800, 1380)))
        )
        val blocked = detector.detectBestButton(purchaseTree, "com.game", setOf("com.game"), true, false)
        assertEquals(RewardButtonDecision.BLOCKED_PURCHASE, blocked?.decision)

        val watchTree = UiNode(
            "r", "FrameLayout", bounds = NodeRect(0, 0, 1080, 2400),
            children = listOf(UiNode("w", "Button", text = "Reklam İzle", isClickable = true, bounds = NodeRect(200, 1200, 800, 1380)))
        )
        val match = detector.detectBestButton(watchTree, "com.game", setOf("com.game"), true, false)
        assertEquals(RewardButtonDecision.AUTO_CLICK, match?.decision)
    }

    @Test
    fun `reward network detector separates banner footer from rewarded ad session`() {
        val nd = RewardedAdNetworkDetector()
        val banner = UiNode(
            "r", "FrameLayout", bounds = NodeRect(0, 2000, 1080, 2400),
            children = listOf(UiNode("t", "TextView", text = "Google reklamları", bounds = NodeRect(0, 2000, 400, 2060)))
        )
        val assessment = nd.assessWindow("com.google.android.gms.ads", "AdBanner", WindowType.POPUP, banner, false)
        assertTrue(assessment.isBannerOnly)
        assertFalse(assessment.isAdSessionWindow)

        val unityAd = UiNode("r", "FrameLayout", bounds = NodeRect(0, 0, 1080, 2400))
        val session = nd.assessWindow("com.unity3d.services.ads", "AdUnitActivity", WindowType.FULLSCREEN_ACTIVITY, unityAd, false)
        assertTrue(session.isAdSessionWindow)
        assertEquals(DetectedAdNetwork.UNITY_ADS, session.network)
    }

    @Test
    fun `reward verification detects granted token and blocks 10s on failure`() {
        val verifier = RewardVerificationHelper { 1_000L }
        val okTree = UiNode("r", "FrameLayout", bounds = NodeRect(0, 0, 1080, 2400), children = listOf(UiNode("t", "TextView", text = "Tebrikler! +50", bounds = NodeRect(0, 0, 400, 100))))
        assertTrue(verifier.verifyRewardGranted(okTree).rewardGranted)

        val failTree = UiNode("r", "FrameLayout", bounds = NodeRect(0, 0, 1080, 2400), children = listOf(UiNode("t", "TextView", text = "Ana Menü", bounds = NodeRect(0, 0, 400, 100))))
        assertFalse(verifier.verifyRewardGranted(failTree).rewardGranted)
        assertTrue(verifier.isRetryBlocked())
    }

    @Test
    fun `rewarded controller respects battery eco guard under 15 percent`() {
        val ctrl = RewardedAdSessionController()
        ctrl.enforceBatteryGuard(10)
        assertFalse(ctrl.snapshot.value.enabled)
    }

    @Test
    fun `landscape google rewarded overlay ignores feedback install mute and clicks left arrow`() {
        val ctrl = RewardedAdSessionController()
        val nd = RewardedAdNetworkDetector()

        val landscapeAd = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 2400, 1080),
            children = listOf(
                UiNode("mute_btn", "ImageButton", contentDescription = "Mute audio", isClickable = true, bounds = NodeRect(72, 48, 152, 128)),
                UiNode("install_btn", "Button", text = "Yükleyin", isClickable = true, bounds = NodeRect(1520, 420, 2120, 560)),
                UiNode("google_label", "TextView", text = "Google reklamları", bounds = NodeRect(1020, 860, 1380, 910)),
                UiNode("feedback_btn", "Button", text = "Geri bildirim gönderin", isClickable = true, bounds = NodeRect(880, 920, 1210, 990)),
                UiNode("why_btn", "Button", text = "Neden bu reklam?", isClickable = true, bounds = NodeRect(1230, 920, 1560, 990)),
                UiNode("left_dismiss_arrow", "ImageButton", text = "←", isClickable = true, bounds = NodeRect(24, 860, 84, 920))
            )
        )

        assertTrue(nd.isFullscreenAdOverlay(landscapeAd, 2400, 1080))
        val chosen = ctrl.findPrioritizedCloseOrSkipNode(landscapeAd, screenWidth = 2400, screenHeight = 1080, allowCornerIconFallback = true)
        assertNotNull(chosen)
        assertEquals("left_dismiss_arrow", chosen?.id)
    }

    @Test
    fun `close finder never clicks feedback button even when no arrow exists`() {
        val ctrl = RewardedAdSessionController()
        val trapTree = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 2400, 1080),
            children = listOf(
                UiNode("feedback_btn", "Button", text = "Geri bildirim gönderin", isClickable = true, bounds = NodeRect(880, 920, 1210, 990)),
                UiNode("install_btn", "Button", text = "Yükleyin", isClickable = true, bounds = NodeRect(1520, 420, 2120, 560)),
                UiNode("mute_btn", "ImageButton", contentDescription = "Volume Mute", isClickable = true, bounds = NodeRect(40, 40, 110, 110))
            )
        )
        val chosen = ctrl.findPrioritizedCloseOrSkipNode(trapTree, screenWidth = 2400, screenHeight = 1080, allowCornerIconFallback = true)
        assertNull(chosen)
    }

    @Test
    fun `close finder matches empty-text sdk close button by resource id`() {
        val ctrl = RewardedAdSessionController()
        val sdkTree = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 2400, 1080),
            children = listOf(
                UiNode("com.applovin:id/al_skip_button", "ImageView", isClickable = true, bounds = NodeRect(2280, 36, 2364, 120))
            )
        )
        val chosen = ctrl.findPrioritizedCloseOrSkipNode(sdkTree, screenWidth = 2400, screenHeight = 1080)
        assertEquals("com.applovin:id/al_skip_button", chosen?.id)
    }

    @Test
    fun `play store popup closer clicks X and skips adjacent search icon and install button`() {
        val ctrl = RewardedAdSessionController()
        val playDialog = UiNode(
            id = "dialog_root",
            className = "FrameLayout",
            bounds = NodeRect(580, 340, 1980, 1540),
            children = listOf(
                UiNode("com.android.vending:id/search_btn", "ImageView", contentDescription = "Ara", isClickable = true, bounds = NodeRect(1740, 380, 1820, 460)),
                UiNode("com.android.vending:id/close_btn", "ImageView", contentDescription = "Kapat", isClickable = true, bounds = NodeRect(1840, 380, 1920, 460)),
                UiNode("com.android.vending:id/install_btn", "Button", text = "Yükle", isClickable = true, bounds = NodeRect(680, 840, 960, 940))
            )
        )
        val chosen = ctrl.findPopupCloseNode(playDialog)
        assertNotNull(chosen)
        assertEquals("com.android.vending:id/close_btn", chosen?.id)
    }

    @Test
    fun `standalone corner countdown detects bare 15 timer badge`() {
        val ctrl = RewardedAdSessionController()
        val adTree = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 2560, 1600),
            children = listOf(
                UiNode("timer", "TextView", text = "15", isClickable = false, bounds = NodeRect(2460, 28, 2520, 84))
            )
        )
        assertEquals(15, ctrl.findStandaloneCornerCountdown(adTree, 2560, 1600))
    }
}
