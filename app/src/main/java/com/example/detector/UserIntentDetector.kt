package com.example.detector

enum class IntentClassification(val label: String) {
    USER_EXIT("Kullanıcı Çıkışı"),
    LIKELY_REDIRECT("Şüpheli Yönlendirme"),
    SYSTEM_INTERRUPTION("Sistem Kesintisi"),
    NEUTRAL("Belirsiz / Normal")
}

data class UserIntentResult(
    val classification: IntentClassification,
    val reason: String,
    val gracePeriodMs: Long = 0L,
    val suppressAutoReturn: Boolean = false
)

/**
 * Kullanıcının kendi isteğiyle mi çıktığını yoksa reklam/redirect kaynaklı mı
 * yönlendirildiğini ayırt eden niyet analizörü.
 */
class UserIntentDetector(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var lastTouchOrGestureMs: Long = 0L
    private var lastBackPressMs: Long = 0L
    private var previousBackPressMs: Long = 0L
    private var lastHomeOrRecentsMs: Long = 0L
    private var lastLongPressExitMs: Long = 0L
    private var lastScreenToggleMs: Long = 0L
    private var systemDialogOrCallActive: Boolean = false
    private var gracePeriodUntilMs: Long = 0L

    fun recordUserTouch() {
        lastTouchOrGestureMs = clockMs()
    }

    fun recordBackPress() {
        previousBackPressMs = lastBackPressMs
        lastBackPressMs = clockMs()
        if (lastBackPressMs - previousBackPressMs <= DOUBLE_BACK_WINDOW_MS) {
            startGracePeriod()
        }
    }

    fun recordLongPressExit() {
        lastLongPressExitMs = clockMs()
        startGracePeriod()
    }

    fun recordHomeOrRecentsPress() {
        lastHomeOrRecentsMs = clockMs()
        startGracePeriod()
    }

    fun recordScreenToggle() {
        lastScreenToggleMs = clockMs()
        startGracePeriod()
    }

    fun setSystemDialogOrCallActive(active: Boolean) {
        systemDialogOrCallActive = active
    }

    fun isInGracePeriod(): Boolean = clockMs() < gracePeriodUntilMs

    fun remainingGraceMs(): Long = (gracePeriodUntilMs - clockMs()).coerceAtLeast(0L)

    fun startGracePeriod(durationMs: Long = USER_EXIT_GRACE_MS) {
        gracePeriodUntilMs = clockMs() + durationMs
    }

    fun clearGracePeriod() {
        gracePeriodUntilMs = 0L
    }

    fun evaluateTransition(
        targetPackage: String,
        newPackage: String,
        intentAction: String? = null
    ): UserIntentResult {
        val now = clockMs()

        if (systemDialogOrCallActive) {
            startGracePeriod()
            return UserIntentResult(
                classification = IntentClassification.SYSTEM_INTERRUPTION,
                reason = "Telefon çağrısı veya sistem diyaloğu aktif.",
                gracePeriodMs = USER_EXIT_GRACE_MS,
                suppressAutoReturn = true
            )
        }

        if (now - lastScreenToggleMs <= SYSTEM_TOGGLE_WINDOW_MS && lastScreenToggleMs > 0L) {
            startGracePeriod()
            return UserIntentResult(
                classification = IntentClassification.SYSTEM_INTERRUPTION,
                reason = "Ekran kapanıp açıldığı için otomatik dönüş askıya alındı.",
                gracePeriodMs = USER_EXIT_GRACE_MS,
                suppressAutoReturn = true
            )
        }

        if (now - lastHomeOrRecentsMs <= USER_EXIT_WINDOW_MS && lastHomeOrRecentsMs > 0L) {
            startGracePeriod()
            return UserIntentResult(
                classification = IntentClassification.USER_EXIT,
                reason = "Home/Recents tuşu algılandı → 15 sn Grace Period.",
                gracePeriodMs = USER_EXIT_GRACE_MS,
                suppressAutoReturn = true
            )
        }

        val doubleBack = lastBackPressMs > 0L &&
            previousBackPressMs > 0L &&
            (lastBackPressMs - previousBackPressMs <= DOUBLE_BACK_WINDOW_MS) &&
            (now - lastBackPressMs <= USER_EXIT_WINDOW_MS)
        if (doubleBack) {
            startGracePeriod()
            return UserIntentResult(
                classification = IntentClassification.USER_EXIT,
                reason = "Çift geri tuşu algılandı → bilinçli çıkış (15 sn Grace Period).",
                gracePeriodMs = USER_EXIT_GRACE_MS,
                suppressAutoReturn = true
            )
        }

        if (now - lastLongPressExitMs <= USER_EXIT_WINDOW_MS && lastLongPressExitMs > 0L) {
            startGracePeriod()
            return UserIntentResult(
                classification = IntentClassification.USER_EXIT,
                reason = "Uzun basma çıkış hareketi algılandı → 15 sn Grace Period.",
                gracePeriodMs = USER_EXIT_GRACE_MS,
                suppressAutoReturn = true
            )
        }

        if (isInGracePeriod()) {
            return UserIntentResult(
                classification = IntentClassification.USER_EXIT,
                reason = "Grace Period aktif (${remainingGraceMs() / 1000} sn kaldı).",
                gracePeriodMs = remainingGraceMs(),
                suppressAutoReturn = true
            )
        }

        val lowerAction = intentAction.orEmpty().lowercase()
        val isRedirectIntent = lowerAction.startsWith("market://") ||
            lowerAction.startsWith("intent://") ||
            lowerAction.contains("action_view")

        val isExternalRedirectPkg = newPackage != targetPackage && REDIRECT_PACKAGES.any {
            newPackage.startsWith(it, ignoreCase = true)
        }

        val noRecentDeliberateTap = lastTouchOrGestureMs == 0L || (now - lastTouchOrGestureMs) > RECENT_TOUCH_WINDOW_MS

        if (isRedirectIntent || (isExternalRedirectPkg && noRecentDeliberateTap)) {
            return UserIntentResult(
                classification = IntentClassification.LIKELY_REDIRECT,
                reason = if (isRedirectIntent) {
                    "Dış yönlendirme intenti yakalandı ($intentAction)."
                } else {
                    "Kullanıcı dokunuşu olmadan $newPackage açıldı."
                },
                suppressAutoReturn = false
            )
        }

        if (newPackage != targetPackage && isExternalRedirectPkg) {
            return UserIntentResult(
                classification = IntentClassification.LIKELY_REDIRECT,
                reason = "Son 1.5 sn dokunuş sonrası reklam/mağaza ($newPackage) yönlendirmesi.",
                suppressAutoReturn = false
            )
        }

        return UserIntentResult(
            classification = IntentClassification.NEUTRAL,
            reason = "Normal uygulama geçişi."
        )
    }

    companion object {
        const val RECENT_TOUCH_WINDOW_MS = 1_500L
        const val USER_EXIT_WINDOW_MS = 2_500L
        const val DOUBLE_BACK_WINDOW_MS = 900L
        const val SYSTEM_TOGGLE_WINDOW_MS = 4_000L
        const val USER_EXIT_GRACE_MS = 15_000L

        val REDIRECT_PACKAGES = listOf(
            "com.android.chrome",
            "com.android.vending",
            "org.mozilla.firefox",
            "com.sec.android.app.sbrowser",
            "com.google.android.packageinstaller"
        )
    }
}
