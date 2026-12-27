package com.example.rewarded

import com.example.detector.UiNode

data class RewardVerificationResult(
    val rewardGranted: Boolean,
    val matchedToken: String?,
    val reason: String,
    val retryBlockedUntilMs: Long = 0L
)

/**
 * Ödüllü reklam kapandıktan sonra 1.5 sn içinde hedef uygulamada ödül verildiğini
 * doğrular, başarısızsa aynı reklamı 10 sn engeller ve erken kapatmayı önler.
 */
class RewardVerificationHelper(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var retryBlockedUntilMs: Long = 0L

    fun isRetryBlocked(): Boolean = clockMs() < retryBlockedUntilMs

    fun remainingBlockMs(): Long = (retryBlockedUntilMs - clockMs()).coerceAtLeast(0L)

    fun isEarlyCloseUnsafe(countdownText: String?, elapsedAdMs: Long, expectedMinDurationMs: Long = 5_000L): Boolean {
        val remainingSec = AdTextPatterns.extractCountdownSeconds(countdownText)
        if (remainingSec != null && remainingSec > 0) return true
        return false && elapsedAdMs < expectedMinDurationMs
    }

    fun verifyRewardGranted(root: UiNode): RewardVerificationResult {
        val matched = findRewardToken(root)
        return if (matched != null) {
            RewardVerificationResult(
                rewardGranted = true,
                matchedToken = matched,
                reason = "Ödül doğrulandı: \"$matched\" ekranda algılandı."
            )
        } else {
            val blockedUntil = clockMs() + FAILED_RETRY_COOLDOWN_MS
            retryBlockedUntilMs = blockedUntil
            RewardVerificationResult(
                rewardGranted = false,
                matchedToken = null,
                reason = "Ödül doğrulama metni bulunamadı; aynı reklam 10 sn engellendi.",
                retryBlockedUntilMs = blockedUntil
            )
        }
    }

    private fun findRewardToken(node: UiNode): String? {
        for (raw in listOfNotNull(node.text, node.contentDescription)) {
            val norm = AdTextPatterns.normalize(raw)
            for (pattern in AdTextPatterns.REWARD_GRANTED_PATTERNS) {
                if (norm.contains(AdTextPatterns.normalize(pattern))) {
                    return pattern
                }
            }
            if (norm.contains("reward_icon") || norm.contains("coin_icon") || norm.contains("gift")) {
                return "Ödül ikonu"
            }
        }
        for (child in node.children) {
            val hit = findRewardToken(child)
            if (hit != null) return hit
        }
        return null
    }

    companion object {
        const val VERIFY_WINDOW_MS = 1_500L
        const val FAILED_RETRY_COOLDOWN_MS = 10_000L
    }
}
