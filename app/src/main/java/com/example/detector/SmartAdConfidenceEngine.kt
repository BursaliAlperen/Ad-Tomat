package com.example.detector

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class WindowType(val label: String, val scoreWeight: Int) {
    TYPE_APPLICATION_OVERLAY("Overlay Pencere", 12),
    TYPE_SYSTEM_ALERT("Sistem Uyarısı", 12),
    DIALOG("Dialog", 10),
    POPUP("Popup", 9),
    FULLSCREEN_ACTIVITY("Tam Ekran Activity", 10),
    NORMAL_APP("Normal Uygulama", 0)
}

enum class ConfidenceDecision(val label: String) {
    AUTO_CLOSE("Otomatik Kapat"),
    OBSERVE("Gözlem Modu"),
    IGNORE("Müdahale Yok")
}

data class ScoreBreakdown(
    val textScore: Int = 0,       // max 30
    val geometryScore: Int = 0,   // max 22
    val hierarchyScore: Int = 0,  // max 16
    val windowTypeScore: Int = 0, // max 12
    val timingScore: Int = 0,     // max 12
    val packageScore: Int = 0     // max 8
) {
    val totalScore: Int
        get() = (textScore + geometryScore + hierarchyScore + windowTypeScore + timingScore + packageScore)
            .coerceIn(0, 100)
}

data class ScoringContext(
    val packageName: String,
    val windowName: String,
    val windowType: WindowType,
    val secondsSinceTargetEntered: Long,
    val millisSinceLastUserTap: Long,
    val screenWidth: Int = 1080,
    val screenHeight: Int = 2400,
    val density: Float = 2.75f,
    val autoCloseThreshold: Int = 70,
    val observeThreshold: Int = 45,
    val extraMarkers: List<String> = emptyList()
)

data class ScoredCandidate(
    val node: UiNode,
    val matchedLabel: String?,
    val breakdown: ScoreBreakdown,
    val decision: ConfidenceDecision,
    val explanation: String
)

/**
 * 0–100 arası çok sinyalli reklam güven skoru hesaplama motoru.
 * Sinyaller: Metin (Levenshtein/fuzzy), Geometri, Hiyerarşi, Pencere Tipi, Zamanlama, Paket İtibarı.
 */
class SmartAdConfidenceEngine {

    private val knownMarkers = listOf(
        "Google reklamları",
        "Geri bildirim gönderin",
        "Neden bu reklam?",
        "Reklamı kapat",
        "Sponsored",
        "Close",
        "Kapat",
        "Atla",
        "Skip",
        "Geri",
        "Ad",
        "×",
        "X",
        "✕"
    )

    private val knownRedirectOrAdPackages = setOf(
        "com.android.chrome",
        "com.android.vending",
        "com.google.android.gms",
        "com.sec.android.app.sbrowser",
        "org.mozilla.firefox",
        "com.example.ads.overlay"
    )

