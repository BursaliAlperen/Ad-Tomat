package com.example.service

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenCoordinateMapperTest {
    @Test fun mapsFullResolutionScreenshotWithoutOffset() {
        val point = ScreenCoordinateMapper.mapPoint(1200f, 850f, 1536, 917, 1536, 917)
        assertEquals(1200f, point.first, 0.001f)
        assertEquals(850f, point.second, 0.001f)
    }

    @Test fun scalesDownsampledLandscapeScreenshotToRealDisplay() {
        val point = ScreenCoordinateMapper.mapPoint(600f, 425f, 768, 459, 1536, 917)
        assertEquals(1200f, point.first, 0.001f)
        assertEquals(850f, point.second, 0.001f)
    }

    @Test fun handlesDifferentDisplayAspectRatioPerAxis() {
        val point = ScreenCoordinateMapper.mapPoint(384f, 229.5f, 768, 459, 1440, 860)
        assertEquals(720f, point.first, 0.001f)
        assertEquals(430f, point.second, 0.001f)
    }
    @Test fun handlesPortraitOrientation() {
        val point = ScreenCoordinateMapper.mapPoint(425f, 600f, 459, 768, 917, 1536)
        assertEquals(850f, point.first, 0.001f)
        assertEquals(1200f, point.second, 0.001f)
    }
    @Test fun mapsTemplateCenterRatherThanTopLeftCorner() {
        val point = ScreenCoordinateMapper.mapMatchCenter(
            matchX = 100, matchY = 200, matchWidth = 40, matchHeight = 20,
            sourceWidth = 768, sourceHeight = 459,
            displayWidth = 1536, displayHeight = 918
        )
        assertEquals(240f, point.first, 0.001f)
        assertEquals(420f, point.second, 0.001f)
    }

    @Test fun mapsTemplateCenterWithNonUniformDisplayScaling() {
        val point = ScreenCoordinateMapper.mapMatchCenter(
            matchX = 100, matchY = 200, matchWidth = 40, matchHeight = 20,
            sourceWidth = 768, sourceHeight = 459,
            displayWidth = 1440, displayHeight = 860
        )
        assertEquals(225f, point.first, 0.001f)
        assertEquals(393.33334f, point.second, 0.01f)
    }

}