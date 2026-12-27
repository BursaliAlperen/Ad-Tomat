package com.example.detector

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.BatteryManager
import java.util.Calendar
import kotlin.random.Random

enum class ContextProfile(
    val title: String,
    val description: String,
    val autoCloseThreshold: Int,
    val observeThreshold: Int,
    val antiKickoutEnabled: Boolean,
    val preferVisionFallback: Boolean,
    val adClosingPriorityLow: Boolean
) {
    GAME(
        title = "Oyun Modu",
        description = "Agresif anti-kickout + OCR yedek katmanı öncelikli.",
        autoCloseThreshold = 62,
        observeThreshold = 40,
        antiKickoutEnabled = true,
        preferVisionFallback = true,
        adClosingPriorityLow = false
    ),
    NORMAL(
        title = "Normal Mod",
        description = "Sadece güven skoru ≥ 70 reklamları otomatik kapatır.",
        autoCloseThreshold = 70,
        observeThreshold = 45,
        antiKickoutEnabled = true,
        preferVisionFallback = false,
        adClosingPriorityLow = false
    ),
    READING_VIDEO(
        title = "Okuma / Video Modu",
        description = "Yönlendirme koruması kapalı, reklam kapatma düşük öncelikli.",
        autoCloseThreshold = 82,
        observeThreshold = 55,
        antiKickoutEnabled = false,
        preferVisionFallback = false,
        adClosingPriorityLow = true
    ),
    ECO(
        title = "Ekonomik Mod",
        description = "Pil < %15 iken otomatik açılır; tarama ve OCR sınırlandırılır.",
        autoCloseThreshold = 78,
        observeThreshold = 55,
        antiKickoutEnabled = false,
        preferVisionFallback = false,
        adClosingPriorityLow = true
    )
}

data class DeviceContextSnapshot(
    val batteryPercent: Int,
    val isLandscape: Boolean,
    val hourOfDay: Int,
    val kickoutsLast5Min: Int
)

/**
 * Hedef uygulama profili, pil seviyesi (< %15 -> Ekonomik Mod), ekran yönü,
 * saat aralığı ve son 5 dakikadaki kickout sayısına göre otomatik profil belirler.
 */
class ContextProfileManager {

    private val kickoutTimestamps = mutableListOf<Long>()

    fun recordKickout(nowMs: Long = System.currentTimeMillis()) {
        kickoutTimestamps += nowMs
        pruneKickouts(nowMs)
    }

    fun getKickoutsLast5Min(nowMs: Long = System.currentTimeMillis()): Int {
        pruneKickouts(nowMs)
        return kickoutTimestamps.size
    }

    fun readDeviceContext(context: Context): DeviceContextSnapshot {
        val batteryPct = runCatching {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100) / scale else 100
        }.getOrDefault(100)

        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return DeviceContextSnapshot(
            batteryPercent = batteryPct,
            isLandscape = isLandscape,
            hourOfDay = hour,
            kickoutsLast5Min = getKickoutsLast5Min()
        )
    }

    fun resolveEffectiveProfile(
        preferredProfile: ContextProfile,
        autoAdjustEnabled: Boolean,
        snapshot: DeviceContextSnapshot
    ): Pair<ContextProfile, String> {
        if (!autoAdjustEnabled) {
            return preferredProfile to "Manuel seçim"
        }
        if (snapshot.batteryPercent < 15) {
            return ContextProfile.ECO to "Pil %${snapshot.batteryPercent} (< %15)"
        }
        if (snapshot.kickoutsLast5Min >= 3) {
            return ContextProfile.GAME to "Son 5 dk'da ${snapshot.kickoutsLast5Min} kickout"
        }
        if (snapshot.isLandscape && preferredProfile == ContextProfile.NORMAL) {
            return ContextProfile.GAME to "Yatay ekran algılandı"
        }
        if (snapshot.hourOfDay >= 23 || snapshot.hourOfDay < 7) {
            return ContextProfile.READING_VIDEO to "Gece saatleri (${snapshot.hourOfDay}:00)"
        }
        return preferredProfile to "Uygulama profili"
    }

    private fun pruneKickouts(nowMs: Long) {
        val cutoff = nowMs - 5L * 60L * 1000L
        kickoutTimestamps.removeAll { it < cutoff }
    }
}

