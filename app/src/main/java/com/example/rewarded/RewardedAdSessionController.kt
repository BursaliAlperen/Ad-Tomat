package com.example.rewarded

import com.example.detector.NodeRect
import com.example.detector.UiNode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs

enum class RewardedSessionState(val label: String, val bubbleLabel: String) {
    IDLE("Beklemede", ""),
    REWARD_BUTTON_FOUND("Ödüllü Buton Bulundu", "Tıkla?"),
    CLICKING_WATCH_AD("Reklama Tıklanıyor", "Ödüllü reklam başlatılıyor…"),
    WAITING_AD_START("Reklam Başlatılıyor", "Reklam bekleniyor…"),
    AD_PLAYING("Reklam Oynatılıyor", "Ödüllü reklam izleniyor…"),
    WAIT_FOR_CLOSE_OR_SKIP("Kapatma Bekleniyor", "Kapatma bekleniyor…"),
    CLICKING_CLOSE_SKIP("Kapat / Atla Tıklanıyor", "Kapatılıyor…"),
    WAIT_FOR_REWARD_CLAIM("Ödül Ekranı Bekleniyor", "Ödül bekleniyor…"),
    CLAIMING_REWARD("Ödül Toplanıyor", "Ödül alınıyor…"),
    RETURNING_TO_TARGET("Hedefe Dönülüyor", "Hedefe dönülüyor…"),
    COOLDOWN("Soğuma (Backoff)", "Ödül alındı")
}

enum class RewardAutomationMode(val label: String) {
    WATCH_AND_CLOSE("İzle ve otomatik kapat"),
    WATCH_ONLY("Sadece izle, kapatma")
}

enum class RewardedEventFilter(val label: String) {
    ALL("Tümü"),
    REWARD_GRANTED("Ödül Alındı"),
    CLOSED("Kapatıldı"),
    CANCELLED("İptal / Hata"),
    CONFIRM_ASKED("Onay / Kara Liste")
}

data class RewardedEventLog(
    val id: Long,
    val timestampMs: Long,
    val title: String,
    val state: RewardedSessionState,
    val score: Int,
    val action: String,
    val detail: String,
    val durationSec: Int = 0,
    val rewardGranted: Boolean = false,
    val isFailureOrCancel: Boolean = false,
    val isConfirmationOrBlocked: Boolean = false
)

data class RewardedStats(
    val triggeredWatchAds: Int = 0,
    val closedRewardedAds: Int = 0,
    val rewardsGranted: Int = 0,
    val failedOrCancelled: Int = 0,
    val totalDurationSec: Int = 0
) {
    val averageDurationSec: Int
        get() = if (closedRewardedAds > 0) totalDurationSec / closedRewardedAds else 0
}

data class RewardedUiSnapshot(
    val enabled: Boolean = true,
    val mode: RewardAutomationMode = RewardAutomationMode.WATCH_AND_CLOSE,
    val askConfirmationForMediumScore: Boolean = true,
    val dailyLimit: Int = 20,
    val todayCompletedCount: Int = 0,
    val state: RewardedSessionState = RewardedSessionState.IDLE,
    val activeNetworkLabel: String = "",
    val countdownRemainingSec: Int? = null,
    val statusDetail: String = "Ödüllü otomasyon hazır.",
    val stats: RewardedStats = RewardedStats(),
    val pendingConfirmMatch: RewardButtonMatch? = null,
    val events: List<RewardedEventLog> = emptyList(),
    val activeBubbleLabel: String = ""
)

/**
 * 11 durumlu StateFlow tabanlı Ödüllü Reklam Oturum Kontrolcüsü.
 * Güvenlik sınırları:
 * - Oturum başına maks. 1 "Watch Ad" tıklaması
 * - Günlük limit (varsayılan 20)
 * - 45 sn reklam başlama zaman aşımı
 * - 120 sn uzun reklamda zorla BACK yok, sadece close/skip ara
 * - Pil < %15 iken otomatik kapanma (ekonomik mod)
 * - 5 sn temel soğuma + üstel backoff
 */
