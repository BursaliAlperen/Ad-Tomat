package com.example

import com.example.service.AutoAdCloserService
import com.example.service.AutomationTapPoints
import com.example.service.TargetAppStore
import org.junit.Assert.assertEquals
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
}
