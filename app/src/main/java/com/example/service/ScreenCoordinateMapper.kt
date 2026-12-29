package com.example.service

/** Maps coordinates from a captured bitmap into Android's real display coordinate space. */
object ScreenCoordinateMapper {
    fun scaleFactors(sourceWidth: Int, sourceHeight: Int, displayWidth: Int, displayHeight: Int): Pair<Float, Float> {
        require(sourceWidth > 0 && sourceHeight > 0) { "Screenshot dimensions must be positive" }
        require(displayWidth > 0 && displayHeight > 0) { "Display dimensions must be positive" }
        return displayWidth.toFloat() / sourceWidth.toFloat() to
            displayHeight.toFloat() / sourceHeight.toFloat()
    }

    fun mapPoint(x: Float, y: Float, sourceWidth: Int, sourceHeight: Int, displayWidth: Int, displayHeight: Int): Pair<Float, Float> {
        val (scaleX, scaleY) = scaleFactors(sourceWidth, sourceHeight, displayWidth, displayHeight)
        return x * scaleX to y * scaleY
    }
}