sealed interface GuardDecision {
    data object Allow : GuardDecision
    data class Throttled(val reason: String) : GuardDecision
    data class DuplicateContent(val hash: Int) : GuardDecision
    data class QuietWait(val remainingMs: Long) : GuardDecision
}

/**
 * İnsan benzeri gecikme/jitter ve anti-loop koruma katmanı:
 * - 250 ms içerik değişimi throttle
 * - Pencere içerik hash tekrar kontrolü
 * - Aynı pencereye 1 sn içinde ikinci tıklamayı engelleme
 * - Arka arkaya 3 başarısız kapatmada 10 sn sessiz bekleme
 */
class AntiLoopGuard(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val random: Random = Random.Default
) {
    private var lastContentEventMs: Long = 0L
    private var lastContentHash: Int? = null
    private var lastClickWindowKey: String? = null
    private var lastClickTimeMs: Long = 0L
    private var consecutiveFailures: Int = 0
    private var quietWaitUntilMs: Long = 0L

    fun checkContentEvent(contentHash: Int, bypassThrottle: Boolean = false): GuardDecision {
        val now = clockMs()
        if (now < quietWaitUntilMs) {
            return GuardDecision.QuietWait(quietWaitUntilMs - now)
        }
        if (!bypassThrottle && lastContentEventMs > 0L && (now - lastContentEventMs) < CONTENT_THROTTLE_MS) {
            return GuardDecision.Throttled("250 ms içerik throttle aktif")
        }
        if (lastContentHash == contentHash) {
            return GuardDecision.DuplicateContent(contentHash)
        }
        lastContentEventMs = now
        lastContentHash = contentHash
        return GuardDecision.Allow
    }

    fun canClickWindow(windowKey: String): GuardDecision {
        val now = clockMs()
        if (now < quietWaitUntilMs) {
            return GuardDecision.QuietWait(quietWaitUntilMs - now)
        }
        if (lastClickWindowKey == windowKey && lastClickTimeMs > 0L && (now - lastClickTimeMs) < SAME_WINDOW_DEBOUNCE_MS) {
            return GuardDecision.Throttled("Aynı pencereye 1 sn içinde tekrar tıklama engellendi")
        }
        return GuardDecision.Allow
    }

    fun recordClick(windowKey: String, succeeded: Boolean) {
        lastClickWindowKey = windowKey
        lastClickTimeMs = clockMs()
        if (succeeded) {
            consecutiveFailures = 0
        } else {
            consecutiveFailures++
            if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                quietWaitUntilMs = clockMs() + QUIET_WAIT_MS
                consecutiveFailures = 0
            }
        }
    }

    fun computeHumanDelayMs(): Long = random.nextLong(120L, 351L)

    fun computeJitterOffsetPx(): Pair<Int, Int> {
        val dx = random.nextInt(4, 11).let { if (random.nextBoolean()) it else -it }
        val dy = random.nextInt(4, 11).let { if (random.nextBoolean()) it else -it }
        return dx to dy
    }

    fun computeTreeHash(root: UiNode): Int {
        var h = 17
        fun walk(n: UiNode) {
            h = 31 * h + n.id.hashCode()
            h = 31 * h + n.className.hashCode()
            h = 31 * h + (n.text?.hashCode() ?: 0)
            h = 31 * h + (n.contentDescription?.hashCode() ?: 0)
            h = 31 * h + n.bounds.left + n.bounds.top
            n.children.forEach(::walk)
        }
        walk(root)
        return h
    }

    fun reset() {
        lastContentEventMs = 0L
        lastContentHash = null
        lastClickWindowKey = null
        lastClickTimeMs = 0L
        consecutiveFailures = 0
        quietWaitUntilMs = 0L
    }

    companion object {
        const val CONTENT_THROTTLE_MS = 250L
        const val SAME_WINDOW_DEBOUNCE_MS = 1_000L
        const val MAX_CONSECUTIVE_FAILURES = 3
        const val QUIET_WAIT_MS = 10_000L
    }
}
