package com.example.detector

import kotlin.random.Random

data class VisionCornerMatch(
    val cornerLabel: String,
    val detectedToken: String,
    val tapX: Int,
    val tapY: Int,
    val jitterX: Int,
    val jitterY: Int,
    val preClickDelayMs: Long,
    val reason: String
)

data class VisionTriggerInput(
    val ocrEnabled: Boolean,
    val isTreeEmptyOrOpaque: Boolean,
    val isFullscreenTransition: Boolean,
    val recentAdWindowActive: Boolean,
    val screenWidth: Int = 1080,
    val screenHeight: Int = 2400,
    val simulatedCornerToken: String? = null,
    val simulatedCornerIndex: Int = 1 // 0: sol üst, 1: sağ üst, 2: sol alt, 3: sağ alt
)

/**
 * Opsiyonel ve akıllı tetiklemeli Görsel / OCR yedek katmanı.
 * Pil koruması için sürekli çalışmaz; yalnızca ağaç boşsa, şüpheli tam ekran
 * geçişi varsa veya yakın zamanda reklam algılandıysa 4 köşeyi tarar.
 *
 * Not: Creator Program uyumluluğu nedeniyle MediaProjection izni talep edilmez;
 * uygulama içi simülasyon / analizör modunda çalışır.
 */
class HybridVisionFallback(
    private val random: Random = Random.Default
) {
    private val tokens = listOf("×", "X", "✕", "Close", "Kapat", "Atla", "Skip", "Geri")

    fun shouldTrigger(input: VisionTriggerInput): Boolean {
        if (!input.ocrEnabled) return false
        return input.isTreeEmptyOrOpaque || input.isFullscreenTransition || input.recentAdWindowActive
    }

    fun scanCorners(input: VisionTriggerInput): VisionCornerMatch? {
        if (!shouldTrigger(input)) return null
        val token = input.simulatedCornerToken?.trim()
            ?.takeIf { candidate -> tokens.any { it.equals(candidate, ignoreCase = true) } }
            ?: return null

        val cornerIndex = input.simulatedCornerIndex.coerceIn(0, 3)
        val (cornerName, baseX, baseY) = when (cornerIndex) {
            0 -> Triple("Sol Üst", 96, 128)
            1 -> Triple("Sağ Üst", input.screenWidth - 96, 128)
            2 -> Triple("Sol Alt", 96, input.screenHeight - 140)
            else -> Triple("Sağ Alt", input.screenWidth - 96, input.screenHeight - 140)
        }

        val jitterX = signedJitter()
        val jitterY = signedJitter()
        val delayMs = random.nextLong(120L, 351L)

        val reason = when {
            input.isTreeEmptyOrOpaque -> "Erişilebilirlik ağacı boş (Unity/Canvas)"
            input.isFullscreenTransition -> "Şüpheli tam ekran geçişi"
            else -> "Yakın reklam zaman penceresi"
        }

        return VisionCornerMatch(
            cornerLabel = cornerName,
            detectedToken = token,
            tapX = (baseX + jitterX).coerceIn(0, input.screenWidth),
            tapY = (baseY + jitterY).coerceIn(0, input.screenHeight),
            jitterX = jitterX,
            jitterY = jitterY,
            preClickDelayMs = delayMs,
            reason = reason
        )
    }

    private fun signedJitter(): Int {
        val magnitude = random.nextInt(4, 11) // ±4..10 px
        return if (random.nextBoolean()) magnitude else -magnitude
    }
}
