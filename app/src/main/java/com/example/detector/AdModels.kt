package com.example.detector

/**
 * Ekran koordinatlarını temsil eden salt okunur dikdörtgen model.
 */
data class NodeRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height.toLong()
}

/**
 * Uygulama içi reklam algılama ve kapatma motorunun özyinelemeli taradığı UI düğümü.
 */
data class UiNode(
    val id: String,
    val className: String,
    val text: String? = null,
    val contentDescription: String? = null,
    val isClickable: Boolean = false,
    val bounds: NodeRect,
    val children: List<UiNode> = emptyList()
)

enum class ClosePriority(val code: String, val label: String) {
    PRIORITY_1_CORNER_CLICKABLE("P1", "Öncelik 1 · Köşe Butonu"),
    PRIORITY_2_CLOSE_SYMBOL("P2", "Öncelik 2 · Kapatma Sembolü"),
    PRIORITY_3_BACK_FALLBACK("P3", "Öncelik 3 · Geri Eylemi")
}

sealed interface ScanOutcome {
    data class Closed(
        val windowSignature: String,
        val matchedMarker: String,
        val targetNode: UiNode?,
        val priority: ClosePriority,
        val actionDescription: String
    ) : ScanOutcome

    data class Debounced(
        val windowSignature: String,
        val elapsedMs: Long,
        val thresholdMs: Long
    ) : ScanOutcome

    data class NoAdDetected(val scannedNodeCount: Int) : ScanOutcome

    data class NoActionFound(
        val windowSignature: String,
        val matchedMarker: String
    ) : ScanOutcome
}

data class ScanEvent(
    val id: Long,
    val timestampMs: Long,
    val scenarioTitle: String,
    val outcome: ScanOutcome,
    val scannedNodes: Int,
    val durationMicros: Long
)

data class DetectorConfig(
    val enabled: Boolean = true,
    val debounceMs: Long = 800L,
    val maxCloseButtonSizePx: Int = 180,
    val allowBackFallback: Boolean = true,
    val adMarkers: List<String> = DEFAULT_AD_MARKERS
) {
    companion object {
        val DEFAULT_AD_MARKERS = listOf(
            "Google reklamları",
            "Geri bildirim gönderin",
            "Neden bu reklam?",
            "Reklamı kapat",
            "Close",
            "Kapat",
            "Ad",
            "Sponsored"
        )

        val CLOSE_SYMBOLS = listOf(
            "×", "X", "✕", "←", "Geri", "Kapat", "Close", "Reklamı kapat"
        )

        val AD_CONTAINERS = setOf(
            "FrameLayout",
            "WebView",
            "Dialog",
            "android.widget.FrameLayout",
            "android.webkit.WebView",
            "android.app.Dialog"
        )

        val CLICKABLE_CLOSE_CLASSES = setOf(
            "ImageView",
            "ImageButton",
            "View",
            "android.widget.ImageView",
            "android.widget.ImageButton",
            "android.view.View"
        )
    }
}

enum class CloseCorner {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    NONE
}

/**
 * Uygulama içi interaktif test sahası için gerçekçi reklam yerleşimi senaryoları.
 */