class RewardedAdSessionController(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _snapshot = MutableStateFlow(RewardedUiSnapshot())
    val snapshot: StateFlow<RewardedUiSnapshot> = _snapshot.asStateFlow()

    private var eventCounter = 0L
    private var watchClicksInCurrentSession = 0
    private var cooldownAttempt = 0
    private var lastThrottleScanMs = 0L

    fun setEnabled(enabled: Boolean, batteryPercent: Int = 100) {
        if (enabled && batteryPercent < 15) {
            _snapshot.update {
                it.copy(
                    enabled = false,
                    statusDetail = "Pil %$batteryPercent (< %15): Ekonomik mod nedeniyle ödüllü otomasyon kapalı."
                )
            }
            return
        }
        _snapshot.update {
            it.copy(
                enabled = enabled,
                statusDetail = if (enabled) "Ödüllü otomasyon etkin." else "Ödüllü otomasyon duraklatıldı."
            )
        }
    }

    fun enforceBatteryGuard(batteryPercent: Int) {
        if (batteryPercent < 15 && _snapshot.value.enabled) {
            _snapshot.update {
                it.copy(
                    enabled = false,
                    state = RewardedSessionState.IDLE,
                    activeBubbleLabel = "",
                    statusDetail = "Pil %$batteryPercent (< %15): Ödüllü otomasyon otomatik kapatıldı."
                )
            }
        }
    }

    fun setMode(mode: RewardAutomationMode) {
        _snapshot.update {
            it.copy(
                mode = mode,
                statusDetail = "Mod: ${mode.label}"
            )
        }
    }

    fun setAskConfirmation(enabled: Boolean) {
        _snapshot.update { it.copy(askConfirmationForMediumScore = enabled) }
    }

    fun setDailyLimit(limit: Int) {
        _snapshot.update { it.copy(dailyLimit = limit.coerceIn(1, 100)) }
    }

    fun canStartNewSession(batteryPercent: Int = 100): Pair<Boolean, String?> {
        val snap = _snapshot.value
        if (!snap.enabled) return false to "Ödüllü otomasyon kapalı."
        if (batteryPercent < 15) return false to "Pil < %15 (ekonomik mod)."
        if (snap.todayCompletedCount >= snap.dailyLimit) {
            return false to "Günlük ödüllü reklam limitine ulaşıldı (${snap.todayCompletedCount}/${snap.dailyLimit})."
        }
        if (watchClicksInCurrentSession >= 1) return false to "Bu oturumda zaten 1 Watch Ad tıklaması yapıldı."
        return true to null
    }

    fun shouldThrottlePlayingScan(): Boolean {
        val now = clockMs()
        if (lastThrottleScanMs > 0L && (now - lastThrottleScanMs) < PLAYING_SCAN_THROTTLE_MS) {
            return true
        }
        lastThrottleScanMs = now
        return false
    }

    fun transition(
        state: RewardedSessionState,
        detail: String,
        networkLabel: String? = null,
        countdownSec: Int? = null,
        bubbleLabel: String? = null
    ) {
        _snapshot.update {
            it.copy(
                state = state,
                statusDetail = detail,
                activeNetworkLabel = networkLabel ?: it.activeNetworkLabel,
                countdownRemainingSec = countdownSec,
                activeBubbleLabel = bubbleLabel ?: state.bubbleLabel
            )
        }
    }

    fun setPendingConfirmation(match: RewardButtonMatch?) {
        _snapshot.update {
            it.copy(
                pendingConfirmMatch = match,
                state = if (match != null) RewardedSessionState.REWARD_BUTTON_FOUND else it.state,
                activeBubbleLabel = if (match != null) "Tıkla? (${match.breakdown.total})" else it.activeBubbleLabel,
                statusDetail = match?.reason ?: it.statusDetail
            )
        }
    }

    fun recordWatchAdTriggered(score: Int, title: String, detail: String) {
        watchClicksInCurrentSession = 1
        _snapshot.update { snap ->
            snap.copy(
                stats = snap.stats.copy(triggeredWatchAds = snap.stats.triggeredWatchAds + 1),
                events = prepend(
                    snap.events,
                    RewardedEventLog(
                        id = ++eventCounter,
                        timestampMs = clockMs(),
                        title = title,
                        state = RewardedSessionState.CLICKING_WATCH_AD,
                        score = score,
                        action = "ACTION_CLICK → Watch Ad",
                        detail = detail
                    )
                )
            )
        }
    }

    fun recordSessionCompleted(
        title: String,
        durationSec: Int,
        rewardGranted: Boolean,
        detail: String,
        networkLabel: String
    ) {
        watchClicksInCurrentSession = 0
        cooldownAttempt = 0
        _snapshot.update { snap ->
            snap.copy(
                todayCompletedCount = snap.todayCompletedCount + 1,
                countdownRemainingSec = null,
                pendingConfirmMatch = null,
                activeNetworkLabel = networkLabel,
                activeBubbleLabel = if (rewardGranted) "Ödül alındı" else "Ödül alınamadı",
                stats = snap.stats.copy(
                    closedRewardedAds = snap.stats.closedRewardedAds + 1,
                    rewardsGranted = if (rewardGranted) snap.stats.rewardsGranted + 1 else snap.stats.rewardsGranted,
                    failedOrCancelled = if (!rewardGranted) snap.stats.failedOrCancelled + 1 else snap.stats.failedOrCancelled,
                    totalDurationSec = snap.stats.totalDurationSec + durationSec
                ),
                events = prepend(
                    snap.events,
                    RewardedEventLog(
                        id = ++eventCounter,
                        timestampMs = clockMs(),
                        title = title,
                        state = RewardedSessionState.COOLDOWN,
                        score = 92,
                        action = if (rewardGranted) "Ödül Alındı" else "Ödül Doğrulanamadı",
                        detail = detail,
                        durationSec = durationSec,
                        rewardGranted = rewardGranted,
                        isFailureOrCancel = !rewardGranted
                    )
                )
            )
        }
    }

    fun recordCancelledOrBlocked(
        title: String,
        score: Int,
        action: String,
        detail: String,
        isConfirmationOrBlocked: Boolean = false
    ) {
        watchClicksInCurrentSession = 0
        _snapshot.update { snap ->
            snap.copy(
                countdownRemainingSec = null,
                activeBubbleLabel = "",
                stats = snap.stats.copy(
                    failedOrCancelled = if (!isConfirmationOrBlocked) snap.stats.failedOrCancelled + 1 else snap.stats.failedOrCancelled
                ),
                events = prepend(
                    snap.events,
                    RewardedEventLog(
                        id = ++eventCounter,
                        timestampMs = clockMs(),
                        title = title,
                        state = snap.state,
                        score = score,
                        action = action,
                        detail = detail,
                        isFailureOrCancel = !isConfirmationOrBlocked,
                        isConfirmationOrBlocked = isConfirmationOrBlocked
                    )
                )
            )
        }
    }

    fun nextCooldownBackoffMs(): Long {
        val idx = cooldownAttempt.coerceAtMost(COOLDOWN_STEPS_MS.lastIndex)
        cooldownAttempt++
        return COOLDOWN_STEPS_MS[idx]
    }

    /**
     * Sağ üst → sol üst → sağ alt → sol alt köşe önceliği ile görünür kapatma/skip düğümünü bulur.
     * "Geri bildirim gönderin", "Neden bu reklam?", "Yükleyin" ve ses/mute düğmelerini kesin olarak dışlar.
     */
    fun findPrioritizedCloseOrSkipNode(
        root: UiNode,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
        allowCornerIconFallback: Boolean = false
    ): UiNode? {
        val exactCandidates = mutableListOf<UiNode>()
        val cornerIconCandidates = mutableListOf<UiNode>()
        val safeW = screenWidth.coerceAtLeast(320)
        val safeH = screenHeight.coerceAtLeast(320)
        val cornerEdgeX = (safeW * 0.25f).toInt().coerceAtLeast(160)
        val cornerEdgeY = (safeH * 0.26f).toInt().coerceAtLeast(160)
        val maxIconPx = (minOf(safeW, safeH) * 0.18f).toInt().coerceIn(120, 260)
        val minIconPx = 16

        fun isInCornerZone(node: UiNode): Boolean {
            val cx = (node.bounds.left + node.bounds.right) / 2
            val cy = (node.bounds.top + node.bounds.bottom) / 2
            val nearLeft = cx <= cornerEdgeX
            val nearRight = cx >= safeW - cornerEdgeX
            val nearTop = cy <= cornerEdgeY
            val nearBottom = cy >= safeH - cornerEdgeY
            return (nearLeft || nearRight) && (nearTop || nearBottom)
        }

        fun matchesCloseText(label: String): Boolean {
            val trimmed = label.trim()
            if (trimmed.isEmpty() || trimmed.length > 28) return false
            val normLabel = AdTextPatterns.normalize(trimmed)
            return AdTextPatterns.CLOSE_OR_SKIP_PATTERNS.any { pat ->
                if (pat.length == 1) {
                    trimmed == pat || trimmed.equals(pat, ignoreCase = pat.equals("x", ignoreCase = true))
                } else {
                    val normPat = AdTextPatterns.normalize(pat)
                    normLabel == normPat || Regex("""\b${Regex.escape(normPat)}\b""").containsMatchIn(normLabel)
                }
            }
        }

        fun matchesCloseId(resourceId: String): Boolean {
            val idLower = resourceId.lowercase()
            if (idLower.isEmpty() || idLower.startsWith("node_")) return false
            val tail = idLower.substringAfterLast('/')
            return tail == "close" || tail == "skip" || tail == "cbb" ||
                AdTextPatterns.CLOSE_RESOURCE_ID_TOKENS.any { tail.contains(it) }
        }

        fun walk(node: UiNode, parentClickable: Boolean) {
            val label = listOfNotNull(node.text, node.contentDescription).joinToString(" ").trim()
            val excluded = AdTextPatterns.isLikelyExcludedNonClose(label, node.id)
            val hasBounds = node.bounds.width > 0 && node.bounds.height > 0
            val effectivelyClickable = node.isClickable || parentClickable

            if (!excluded && hasBounds) {
                if (matchesCloseText(label) || matchesCloseId(node.id)) {
                    // Metin/ID eşleşmesinde WebView veya parent tıklanabilirse de aday al
                    if (effectivelyClickable || label.length <= 4 || matchesCloseId(node.id)) {
                        exactCandidates += node
                    }
                } else if (allowCornerIconFallback &&
                    node.isClickable &&
                    label.isEmpty() &&
                    node.className in setOf("ImageView", "ImageButton", "Button", "View") &&
                    node.bounds.width in minIconPx..maxIconPx &&
                    node.bounds.height in minIconPx..maxIconPx &&
                    isInCornerZone(node)
                ) {
                    val ratio = node.bounds.width.toFloat() / node.bounds.height.toFloat()
                    if (ratio in 0.45f..2.2f) {
                        cornerIconCandidates += node
                    }
                }
            }
            node.children.forEach { walk(it, node.isClickable) }
        }
        walk(root, false)

        val candidates = exactCandidates.ifEmpty { cornerIconCandidates }
        if (candidates.isEmpty()) return null

        val cornerTargets = listOf(
            safeW to 0,             // 1. Sağ üst
            0 to 0,                 // 2. Sol üst
            0 to safeH,             // 3. Sol alt (Google reklamları alt bar sol ← oku)
            safeW to safeH          // 4. Sağ alt
        )

        return candidates.minByOrNull { node ->
            val cx = (node.bounds.left + node.bounds.right) / 2
            val cy = (node.bounds.top + node.bounds.bottom) / 2
            cornerTargets.withIndex().minOf { (index, pt) ->
                (index * 1000) + abs(cx - pt.first) + abs(cy - pt.second)
            }
        }
    }

    /**
     * Google Play Store mini penceresi gibi ekran ortasında açılan dialog kartlarındaki
     * sağ üst "X" kapatma düğmesini, arama/büyüteç/yükle düğmelerini dışlayarak bulur.
     */
    fun findPopupCloseNode(root: UiNode, dialogBounds: NodeRect = root.bounds): UiNode? {
        val exact = mutableListOf<UiNode>()
        val topRightFallback = mutableListOf<UiNode>()

        val dLeft = dialogBounds.left
        val dTop = dialogBounds.top
        val dRight = dialogBounds.right
        val dWidth = (dRight - dLeft).coerceAtLeast(1)
        val dHeight = (dialogBounds.bottom - dTop).coerceAtLeast(1)

        fun isExactClose(label: String, id: String): Boolean {
            val trimmed = label.trim()
            val norm = AdTextPatterns.normalize(trimmed)
            val textHit = trimmed.isNotEmpty() && trimmed.length <= 24 && (
                trimmed in setOf("×", "X", "x", "✕", "✖", "←") ||
                    norm in setOf("kapat", "close", "dismiss", "geri", "back", "cik", "kapatma")
                )
            val idTail = id.lowercase().substringAfterLast('/')
            val idHit = !idTail.startsWith("node_") && (
                idTail == "close" || idTail == "dismiss" ||
                    AdTextPatterns.CLOSE_RESOURCE_ID_TOKENS.any { idTail.contains(it) }
                )
            return textHit || idHit
        }

        fun walk(node: UiNode, parentClickable: Boolean) {
            val label = listOfNotNull(node.text, node.contentDescription).joinToString(" ").trim()
            val excluded = AdTextPatterns.isLikelyExcludedNonClose(label, node.id)
            val hasBounds = node.bounds.width in 16..280 && node.bounds.height in 16..280
            if (!excluded && hasBounds) {
                if (isExactClose(label, node.id) && (node.isClickable || parentClickable || node.className in setOf("ImageView", "ImageButton", "Button", "TextView", "View"))) {
                    exact += node
                } else if (node.isClickable &&
                    node.className in setOf("ImageView", "ImageButton", "Button", "View") &&
                    (node.bounds.left + node.bounds.right) / 2 >= dLeft + (dWidth * 0.62f).toInt() &&
                    (node.bounds.top + node.bounds.bottom) / 2 <= dTop + (dHeight * 0.38f).toInt()
                ) {
                    topRightFallback += node
                }
            }
            node.children.forEach { walk(it, node.isClickable) }
        }
        walk(root, false)

        if (exact.isNotEmpty()) {
            return exact.maxByOrNull { it.bounds.right - it.bounds.top }
        }
        return topRightFallback.maxByOrNull { it.bounds.right }
    }

    /**
     * Reklamın sağ üst / sol üst köşesinde sadece sayı olarak duran geri sayım rozetini
     * (ör: "15") tespit eder.
     */
    fun findStandaloneCornerCountdown(root: UiNode, screenWidth: Int, screenHeight: Int): Int? {
        val safeW = screenWidth.coerceAtLeast(320)
        val safeH = screenHeight.coerceAtLeast(320)
        val cornerX = (safeW * 0.16f).toInt().coerceAtLeast(100)
        val cornerY = (safeH * 0.16f).toInt().coerceAtLeast(100)

        var found: Int? = null
        fun walk(node: UiNode) {
            if (found != null) return
            val txt = node.text?.trim().orEmpty()
            val num = txt.toIntOrNull()
            if (num != null && num in 1..60 && node.bounds.width > 0 && node.bounds.height > 0) {
                val cx = (node.bounds.left + node.bounds.right) / 2
                val cy = (node.bounds.top + node.bounds.bottom) / 2
                val nearTop = cy <= cornerY
                val nearSide = cx <= cornerX || cx >= safeW - cornerX
                if (nearTop && nearSide && !node.isClickable) {
                    found = num
                    return
                }
            }
            node.children.forEach(::walk)
        }
        walk(root)
        return found
    }

    fun resetAllStats() {
        watchClicksInCurrentSession = 0
        cooldownAttempt = 0
        _snapshot.update {
            it.copy(
                todayCompletedCount = 0,
                stats = RewardedStats(),
                events = emptyList(),
                pendingConfirmMatch = null,
                state = RewardedSessionState.IDLE,
                activeBubbleLabel = "",
                countdownRemainingSec = null,
                statusDetail = "Ödüllü istatistikler ve kayıtlar sıfırlandı."
            )
        }
    }

    private fun prepend(list: List<RewardedEventLog>, item: RewardedEventLog): List<RewardedEventLog> {
        return (listOf(item) + list).take(100)
    }

    companion object {
        const val PLAYING_SCAN_THROTTLE_MS = 300L
        const val START_TIMEOUT_MS = 45_000L
        const val LONG_AD_NO_FORCE_BACK_MS = 120_000L
        val COOLDOWN_STEPS_MS = longArrayOf(5_000L, 10_000L, 20_000L)
    }
}
