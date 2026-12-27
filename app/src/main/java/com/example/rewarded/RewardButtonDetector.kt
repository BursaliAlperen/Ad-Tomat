package com.example.rewarded

import com.example.detector.UiNode
import kotlin.math.max
import kotlin.math.min

enum class RewardButtonDecision(val label: String) {
    AUTO_CLICK("Otomatik Tıkla"),
    ASK_CONFIRMATION("Onay Sor (Tıkla?)"),
    BLOCKED_PURCHASE("Satın Alma Engeli"),
    THROTTLED("3 sn Cooldown"),
    IGNORE("Düşük Skor")
}

data class RewardButtonScoreBreakdown(
    val textMatch: Int = 0,       // max 40
    val clickable: Int = 0,       // max 18
    val widgetClass: Int = 0,     // max 12
    val visibleEnabled: Int = 0,  // max 12
    val sizeAdequate: Int = 0,    // max 10
    val inTargetActivity: Int = 0 // max 8
) {
    val total: Int
        get() = (textMatch + clickable + widgetClass + visibleEnabled + sizeAdequate + inTargetActivity)
            .coerceIn(0, 100)
}

data class RewardButtonMatch(
    val node: UiNode,
    val matchedLabel: String,
    val breakdown: RewardButtonScoreBreakdown,
    val decision: RewardButtonDecision,
    val reason: String
)

/**
 * Sadece hedef uygulama paketindeyken ödüllü reklam butonlarını algılayan,
 * satın alma / abonelik metinlerini kara listeye alan ve 3 sn tekrar koruması
 * uygulayan dedektör.
 */
class RewardButtonDetector(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastClickedButtonId: String? = null
    private var lastClickMs: Long = 0L

    fun recordClicked(buttonId: String) {
        lastClickedButtonId = buttonId
        lastClickMs = clockMs()
    }

    fun resetCooldown() {
        lastClickedButtonId = null
        lastClickMs = 0L
    }

    fun detectBestButton(
        root: UiNode,
        currentPackage: String,
        targetPackages: Set<String>,
        isTargetActivity: Boolean,
        isAdCurrentlyActive: Boolean,
        askConfirmationEnabled: Boolean = true,
        density: Float = 2.75f
    ): RewardButtonMatch? {
        if (currentPackage !in targetPackages) return null
        if (isAdCurrentlyActive) return null

        val allNodes = mutableListOf<UiNode>()
        collectNodes(root, allNodes)

        var best: RewardButtonMatch? = null
        val minSizePx = (40f * density).toInt().coerceAtLeast(40)

        for (node in allNodes) {
            val combinedText = listOfNotNull(node.text, node.contentDescription)
                .joinToString(" ")
                .trim()
            if (combinedText.isEmpty()) continue

            // Satın alma / abonelik kara listesi kontrolü
            if (isBlacklistedPurchaseText(combinedText)) {
                val blocked = RewardButtonMatch(
                    node = node,
                    matchedLabel = combinedText,
                    breakdown = RewardButtonScoreBreakdown(),
                    decision = RewardButtonDecision.BLOCKED_PURCHASE,
                    reason = "Kara liste: \"$combinedText\" satın alma/abonelik içeriyor, tıklanmadı."
                )
                if (best == null) best = blocked
                continue
            }

            val (matchedPattern, sim) = bestWatchAdSimilarity(combinedText)
            if (matchedPattern == null || sim < 0.72f) continue

            val textScore = (sim * 40f).toInt().coerceIn(0, 40)
            val clickableScore = if (node.isClickable) 18 else 0
            val shortClass = node.className.substringAfterLast('.')
            val classScore = if (shortClass in setOf("Button", "TextView", "ImageView", "ImageButton")) 12 else 4
            val visibleEnabledScore = if (node.bounds.width > 0 && node.bounds.height > 0) 12 else 0
            val sizeScore = if (node.bounds.width >= minSizePx && node.bounds.height >= minSizePx) 10 else 0
            val activityScore = if (isTargetActivity) 8 else 0

            val breakdown = RewardButtonScoreBreakdown(
                textMatch = textScore,
                clickable = clickableScore,
                widgetClass = classScore,
                visibleEnabled = visibleEnabledScore,
                sizeAdequate = sizeScore,
                inTargetActivity = activityScore
            )

            val now = clockMs()
            val onCooldown = lastClickedButtonId == node.id && lastClickMs > 0L && (now - lastClickMs) < SAME_BUTTON_COOLDOWN_MS

            val decision = when {
                onCooldown -> RewardButtonDecision.THROTTLED
                breakdown.total >= AUTO_CLICK_THRESHOLD -> RewardButtonDecision.AUTO_CLICK
                breakdown.total >= CONFIRM_THRESHOLD && askConfirmationEnabled -> RewardButtonDecision.ASK_CONFIRMATION
                else -> RewardButtonDecision.IGNORE
            }

            val match = RewardButtonMatch(
                node = node,
                matchedLabel = matchedPattern,
                breakdown = breakdown,
                decision = decision,
                reason = "${decision.label} (${breakdown.total}/100) · \"$matchedPattern\" [M:$textScore T:$clickableScore S:$classScore G:$visibleEnabledScore B:$sizeScore A:$activityScore]"
            )

            if (best == null ||
                best.decision == RewardButtonDecision.BLOCKED_PURCHASE ||
                match.breakdown.total > best.breakdown.total
            ) {
                best = match
            }
        }
        return best
    }

    fun isBlacklistedPurchaseText(raw: String): Boolean {
        val norm = AdTextPatterns.normalize(raw)
        return AdTextPatterns.BLACKLIST_PURCHASE_PATTERNS.any { pattern ->
            norm.contains(AdTextPatterns.normalize(pattern))
        }
    }

    private fun bestWatchAdSimilarity(raw: String): Pair<String?, Float> {
        val norm = AdTextPatterns.normalize(raw)
        var bestPattern: String? = null
        var bestSim = 0f
        for (pattern in AdTextPatterns.WATCH_AD_PATTERNS) {
            val target = AdTextPatterns.normalize(pattern)
            val sim = when {
                norm == target -> 1f
                norm.contains(target) -> 0.94f
                else -> {
                    val d = levenshtein(norm, target)
                    val m = max(norm.length, target.length).coerceAtLeast(1)
                    1f - (d.toFloat() / m.toFloat())
                }
            }
            if (sim > bestSim) {
                bestSim = sim
                bestPattern = pattern
            }
        }
        return bestPattern to bestSim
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

    private fun collectNodes(node: UiNode, out: MutableList<UiNode>) {
        out += node
        for (child in node.children) collectNodes(child, out)
    }

    companion object {
        const val AUTO_CLICK_THRESHOLD = 75
        const val CONFIRM_THRESHOLD = 55
        const val SAME_BUTTON_COOLDOWN_MS = 3_000L
    }
}
