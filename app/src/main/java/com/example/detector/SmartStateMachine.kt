package com.example.detector

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SmartEngineState(val label: String) {
    IDLE("Beklemede"),
    TARGET_FOREGROUND("Hedef Ön Planda"),
    AD_SUSPECTED("Reklam Şüphesi"),
    CLOSING_AD("Reklam Kapatılıyor"),
    REDIRECT_DETECTED("Yönlendirme Yakalandı"),
    RETURNING_TO_TARGET("Hedefe Dönülüyor"),
    GRACE_VERIFY("Yaşam Döngüsü Doğrulama"),
    COOLDOWN("Soğuma (Backoff)")
}

enum class ReturnActionStep(val stepNumber: Int, val label: String) {
    BACK_FIRST(1, "1. GLOBAL_ACTION_BACK"),
    BACK_SECOND(2, "2. GLOBAL_ACTION_BACK"),
    RECENTS_SWITCH(3, "3. GLOBAL_ACTION_RECENTS"),
    REORDER_LAUNCH_INTENT(4, "4. LaunchIntent (REORDER_TO_FRONT | NEW_TASK | SINGLE_TOP)")
}

data class StateSnapshot(
    val state: SmartEngineState = SmartEngineState.IDLE,
    val detail: String = "Hedef uygulama izlenmiyor.",
    val cooldownAttempt: Int = 0,
    val cooldownDurationMs: Long = 0L,
    val lastReturnStep: ReturnActionStep? = null,
    val coldStartDetected: Boolean = false
)

/**
 * StateFlow tabanlı 8 durumlu Smart Engine durum makinesi.
 * Üstel geri çekilme: 1.5s -> 3s -> 6s -> 15s (maks. 4 deneme).
 */
class SmartStateMachine {

    private val _snapshot = MutableStateFlow(StateSnapshot())
    val snapshot: StateFlow<StateSnapshot> = _snapshot.asStateFlow()

    val currentState: SmartEngineState get() = _snapshot.value.state

    fun transitionTo(state: SmartEngineState, detail: String) {
        _snapshot.value = _snapshot.value.copy(
            state = state,
            detail = detail,
            coldStartDetected = false
        )
    }

    fun nextReturnStep(attemptIndex: Int): ReturnActionStep {
        val step = when (attemptIndex) {
            0 -> ReturnActionStep.BACK_FIRST
            1 -> ReturnActionStep.BACK_SECOND
            2 -> ReturnActionStep.RECENTS_SWITCH
            else -> ReturnActionStep.REORDER_LAUNCH_INTENT
        }
        _snapshot.value = _snapshot.value.copy(
            state = SmartEngineState.RETURNING_TO_TARGET,
            detail = step.label,
            lastReturnStep = step
        )
        return step
    }

    fun enterGraceVerify(coldStart: Boolean) {
        _snapshot.value = _snapshot.value.copy(
            state = SmartEngineState.GRACE_VERIFY,
            detail = if (coldStart) {
                "Soğuk başlangıç algılandı! Hedef uygulama yeniden açıldı (800 ms doğrulama)."
            } else {
                "Hedef uygulama yaşam döngüsü doğrulandı (800 ms içinde kararlı)."
            },
            coldStartDetected = coldStart
        )
    }

    fun enterCooldown(): Long {
        val nextAttempt = (_snapshot.value.cooldownAttempt + 1).coerceAtMost(COOLDOWN_BACKOFF_MS.size)
        val durationMs = COOLDOWN_BACKOFF_MS[nextAttempt - 1]
        _snapshot.value = _snapshot.value.copy(
            state = SmartEngineState.COOLDOWN,
            detail = "Döngü koruması aktif · ${durationMs / 1000.0} sn bekleniyor (deneme $nextAttempt/${COOLDOWN_BACKOFF_MS.size}).",
            cooldownAttempt = nextAttempt,
            cooldownDurationMs = durationMs
        )
        return durationMs
    }

    fun resetCooldown() {
        _snapshot.value = _snapshot.value.copy(
            cooldownAttempt = 0,
            cooldownDurationMs = 0L,
            lastReturnStep = null,
            coldStartDetected = false
        )
    }

    companion object {
        val COOLDOWN_BACKOFF_MS = longArrayOf(1_500L, 3_000L, 6_000L, 15_000L)
        const val GRACE_VERIFY_MS = 800L
    }
}
