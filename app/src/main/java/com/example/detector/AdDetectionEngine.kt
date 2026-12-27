package com.example.detector

import kotlin.math.abs

/**
 * Google Play Creator Program uyumlu, tamamen uygulama içinde çalışan
 * özyinelemeli reklam düğümü tarama ve kapatma motoru.
 *
 * Sıralama:
 * - Öncelik 1: Kapsayıcı içinde veya ekranın 4 köşesinde tıklanabilir ve küçük (< 180px)
 *   ImageView / ImageButton / View düğümü
 * - Öncelik 2: Metin veya contentDescription değeri "×", "X", "✕", "←", "Geri", "Kapat" vb.
 * - Öncelik 3: Tam ekran (Interstitial) reklamda kapatma düğmesi yoksa Geri eylemi
 * - Döngü Koruması (Debounce): Aynı pencereye 800 ms içinde tekrar tıklamayı engeller
 */
class AdDetectionEngine(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastClickTime: Long = 0L
    private var lastWindowSignature: String? = null

    fun resetDebounce() {
        lastClickTime = 0L
        lastWindowSignature = null
    }

    fun scan(
        root: UiNode,
        windowSignature: String,
        config: DetectorConfig,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400
    ): Pair<ScanOutcome, Int> {
        val allNodes = mutableListOf<UiNode>()
        collectNodes(root, allNodes)

        val now = clockMs()
        val elapsed = now - lastClickTime
        if (lastWindowSignature == windowSignature && lastClickTime > 0L && elapsed < config.debounceMs) {
            return ScanOutcome.Debounced(
                windowSignature = windowSignature,
                elapsedMs = elapsed.coerceAtLeast(0L),
                thresholdMs = config.debounceMs
            ) to allNodes.size
        }

        // Reklam kapsayıcılarını (FrameLayout / WebView / Dialog) tara
        val adMatch = findAdContainerAndMarker(root, config.adMarkers)
            ?: return ScanOutcome.NoAdDetected(allNodes.size) to allNodes.size

        val (containerNode, matchedMarker) = adMatch
        val containerNodes = mutableListOf<UiNode>()
        collectNodes(containerNode, containerNodes)

        // Öncelik 1: Tıklanabilir küçük (< maxCloseButtonSizePx) ImageView / ImageButton / View
        val priority1Node = containerNodes.firstOrNull { node ->
            isSmallClickableCloseCandidate(
                node = node,
                container = containerNode,
                maxSizePx = config.maxCloseButtonSizePx,
                screenWidth = screenWidth,
                screenHeight = screenHeight
            )
        }
        if (priority1Node != null) {
            recordAction(now, windowSignature)
            return ScanOutcome.Closed(
                windowSignature = windowSignature,
                matchedMarker = matchedMarker,
                targetNode = priority1Node,
                priority = ClosePriority.PRIORITY_1_CORNER_CLICKABLE,
                actionDescription = "ACTION_CLICK → ${priority1Node.className} (${priority1Node.bounds.width}×${priority1Node.bounds.height}px)"
            ) to allNodes.size
        }

        // Öncelik 2: Kapatma sembolü veya kapatma anlamlı metin / contentDescription
        val priority2Node = containerNodes.firstOrNull { node ->
            isCloseSymbolNode(node)
        }
        if (priority2Node != null) {
            val label = priority2Node.text?.takeIf { it.isNotBlank() }
                ?: priority2Node.contentDescription.orEmpty()
            recordAction(now, windowSignature)
            return ScanOutcome.Closed(
                windowSignature = windowSignature,
                matchedMarker = matchedMarker,
                targetNode = priority2Node,
                priority = ClosePriority.PRIORITY_2_CLOSE_SYMBOL,
                actionDescription = "ACTION_CLICK → \"$label\" (${priority2Node.className})"
            ) to allNodes.size
        }

        // Öncelik 3: Tam ekran (Interstitial) reklamda kapatma düğmesi yoksa Geri eylemi
        val screenArea = (screenWidth.toLong() * screenHeight.toLong()).coerceAtLeast(1L)
        val isFullScreenAd = containerNode.bounds.area >= (screenArea * 0.78).toLong()
        if (isFullScreenAd && config.allowBackFallback) {
            recordAction(now, windowSignature)
            return ScanOutcome.Closed(
                windowSignature = windowSignature,
                matchedMarker = matchedMarker,
                targetNode = containerNode,
                priority = ClosePriority.PRIORITY_3_BACK_FALLBACK,
                actionDescription = "IN_APP_BACK → Tam ekran reklam kapatıldı"
            ) to allNodes.size
        }

        return ScanOutcome.NoActionFound(
            windowSignature = windowSignature,
            matchedMarker = matchedMarker
        ) to allNodes.size
    }

    private fun recordAction(now: Long, windowSignature: String) {
        lastClickTime = now
        lastWindowSignature = windowSignature
    }

    private fun collectNodes(node: UiNode, out: MutableList<UiNode>) {
        out += node
        for (child in node.children) {
            collectNodes(child, out)
        }
    }

    private fun findAdContainerAndMarker(
        root: UiNode,
        markers: List<String>,
        depth: Int = 0
    ): Pair<UiNode, String>? {
        val isContainer = root.className in DetectorConfig.AD_CONTAINERS
        if (depth > 0 && isContainer) {
            val marker = findMarkerInside(root, markers)
            if (marker != null) {
                return root to marker
            }
        }

        for (child in root.children) {
            val nested = findAdContainerAndMarker(child, markers, depth + 1)
            if (nested != null) return nested
        }

        if (depth == 0 && isContainer) {
            val marker = findMarkerInside(root, markers)
            if (marker != null) {
                return root to marker
            }
        }
        return null
    }

    private fun findMarkerInside(node: UiNode, markers: List<String>): String? {
        val textVal = node.text.orEmpty()
        val descVal = node.contentDescription.orEmpty()

        for (marker in markers) {
            val m = marker.trim()
            if (m.isEmpty()) continue
            val exactShortWord = m.equals("Ad", ignoreCase = true)
            if (exactShortWord) {
                val regex = Regex("""\bAd\b""", RegexOption.IGNORE_CASE)
                if (regex.containsMatchIn(textVal) || regex.containsMatchIn(descVal)) {
                    return marker
                }
            } else if (
                textVal.contains(m, ignoreCase = true) ||
                descVal.contains(m, ignoreCase = true)
            ) {
                return marker
            }
        }

        for (child in node.children) {
            val childMatch = findMarkerInside(child, markers)
            if (childMatch != null) return childMatch
        }
        return null
    }

    private fun isSmallClickableCloseCandidate(
        node: UiNode,
        container: UiNode,
        maxSizePx: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Boolean {
        if (!node.isClickable) return false
        if (node.className !in DetectorConfig.CLICKABLE_CLOSE_CLASSES) return false
        val b = node.bounds
        if (b.width <= 0 || b.height <= 0) return false
        if (b.width >= maxSizePx || b.height >= maxSizePx) return false

        // Kapsayıcı veya ekranın 4 köşesinden birine yakın olmalı
        val edgeTolerance = 220
        val nearContainerCorner = isNearAnyCorner(b, container.bounds, edgeTolerance)
        val screenRect = NodeRect(0, 0, screenWidth, screenHeight)
        val nearScreenCorner = isNearAnyCorner(b, screenRect, edgeTolerance)
        return nearContainerCorner || nearScreenCorner
    }

    private fun isNearAnyCorner(node: NodeRect, frame: NodeRect, tolerance: Int): Boolean {
        val nearLeft = abs(node.left - frame.left) <= tolerance
        val nearRight = abs(frame.right - node.right) <= tolerance
        val nearTop = abs(node.top - frame.top) <= tolerance
        val nearBottom = abs(frame.bottom - node.bottom) <= tolerance
        return (nearLeft || nearRight) && (nearTop || nearBottom)
    }

    private fun isCloseSymbolNode(node: UiNode): Boolean {
        val text = node.text?.trim().orEmpty()
        val desc = node.contentDescription?.trim().orEmpty()
        val maxLabelLength = 24
        return DetectorConfig.CLOSE_SYMBOLS.any { symbol ->
            if (symbol.length == 1) {
                text == symbol || desc == symbol
            } else {
                val textMatches = text.isNotEmpty() && text.length <= maxLabelLength &&
                    text.contains(symbol, ignoreCase = true)
                val descMatches = desc.isNotEmpty() && desc.length <= maxLabelLength &&
                    desc.contains(symbol, ignoreCase = true)
                textMatches || descMatches
            }
        }
    }
}
