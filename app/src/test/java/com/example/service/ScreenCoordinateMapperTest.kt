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
}