    fun evaluate(root: UiNode, context: ScoringContext): ScoredCandidate {
        val allNodes = mutableListOf<UiNode>()
        collectNodes(root, allNodes)

        val container = findBestContainer(root) ?: root
        val markers = (knownMarkers + context.extraMarkers).distinct()

        // Önce ağaç içindeki en yüksek metin benzerliği işaretçisini bul
        val bestMarkerInfo = findBestMarkerSignal(allNodes, markers)
        val timingScore = computeTimingScore(context)
        val packageScore = computePackageScore(context.packageName, context.windowType)
        val windowTypeScore = context.windowType.scoreWeight

        var bestCandidate: ScoredCandidate? = null

        for (node in allNodes) {
            val isCloseSymbol = node.text?.trim().orEmpty().let { isShortSymbol(it) } ||
                node.contentDescription?.trim().orEmpty().let { isShortSymbol(it) }

            val geometryScore = computeGeometryScore(
                node = node,
                container = container,
                screenWidth = context.screenWidth,
                screenHeight = context.screenHeight,
                density = context.density
            )
            val hierarchyScore = computeHierarchyScore(node, container)
            val nodeTextScore = computeNodeTextScore(node, markers, bestMarkerInfo.first, isCloseSymbol)

            val breakdown = ScoreBreakdown(
                textScore = nodeTextScore,
                geometryScore = geometryScore,
                hierarchyScore = hierarchyScore,
                windowTypeScore = windowTypeScore,
                timingScore = timingScore,
                packageScore = packageScore
            )

            val decision = when {
                breakdown.totalScore >= context.autoCloseThreshold -> ConfidenceDecision.AUTO_CLOSE
                breakdown.totalScore >= context.observeThreshold -> ConfidenceDecision.OBSERVE
                else -> ConfidenceDecision.IGNORE
            }

            val label = bestMarkerInfo.second
                ?: node.text?.takeIf { it.isNotBlank() }
                ?: node.contentDescription?.takeIf { it.isNotBlank() }

            val candidate = ScoredCandidate(
                node = node,
                matchedLabel = label,
                breakdown = breakdown,
                decision = decision,
                explanation = buildExplanation(breakdown, label, context.windowType, decision)
            )

            if (bestCandidate == null || candidate.breakdown.totalScore > bestCandidate.breakdown.totalScore) {
                bestCandidate = candidate
            }
        }

        return bestCandidate ?: ScoredCandidate(
            node = root,
            matchedLabel = null,
            breakdown = ScoreBreakdown(windowTypeScore = windowTypeScore, timingScore = timingScore, packageScore = packageScore),
            decision = ConfidenceDecision.IGNORE,
            explanation = "Aday düğüm bulunamadı."
        )
    }

    private fun computeNodeTextScore(
        node: UiNode,
        markers: List<String>,
        treeBestMarkerScore: Int,
        isCloseSymbol: Boolean
    ): Int {
        val nodeText = node.text.orEmpty()
        val nodeDesc = node.contentDescription.orEmpty()
        val directScore = max(
            fuzzyMatchScore(nodeText, markers),
            fuzzyMatchScore(nodeDesc, markers)
        )
        // Kapatma sembolü ise güçlü destek; değilse kapsayıcıdaki en iyi reklam metni sinyalini miras al
        return when {
            isCloseSymbol -> 30
            directScore > 0 -> max(directScore, (treeBestMarkerScore * 0.85f).toInt())
            node.isClickable -> (treeBestMarkerScore * 0.9f).toInt()
            else -> (treeBestMarkerScore * 0.55f).toInt()
        }.coerceIn(0, 30)
    }

    private fun findBestMarkerSignal(nodes: List<UiNode>, markers: List<String>): Pair<Int, String?> {
        var bestScore = 0
        var bestLabel: String? = null
        for (node in nodes) {
            for (raw in listOfNotNull(node.text, node.contentDescription)) {
                val cleaned = raw.trim()
                if (cleaned.isEmpty() || cleaned.length > 60) continue
                for (marker in markers) {
                    val sim = similarityScore(cleaned, marker)
                    val score = (sim * 30f).toInt()
                    if (score > bestScore) {
                        bestScore = score
                        bestLabel = marker
                    }
                }
            }
        }
        return bestScore to bestLabel
    }

    private fun fuzzyMatchScore(input: String, markers: List<String>): Int {
        val cleaned = input.trim()
        if (cleaned.isEmpty() || cleaned.length > 60) return 0
        var best = 0
        for (marker in markers) {
            val sim = similarityScore(cleaned, marker)
            val s = (sim * 30f).toInt()
            if (s > best) best = s
        }
        return best
    }

    /**
     * Normalize edilmiş metinlerde birebir, kelime sınırı veya Levenshtein benzerlik oranı (0.0–1.0).
     */
    fun similarityScore(rawText: String, rawTarget: String): Float {
        val text = normalizeTurkish(rawText)
        val target = normalizeTurkish(rawTarget)
        if (text.isEmpty() || target.isEmpty()) return 0f

        if (target.length <= 2) {
            return if (text == target) 1f
            else if (target == "ad" && Regex("""\bad\b""").containsMatchIn(text)) 0.95f
            else 0f
        }

        if (text == target) return 1f
        if (text.contains(target)) return 0.94f

        val distance = levenshtein(text, target)
        val maxLen = max(text.length, target.length).coerceAtLeast(1)
        val ratio = 1f - (distance.toFloat() / maxLen.toFloat())
        return if (ratio >= 0.72f) ratio else 0f
    }

