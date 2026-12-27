package com.example

import com.example.detector.AdDetectionEngine
import com.example.detector.AdScenario
import com.example.detector.ClosePriority
import com.example.detector.DetectorConfig
import com.example.detector.NodeRect
import com.example.detector.ScanOutcome
import com.example.detector.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdDetectionEngineTest {

    @Test
    fun `banner selects priority 1 small clickable corner button`() {
        var fakeTime = 1_000L
        val engine = AdDetectionEngine { fakeTime }
        val scenario = AdScenario.ADMOB_BANNER
        val (outcome, count) = engine.scan(
            root = scenario.buildNodeTree(),
            windowSignature = scenario.windowSignature,
            config = DetectorConfig()
        )
        assertTrue(count >= 4)
        assertTrue(outcome is ScanOutcome.Closed)
        val closed = outcome as ScanOutcome.Closed
        assertEquals(ClosePriority.PRIORITY_1_CORNER_CLICKABLE, closed.priority)
        assertEquals("Google reklamları", closed.matchedMarker)
    }

    @Test
    fun `interstitial left corner matches priority 1`() {
        val engine = AdDetectionEngine { 2_000L }
        val scenario = AdScenario.INTERSTITIAL_LEFT
        val (outcome, _) = engine.scan(
            root = scenario.buildNodeTree(),
            windowSignature = scenario.windowSignature,
            config = DetectorConfig()
        )
        assertTrue(outcome is ScanOutcome.Closed)
        assertEquals(
            ClosePriority.PRIORITY_1_CORNER_CLICKABLE,
            (outcome as ScanOutcome.Closed).priority
        )
    }

    @Test
    fun `rewarded text button larger than 180px falls through to priority 2`() {
        val engine = AdDetectionEngine { 3_000L }
        val scenario = AdScenario.REWARDED_CLOSE_TEXT
        val (outcome, _) = engine.scan(
            root = scenario.buildNodeTree(),
            windowSignature = scenario.windowSignature,
            config = DetectorConfig(maxCloseButtonSizePx = 180)
        )
        assertTrue(outcome is ScanOutcome.Closed)
        val closed = outcome as ScanOutcome.Closed
        assertEquals(ClosePriority.PRIORITY_2_CLOSE_SYMBOL, closed.priority)
        assertEquals("Geri bildirim gönderin", closed.matchedMarker)
    }

    @Test
    fun `fullscreen interstitial without close button triggers priority 3 back fallback`() {
        val engine = AdDetectionEngine { 4_000L }
        val scenario = AdScenario.FULLSCREEN_NO_BUTTON
        val (outcome, _) = engine.scan(
            root = scenario.buildNodeTree(),
            windowSignature = scenario.windowSignature,
            config = DetectorConfig(allowBackFallback = true)
        )
        assertTrue(outcome is ScanOutcome.Closed)
        assertEquals(
            ClosePriority.PRIORITY_3_BACK_FALLBACK,
            (outcome as ScanOutcome.Closed).priority
        )
    }

    @Test
    fun `debounce blocks repeated scan within 800ms and allows after threshold`() {
        var fakeTime = 10_000L
        val engine = AdDetectionEngine { fakeTime }
        val scenario = AdScenario.INTERSTITIAL_RIGHT
        val config = DetectorConfig(debounceMs = 800L)

        val (first, _) = engine.scan(scenario.buildNodeTree(), scenario.windowSignature, config)
        assertTrue(first is ScanOutcome.Closed)

        fakeTime = 10_400L
        val (second, _) = engine.scan(scenario.buildNodeTree(), scenario.windowSignature, config)
        assertTrue(second is ScanOutcome.Debounced)
        assertEquals(400L, (second as ScanOutcome.Debounced).elapsedMs)

        fakeTime = 10_850L
        val (third, _) = engine.scan(scenario.buildNodeTree(), scenario.windowSignature, config)
        assertTrue(third is ScanOutcome.Closed)
    }

    @Test
    fun `clean tree without markers returns no ad detected`() {
        val engine = AdDetectionEngine { 5_000L }
        val cleanRoot = UiNode(
            id = "home",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 1080, 2400),
            children = listOf(
                UiNode(
                    id = "title",
                    className = "TextView",
                    text = "Merhaba Kullanıcı",
                    bounds = NodeRect(24, 48, 500, 120)
                )
            )
        )
        val (outcome, _) = engine.scan(cleanRoot, "home_clean", DetectorConfig())
        assertTrue(outcome is ScanOutcome.NoAdDetected)
    }
}