enum class AdScenario(
    val title: String,
    val shortTitle: String,
    val subtitle: String,
    val windowSignature: String,
    val adTypeLabel: String,
    val isFullScreen: Boolean,
    val corner: CloseCorner,
    val markerText: String,
    val expectedPriority: ClosePriority
) {
    ADMOB_BANNER(
        title = "AdMob Banner",
        shortTitle = "Banner",
        subtitle = "Alt şerit reklamı, sağ üstte küçük tıklanabilir ImageButton.",
        windowSignature = "admob_banner_bottom_v1",
        adTypeLabel = "Banner",
        isFullScreen = false,
        corner = CloseCorner.TOP_RIGHT,
        markerText = "Google reklamları",
        expectedPriority = ClosePriority.PRIORITY_1_CORNER_CLICKABLE
    ),
    INTERSTITIAL_LEFT(
        title = "Interstitial (Sol Köşe)",
        shortTitle = "Sol Köşe",
        subtitle = "Tam ekran reklam, sol üst köşede 108x108 ImageView kapatma butonu.",
        windowSignature = "interstitial_left_corner_v1",
        adTypeLabel = "Interstitial",
        isFullScreen = true,
        corner = CloseCorner.TOP_LEFT,
        markerText = "Neden bu reklam?",
        expectedPriority = ClosePriority.PRIORITY_1_CORNER_CLICKABLE
    ),
    INTERSTITIAL_RIGHT(
        title = "Interstitial (Sağ Köşe)",
        shortTitle = "Sağ Köşe",
        subtitle = "WebView kapsayıcılı tam ekran reklam, sağ üstte küçük kapatma ikonu.",
        windowSignature = "interstitial_right_corner_v1",
        adTypeLabel = "Interstitial",
        isFullScreen = true,
        corner = CloseCorner.TOP_RIGHT,
        markerText = "Sponsored",
        expectedPriority = ClosePriority.PRIORITY_1_CORNER_CLICKABLE
    ),
    REWARDED_CLOSE_TEXT(
        title = "Ödüllü Reklam (Metin)",
        shortTitle = "Ödüllü",
        subtitle = "Geniş 'Kapat' metin düğmesi ile Öncelik 2 eşleşmesini test eder.",
        windowSignature = "rewarded_text_close_v1",
        adTypeLabel = "Ödüllü",
        isFullScreen = true,
        corner = CloseCorner.TOP_RIGHT,
        markerText = "Geri bildirim gönderin",
        expectedPriority = ClosePriority.PRIORITY_2_CLOSE_SYMBOL
    ),
    OVERLAY_BOTTOM_LEFT(
        title = "Overlay (Sol Alt Köşe)",
        shortTitle = "Sol Alt",
        subtitle = "Dialog penceresi içinde sol alt köşede küçük kapatma düğmesi.",
        windowSignature = "overlay_dialog_bl_v1",
        adTypeLabel = "Overlay",
        isFullScreen = false,
        corner = CloseCorner.BOTTOM_LEFT,
        markerText = "Reklamı kapat",
        expectedPriority = ClosePriority.PRIORITY_1_CORNER_CLICKABLE
    ),
    FULLSCREEN_NO_BUTTON(
        title = "Butonsuz Tam Ekran",
        shortTitle = "Geri Eylemi",
        subtitle = "Kapatma düğmesi yok; motor Öncelik 3 Geri eylemini tetikler.",
        windowSignature = "interstitial_no_close_btn_v1",
        adTypeLabel = "Interstitial",
        isFullScreen = true,
        corner = CloseCorner.NONE,
        markerText = "Ad",
        expectedPriority = ClosePriority.PRIORITY_3_BACK_FALLBACK
    );

    /**
     * Senaryoya karşılık gelen gerçekçi `FrameLayout / WebView / Dialog` düğüm ağacını üretir.
     */
    fun buildNodeTree(screenWidth: Int = 1080, screenHeight: Int = 2400): UiNode {
        val containerBounds = if (isFullScreen) {
            NodeRect(0, 0, screenWidth, screenHeight)
        } else if (this == OVERLAY_BOTTOM_LEFT) {
            NodeRect(60, (screenHeight * 0.28f).toInt(), screenWidth - 60, (screenHeight * 0.72f).toInt())
        } else {
            NodeRect(0, screenHeight - 360, screenWidth, screenHeight)
        }

        val containerClass = when (this) {
            OVERLAY_BOTTOM_LEFT -> "Dialog"
            INTERSTITIAL_RIGHT, FULLSCREEN_NO_BUTTON -> "WebView"
            else -> "FrameLayout"
        }

        val children = mutableListOf<UiNode>()

        // Reklam işaretçi düğümü
        children += UiNode(
            id = "${windowSignature}_marker",
            className = "TextView",
            text = markerText,
            contentDescription = markerText,
            isClickable = false,
            bounds = NodeRect(
                left = containerBounds.left + 32,
                top = containerBounds.top + 32,
                right = containerBounds.left + 460,
                bottom = containerBounds.top + 104
            )
        )

        // Kapatma düğümü (senaryoya göre Öncelik 1 veya 2 veya hiç yok)
        when (this) {
            ADMOB_BANNER -> {
                children += UiNode(
                    id = "${windowSignature}_close_btn",
                    className = "ImageButton",
                    text = null,
                    contentDescription = "Reklam ikonu",
                    isClickable = true,
                    bounds = NodeRect(containerBounds.right - 132, containerBounds.top + 16, containerBounds.right - 24, containerBounds.top + 124)
                )
            }
            INTERSTITIAL_LEFT -> {
                children += UiNode(
                    id = "${windowSignature}_close_left",
                    className = "ImageView",
                    text = null,
                    contentDescription = "Ad choice close",
                    isClickable = true,
                    bounds = NodeRect(24, 48, 132, 156)
                )
            }
            INTERSTITIAL_RIGHT -> {
                children += UiNode(
                    id = "${windowSignature}_close_right",
                    className = "View",
                    text = null,
                    contentDescription = "dismiss_button",
                    isClickable = true,
                    bounds = NodeRect(screenWidth - 144, 48, screenWidth - 28, 164)
                )
            }
            REWARDED_CLOSE_TEXT -> {
                // Boyut > 180px olduğu için Öncelik 1 atlanır, Öncelik 2 sembol/metin eşleşir
                children += UiNode(
                    id = "${windowSignature}_close_text",
                    className = "Button",
                    text = "Kapat",
                    contentDescription = "Kapat",
                    isClickable = true,
                    bounds = NodeRect(screenWidth - 280, 48, screenWidth - 24, 156)
                )
            }
            OVERLAY_BOTTOM_LEFT -> {
                children += UiNode(
                    id = "${windowSignature}_close_bl",
                    className = "ImageButton",
                    text = null,
                    contentDescription = "✕",
                    isClickable = true,
                    bounds = NodeRect(
                        containerBounds.left + 20,
                        containerBounds.bottom - 128,
                        containerBounds.left + 128,
                        containerBounds.bottom - 20
                    )
                )
            }
            FULLSCREEN_NO_BUTTON -> {
                // Bilerek kapatma düğmesi eklenmedi -> Öncelik 3 Geri eylemi test edilir
            }
        }

        // İç reklam gövde düğümü
        children += UiNode(
            id = "${windowSignature}_body",
            className = "WebView",
            text = title,
            contentDescription = subtitle,
            isClickable = false,
            bounds = NodeRect(
                left = containerBounds.left + 24,
                top = containerBounds.top + 140,
                right = containerBounds.right - 24,
                bottom = (containerBounds.bottom - 140).coerceAtLeast(containerBounds.top + 220)
            )
        )

        return UiNode(
            id = "${windowSignature}_root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, screenWidth, screenHeight),
            children = listOf(
                UiNode(
                    id = "${windowSignature}_container",
                    className = containerClass,
                    contentDescription = adTypeLabel,
                    bounds = containerBounds,
                    children = children
                )
            )
        )
    }
}