    private fun normalizeTurkish(value: String): String {
        return value.lowercase()
            .replace('ı', 'i')
            .replace('ğ', 'g')
            .replace('ü', 'u')
            .replace('ş', 's')
            .replace('ö', 'o')
            .replace('ç', 'c')
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    private fun computeGeometryScore(
        node: UiNode,
        container: UiNode,
        screenWidth: Int,
        screenHeight: Int,
        density: Float
    ): Int {
        val b = node.bounds
        if (b.width <= 0 || b.height <= 0) return 0
        var score = 0
        val maxWidthPx = (180f * density).toInt().coerceAtLeast(180)
        val ratio = b.width.toFloat() / b.height.toFloat()

        // Küçük ve kareye yakın mı? (0.6 – 1.6 oranı, width < 180dp)
        if (b.width < maxWidthPx) score += 6
        if (ratio in 0.6f..1.6f) score += 6

        // Kapsayıcı veya ekranın 4 köşesinden birine yakın mı?
        val tol = 230
        if (isNearCorner(b, container.bounds, tol) ||
            isNearCorner(b, NodeRect(0, 0, screenWidth, screenHeight), tol)
        ) {
            score += 10
        }
        return score.coerceIn(0, 22)
    }

    private fun computeHierarchyScore(node: UiNode, container: UiNode): Int {
        var score = 0
        if (node.isClickable) score += 6
        val shortClass = node.className.substringAfterLast('.')
        if (shortClass in setOf("ImageView", "ImageButton", "Button", "View")) score += 4
        if (!node.contentDescription.isNullOrBlank()) score += 3
        val containerClass = container.className.substringAfterLast('.')
        if (containerClass in setOf("WebView", "FrameLayout", "Dialog")) score += 3
        return score.coerceIn(0, 16)
    }

    private fun computeTimingScore(context: ScoringContext): Int {
        var score = 0
        if (context.secondsSinceTargetEntered in 3L..45L) score += 7
        if (context.millisSinceLastUserTap <= 2_000L) score += 5
        return score.coerceIn(0, 12)
    }

    private fun computePackageScore(packageName: String, windowType: WindowType): Int {
        val pkgLower = packageName.lowercase()
        val isKnownAdOrRedirect = knownRedirectOrAdPackages.any { pkgLower.startsWith(it) } ||
            pkgLower.contains("customtab") ||
            pkgLower.contains("browser") ||
            pkgLower.contains("ads")
        return when {
            isKnownAdOrRedirect -> 8
            windowType == WindowType.TYPE_APPLICATION_OVERLAY || windowType == WindowType.TYPE_SYSTEM_ALERT -> 6
            else -> 2
        }
    }

    private fun isNearCorner(node: NodeRect, frame: NodeRect, tolerance: Int): Boolean {
        val nearLeft = abs(node.left - frame.left) <= tolerance
        val nearRight = abs(frame.right - node.right) <= tolerance
        val nearTop = abs(node.top - frame.top) <= tolerance
        val nearBottom = abs(frame.bottom - node.bottom) <= tolerance
        return (nearLeft || nearRight) && (nearTop || nearBottom)
    }

    private fun isShortSymbol(value: String): Boolean {
        return value in setOf("×", "X", "✕", "←")
    }

    private fun findBestContainer(root: UiNode): UiNode? {
        for (child in root.children) {
            if (child.className in DetectorConfig.AD_CONTAINERS) return child
        }
        return root
    }

    private fun collectNodes(node: UiNode, out: MutableList<UiNode>) {
        out += node
        for (child in node.children) collectNodes(child, out)
    }

    private fun buildExplanation(
        b: ScoreBreakdown,
        label: String?,
        windowType: WindowType,
        decision: ConfidenceDecision
    ): String {
        val labelPart = if (!label.isNullOrBlank()) "\"$label\"" else "metin yok"
        return "${decision.label} (${b.totalScore}/100) · $labelPart · ${windowType.label} " +
            "[M:${b.textScore} G:${b.geometryScore} H:${b.hierarchyScore} P:${b.windowTypeScore} Z:${b.timingScore} İ:${b.packageScore}]"
    }
}
