package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.detector.AdScenario
import com.example.detector.AntiLoopGuard
import com.example.detector.BlacklistRule
import com.example.detector.CloseMemoryStore
import com.example.detector.CloseSignature
import com.example.detector.ConfidenceDecision
import com.example.detector.ContextProfile
import com.example.detector.ContextProfileManager
import com.example.detector.DecisionFilter
import com.example.detector.DetectorConfig
import com.example.detector.DeviceContextSnapshot
import com.example.detector.GuardDecision
import com.example.detector.HybridVisionFallback
import com.example.detector.IntentClassification
import com.example.detector.ScoreBreakdown
import com.example.detector.ScoringContext
import com.example.detector.SmartAdConfidenceEngine
import com.example.detector.SmartDecisionRecord
import com.example.detector.SmartDecisionSource
import com.example.detector.SmartEngineState
import com.example.detector.SmartStateMachine
import com.example.detector.StateSnapshot
import com.example.detector.NodeRect
import com.example.detector.UiNode
import com.example.detector.UserIntentDetector
import com.example.detector.VisionTriggerInput
import com.example.detector.WindowType
import com.example.rewarded.DetectedAdNetwork
import com.example.rewarded.RewardAutomationMode
import com.example.rewarded.RewardButtonDecision
import com.example.rewarded.RewardButtonDetector
import com.example.rewarded.RewardVerificationHelper
import com.example.rewarded.RewardedAdNetworkDetector
import com.example.rewarded.RewardedAdSessionController
import com.example.rewarded.RewardedSessionState
import com.example.rewarded.RewardedUiSnapshot
import com.example.rewarded.TaughtButtonSignature
import com.example.rewarded.TaughtButtonType
import com.example.rewarded.WatchAdMemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OverlayStage {
    IDLE,
    SCANNING,
    MATCHED,
    OBSERVING,
    CLOSING
}

data class ActiveOverlayState(
    val scenario: AdScenario,
    val rootNode: UiNode,
    val stage: OverlayStage,
    val decisionLabel: String = "",
    val score: Int? = null,
    val actionNote: String? = null
)

data class EngineStats(
    val totalClosed: Int = 0,
    val memoryFastHits: Int = 0,
    val ocrFallbackHits: Int = 0,
    val redirectsBlocked: Int = 0,
    val throttledOrDebounced: Int = 0,
    val observedCount: Int = 0
)

data class MainUiState(
    val config: DetectorConfig = DetectorConfig(),
    val stats: EngineStats = EngineStats(),
    val stateSnapshot: StateSnapshot = StateSnapshot(),
    val preferredProfile: ContextProfile = ContextProfile.NORMAL,
    val effectiveProfile: ContextProfile = ContextProfile.NORMAL,
    val profileReason: String = "Uygulama profili",
    val autoProfileEnabled: Boolean = true,
    val ocrFallbackEnabled: Boolean = true,
    val deviceContext: DeviceContextSnapshot = DeviceContextSnapshot(100, false, 12, 0),
    val teachModeActive: Boolean = false,
    val activeOverlay: ActiveOverlayState? = null,
    val inspectedScenario: AdScenario = AdScenario.ADMOB_BANNER,
    val inspectedRoot: UiNode = AdScenario.ADMOB_BANNER.buildNodeTree(),
    val lastMatchedNodeId: String? = null,
    val lastMatchedMarker: String? = null,
    val learnedSignatures: List<CloseSignature> = emptyList(),
    val blacklistRules: List<BlacklistRule> = emptyList(),
    val smartDecisions: List<SmartDecisionRecord> = emptyList(),
    val decisionFilter: DecisionFilter = DecisionFilter.ALL,
    val lastUserIntentSummary: String = "Henüz geçiş analizi yapılmadı.",
    val graceRemainingSeconds: Int = 0,
    val statusBannerMessage: String? = null,
    val rewardedOnlyMode: Boolean = true,
    val rewardedSnapshot: RewardedUiSnapshot = RewardedUiSnapshot(),
    val taughtRewardButtons: List<TaughtButtonSignature> = emptyList()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val confidenceEngine = SmartAdConfidenceEngine()
    private val intentDetector = UserIntentDetector()
    private val memoryStore = CloseMemoryStore(application.applicationContext)
    private val stateMachine = SmartStateMachine()
    private val visionFallback = HybridVisionFallback()
    private val profileManager = ContextProfileManager()
    private val antiLoopGuard = AntiLoopGuard()

    // 4. Etap: Ödüllü Reklam Otomasyonu
    private val rewardButtonDetector = RewardButtonDetector()
    private val rewardNetworkDetector = RewardedAdNetworkDetector()
    private val rewardVerifier = RewardVerificationHelper()
    private val watchAdMemory = WatchAdMemoryStore(application.applicationContext)
    private val rewardController = RewardedAdSessionController()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var scenarioJob: Job? = null
    private var pauseTimerJob: Job? = null
    private var decisionCounter = 0L

    init {
        viewModelScope.launch {
            stateMachine.snapshot.collect { snap ->
                _uiState.update { it.copy(stateSnapshot = snap) }
            }
        }
        viewModelScope.launch {
            rewardController.snapshot.collect { snap ->
                _uiState.update { it.copy(rewardedSnapshot = snap) }
            }
        }
        refreshDeviceContext()
        syncMemoryToUi()
        rewardController.enforceBatteryGuard(_uiState.value.deviceContext.batteryPercent)
        stateMachine.transitionTo(
            SmartEngineState.TARGET_FOREGROUND,
            "Uygulama içi Smart Engine hazır."
        )
    }

    override fun onCleared() {
        super.onCleared()
        engineScope.cancel()
    }

    fun refreshDeviceContext() {
        val ctx = profileManager.readDeviceContext(getApplication())
        val current = _uiState.value
        val (effective, reason) = profileManager.resolveEffectiveProfile(
            preferredProfile = current.preferredProfile,
            autoAdjustEnabled = current.autoProfileEnabled,
            snapshot = ctx
        )
        _uiState.update {
            it.copy(
                deviceContext = ctx,
                effectiveProfile = effective,
                profileReason = reason
            )
        }
    }

    fun toggleEngineEnabled(enabled: Boolean) {
        pauseTimerJob?.cancel()
        _uiState.update { state ->
            state.copy(
                config = state.config.copy(enabled = enabled),
                statusBannerMessage = if (enabled) {
                    "Smart Engine aktif edildi."
                } else {
                    "Smart Engine duraklatıldı."
                }
            )
        }
        stateMachine.transitionTo(
            if (enabled) SmartEngineState.TARGET_FOREGROUND else SmartEngineState.IDLE,
            if (enabled) "Koruma etkin." else "Kullanıcı tarafından duraklatıldı."
        )
    }

    fun quickPause15Seconds() {
        pauseTimerJob?.cancel()
        _uiState.update {
            it.copy(
                config = it.config.copy(enabled = false),
                statusBannerMessage = "15 sn mola verildi."
            )
        }
        stateMachine.transitionTo(SmartEngineState.IDLE, "15 sn geçici mola.")
        pauseTimerJob = viewModelScope.launch {
            delay(15_000L)
            _uiState.update {
                it.copy(
                    config = it.config.copy(enabled = true),
                    statusBannerMessage = "15 sn mola bitti, Smart Engine devam ediyor."
                )
            }
            stateMachine.transitionTo(SmartEngineState.TARGET_FOREGROUND, "Mola sonrası aktif.")
        }
    }

    fun toggleTeachMode() {
        val next = !_uiState.value.teachModeActive
        _uiState.update {
            it.copy(
                teachModeActive = next,
                statusBannerMessage = if (next) {
                    "Öğretme Modu açık! Bir reklam açıp kapatma düğmesine dokunun."
                } else {
                    "Öğretme Modu kapatıldı."
                }
            )
        }
    }

    fun selectProfile(profile: ContextProfile) {
        _uiState.update { it.copy(preferredProfile = profile) }
        refreshDeviceContext()
        _uiState.update {
            it.copy(statusBannerMessage = "Profil: ${it.effectiveProfile.title} (${it.profileReason})")
        }
    }

    fun toggleAutoProfile(enabled: Boolean) {
        _uiState.update { it.copy(autoProfileEnabled = enabled) }
        refreshDeviceContext()
    }

    fun toggleOcrFallback(enabled: Boolean) {
        _uiState.update {
            it.copy(
                ocrFallbackEnabled = enabled,
                statusBannerMessage = if (enabled) {
                    "OCR yedek katmanı açıldı (yalnızca şüpheli durumda tetiklenir)."
                } else {
                    "OCR yedek katmanı kapatıldı."
                }
            )
        }
    }

    fun setDecisionFilter(filter: DecisionFilter) {
        _uiState.update { it.copy(decisionFilter = filter) }
    }

    fun updateDebounceMs(ms: Long) {
        _uiState.update { it.copy(config = it.config.copy(debounceMs = ms.coerceIn(300L, 2000L))) }
    }

    fun updateMaxCloseSize(px: Int) {
        _uiState.update { it.copy(config = it.config.copy(maxCloseButtonSizePx = px.coerceIn(80, 320))) }
    }

    fun toggleBackFallback(allowed: Boolean) {
        _uiState.update { it.copy(config = it.config.copy(allowBackFallback = allowed)) }
    }

    fun addMarker(rawMarker: String): Boolean {
        val cleaned = rawMarker.trim()
        if (cleaned.isEmpty()) return false
        var added = false
        _uiState.update { state ->
            if (state.config.adMarkers.any { it.equals(cleaned, ignoreCase = true) }) {
                state
            } else {
                added = true
                state.copy(
                    config = state.config.copy(adMarkers = state.config.adMarkers + cleaned),
                    statusBannerMessage = "\"$cleaned\" işaretçisi eklendi."
                )
            }
        }
        return added
    }

    fun removeMarker(marker: String) {
        _uiState.update { state ->
            state.copy(config = state.config.copy(adMarkers = state.config.adMarkers.filterNot { it == marker }))
        }
    }

    fun resetDefaults() {
        antiLoopGuard.reset()
        stateMachine.resetCooldown()
        intentDetector.clearGracePeriod()
        _uiState.update {
            it.copy(
                config = DetectorConfig(),
                preferredProfile = ContextProfile.NORMAL,
                autoProfileEnabled = true,
                ocrFallbackEnabled = true,
                statusBannerMessage = "Varsayılan Smart Engine ayarları geri yüklendi."
            )
        }
        refreshDeviceContext()
    }

    fun clearLogs() {
        _uiState.update {
            it.copy(
                smartDecisions = emptyList(),
                stats = EngineStats(),
                lastMatchedNodeId = null,
                lastMatchedMarker = null
            )
        }
    }

    fun blacklistDecision(record: SmartDecisionRecord) {
        memoryStore.addToBlacklist(record.packageName, record.candidateLabel)
        record.signatureId?.let { memoryStore.applyNegativeFeedback(it) }
        _uiState.update { state ->
            val updatedList = state.smartDecisions.map { item ->
                if (item.id == record.id) {
                    item.copy(
                        wasBlocked = true,
                        outcomeLabel = "Kara Listeye Alındı (24s)"
                    )
                } else {
                    item
                }
            }
            state.copy(
                smartDecisions = updatedList,
                statusBannerMessage = "\"${record.candidateLabel}\" engellendi; ilgili imza 24 saat devre dışı."
            )
        }
        syncMemoryToUi()
    }

    fun removeBlacklistRule(key: String) {
        memoryStore.removeBlacklistRule(key)
        syncMemoryToUi()
    }

    fun clearCloseMemory() {
        memoryStore.clearAll()
        syncMemoryToUi()
        _uiState.update { it.copy(statusBannerMessage = "Öğrenen kapatma hafızası ve kara liste temizlendi.") }
    }

    fun consumeStatusBanner() {
        _uiState.update { it.copy(statusBannerMessage = null) }
    }

    fun selectScenarioForInspector(scenario: AdScenario) {
        _uiState.update {
            it.copy(
                inspectedScenario = scenario,
                inspectedRoot = scenario.buildNodeTree()
            )
        }
    }

    /**
     * Kullanıcı Öğretme Modu açıkken reklam overlay'indeki kapatma düğmesine dokunduğunda
     * o düğümün imzasını doğrudan öğrenen hafızaya kaydeder.
     */
    fun onOverlayManualClose(scenario: AdScenario, targetNodeId: String?) {
        val overlay = _uiState.value.activeOverlay
        if (_uiState.value.teachModeActive && overlay != null) {
            val targetNode = findNodeById(overlay.rootNode, targetNodeId)
                ?: overlay.rootNode.children.firstOrNull()?.children?.firstOrNull { it.isClickable }
                ?: overlay.rootNode
            val sig = memoryStore.recordSuccess(
                packageName = "com.example.targetapp",
                windowName = scenario.windowSignature,
                node = targetNode,
                parentClassChain = "FrameLayout>WebView",
                learnedByUser = true
            )
            appendDecision(
                SmartDecisionRecord(
                    id = ++decisionCounter,
                    timestampMs = System.currentTimeMillis(),
                    packageName = "com.example.targetapp",
                    windowName = scenario.windowSignature,
                    windowType = mapWindowType(scenario),
                    candidateLabel = targetNode.text ?: targetNode.contentDescription ?: targetNode.className,
                    breakdown = ScoreBreakdown(textScore = 30, geometryScore = 22, hierarchyScore = 16, windowTypeScore = 12, timingScore = 10, packageScore = 8),
                    source = SmartDecisionSource.USER_TAUGHT,
                    selectedAction = "İmza Öğrenildi (${targetNode.className})",
                    outcomeLabel = "Hafızaya Kaydedildi",
                    explanation = "Öğretme Modu ile kullanıcı tarafından işaretlendi. Bir sonraki sefer doğrudan hafızadan kapatılacak.",
                    signatureId = sig.id
                )
            )
            syncMemoryToUi()
            _uiState.update {
                it.copy(
                    teachModeActive = false,
                    activeOverlay = null,
                    statusBannerMessage = "Yeni kapatma imzası öğrenildi ve hafızaya kaydedildi!"
                )
            }
            return
        }
        scenarioJob?.cancel()
        _uiState.update { it.copy(activeOverlay = null) }
        stateMachine.transitionTo(SmartEngineState.TARGET_FOREGROUND, "Reklam manuel kapatıldı.")
    }

    fun launchScenario(scenario: AdScenario) {
        scenarioJob?.cancel()
        refreshDeviceContext()
        val tree = scenario.buildNodeTree()
        val windowType = mapWindowType(scenario)
        val pkg = when (scenario) {
            AdScenario.INTERSTITIAL_RIGHT -> "com.android.chrome"
            AdScenario.OVERLAY_BOTTOM_LEFT -> "com.example.ads.overlay"
            else -> "com.example.targetapp"
        }

        _uiState.update { state ->
            state.copy(
                inspectedScenario = scenario,
                inspectedRoot = tree,
                lastMatchedNodeId = null,
                lastMatchedMarker = null,
                activeOverlay = ActiveOverlayState(
                    scenario = scenario,
                    rootNode = tree,
                    stage = if (state.teachModeActive) OverlayStage.IDLE else OverlayStage.SCANNING,
                    decisionLabel = if (state.teachModeActive) "Öğretme Modu: Kapatma düğmesine dokunun" else ""
                )
            )
        }

        if (_uiState.value.teachModeActive) return
        if (_uiState.value.rewardedOnlyMode) {
            _uiState.update {
                it.copy(
                    activeOverlay = it.activeOverlay?.copy(
                        stage = OverlayStage.IDLE,
                        decisionLabel = "Sadece Ödüllü Modu: normal reklam atlandı"
                    ),
                    statusBannerMessage = "Sadece Ödüllü Modu aktif: banner/interstitial otomatik kapatılmıyor."
                )
            }
            return
        }
        if (!_uiState.value.config.enabled) {
            _uiState.update {
                it.copy(
                    activeOverlay = it.activeOverlay?.copy(stage = OverlayStage.IDLE, decisionLabel = "Motor duraklatıldı"),
                    statusBannerMessage = "Motor duraklatıldı; reklam manuel kapatılabilir."
                )
            }
            return
        }

        scenarioJob = engineScope.launch {
            stateMachine.transitionTo(SmartEngineState.AD_SUSPECTED, "${scenario.title} taranıyor...")

            val contentHash = antiLoopGuard.computeTreeHash(tree)
            val guardCheck = antiLoopGuard.canClickWindow(scenario.windowSignature)
            if (guardCheck is GuardDecision.Throttled || guardCheck is GuardDecision.QuietWait) {
                val reason = when (guardCheck) {
                    is GuardDecision.Throttled -> guardCheck.reason
                    is GuardDecision.QuietWait -> "3 ardışık hata → ${guardCheck.remainingMs / 1000} sn sessiz bekleme"
                    else -> ""
                }
                appendDecision(
                    SmartDecisionRecord(
                        id = ++decisionCounter,
                        timestampMs = System.currentTimeMillis(),
                        packageName = pkg,
                        windowName = scenario.windowSignature,
                        windowType = windowType,
                        candidateLabel = scenario.markerText,
                        breakdown = ScoreBreakdown(),
                        source = SmartDecisionSource.ANTI_LOOP,
                        selectedAction = "Engellendi (Anti-Loop)",
                        outcomeLabel = "Atlandı",
                        explanation = "$reason (hash: ${contentHash.toString(16)})"
                    )
                )
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(
                            stats = it.stats.copy(throttledOrDebounced = it.stats.throttledOrDebounced + 1),
                            activeOverlay = it.activeOverlay?.copy(
                                stage = OverlayStage.IDLE,
                                decisionLabel = reason
                            ),
                            statusBannerMessage = reason
                        )
                    }
                }
                return@launch
            }

            delay(380L)

            // 1. Önce Öğrenen Kapatma Hafızasından hızlı eşleşme dene
            val memoryHit = memoryStore.findMatchingNode(tree, pkg, scenario.windowSignature)
            if (memoryHit != null) {
                val (sig, matchedNode) = memoryHit
                val label = matchedNode.text ?: matchedNode.contentDescription ?: scenario.markerText
                if (memoryStore.isBlacklisted(pkg, label)) {
                    recordBlacklisted(pkg, scenario, windowType, label, sig.id)
                    return@launch
                }

                val delayMs = antiLoopGuard.computeHumanDelayMs()
                val (jx, jy) = antiLoopGuard.computeJitterOffsetPx()
                stateMachine.transitionTo(SmartEngineState.CLOSING_AD, "Hafıza imzası eşleşti (hit #${sig.hitCount + 1})")
                delay(delayMs)
                memoryStore.recordSuccess(pkg, scenario.windowSignature, matchedNode, sig.parentClassChain)
                antiLoopGuard.recordClick(scenario.windowSignature, true)

                appendDecision(
                    SmartDecisionRecord(
                        id = ++decisionCounter,
                        timestampMs = System.currentTimeMillis(),
                        packageName = pkg,
                        windowName = scenario.windowSignature,
                        windowType = windowType,
                        candidateLabel = label,
                        breakdown = ScoreBreakdown(textScore = 30, geometryScore = 22, hierarchyScore = 16, windowTypeScore = 12, timingScore = 12, packageScore = 8),
                        source = SmartDecisionSource.MEMORY_FAST_PATH,
                        selectedAction = "Hafıza Tıklama (${matchedNode.className})",
                        outcomeLabel = "Kapatıldı · ${delayMs}ms",
                        explanation = "Ağaç skorlanmadan öğrenen hafıza kullanıldı (hit #${sig.hitCount + 1}, jitter ${jx}px/${jy}px).",
                        signatureId = sig.id
                    )
                )
                syncMemoryToUi()
                finishOverlayAutoClose(matchedNode.id, label, 100, "Hafıza Hızlı Kapatma (${delayMs}ms, jitter ±${kotlin.math.abs(jx)}px)")
                return@launch
            }

            // 2. Çok Sinyalli Güven Skorlama Motoru (0–100)
            val profile = _uiState.value.effectiveProfile
            val scoringContext = ScoringContext(
                packageName = pkg,
                windowName = scenario.windowSignature,
                windowType = windowType,
                secondsSinceTargetEntered = 14L,
                millisSinceLastUserTap = 650L,
                autoCloseThreshold = profile.autoCloseThreshold,
                observeThreshold = profile.observeThreshold,
                extraMarkers = _uiState.value.config.adMarkers
            )
            val scored = confidenceEngine.evaluate(tree, scoringContext)
            val label = scored.matchedLabel ?: scenario.markerText

            if (memoryStore.isBlacklisted(pkg, label)) {
                recordBlacklisted(pkg, scenario, windowType, label, null)
                return@launch
            }

            when (scored.decision) {
                ConfidenceDecision.AUTO_CLOSE -> {
                    val humanDelay = antiLoopGuard.computeHumanDelayMs()
                    val (jx, jy) = antiLoopGuard.computeJitterOffsetPx()
                    stateMachine.transitionTo(
                        SmartEngineState.CLOSING_AD,
                        "Skor ${scored.breakdown.totalScore}/100 · ${humanDelay}ms insan gecikmesi"
                    )
                    delay(humanDelay)

                    val savedSig = memoryStore.recordSuccess(
                        packageName = pkg,
                        windowName = scenario.windowSignature,
                        node = scored.node,
                        parentClassChain = "FrameLayout>${windowType.name}"
                    )
                    antiLoopGuard.recordClick(scenario.windowSignature, true)

                    appendDecision(
                        SmartDecisionRecord(
                            id = ++decisionCounter,
                            timestampMs = System.currentTimeMillis(),
                            packageName = pkg,
                            windowName = scenario.windowSignature,
                            windowType = windowType,
                            candidateLabel = label,
                            breakdown = scored.breakdown,
                            source = SmartDecisionSource.CONFIDENCE_ENGINE,
                            selectedAction = if (scenario == AdScenario.FULLSCREEN_NO_BUTTON) {
                                "GLOBAL_ACTION_BACK (Öncelik 3)"
                            } else {
                                "ACTION_CLICK → ${scored.node.className}"
                            },
                            outcomeLabel = "Kapatıldı · ${humanDelay}ms",
                            explanation = "${scored.explanation} · jitter (${jx},${jy})px · imza kaydedildi.",
                            signatureId = savedSig.id
                        )
                    )
                    syncMemoryToUi()
                    finishOverlayAutoClose(
                        matchedNodeId = scored.node.id,
                        matchedMarker = label,
                        score = scored.breakdown.totalScore,
                        actionNote = "Skor ${scored.breakdown.totalScore}/100 · ${humanDelay}ms gecikme · jitter (${jx},${jy})px"
                    )
                }

                ConfidenceDecision.OBSERVE -> {
                    appendDecision(
                        SmartDecisionRecord(
                            id = ++decisionCounter,
                            timestampMs = System.currentTimeMillis(),
                            packageName = pkg,
                            windowName = scenario.windowSignature,
                            windowType = windowType,
                            candidateLabel = label,
                            breakdown = scored.breakdown,
                            source = SmartDecisionSource.CONFIDENCE_ENGINE,
                            selectedAction = "Gözlem Modu (Bekle)",
                            outcomeLabel = "İzleniyor",
                            explanation = scored.explanation
                        )
                    )
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                stats = it.stats.copy(observedCount = it.stats.observedCount + 1),
                                lastMatchedMarker = label,
                                activeOverlay = it.activeOverlay?.copy(
                                    stage = OverlayStage.OBSERVING,
                                    score = scored.breakdown.totalScore,
                                    decisionLabel = "Gözlem Modu (${scored.breakdown.totalScore}/100)",
                                    actionNote = "Profil eşiği ${profile.autoCloseThreshold} olduğu için bir sonraki pencere bekleniyor."
                                )
                            )
                        }
                    }
                }

                ConfidenceDecision.IGNORE -> {
                    appendDecision(
                        SmartDecisionRecord(
                            id = ++decisionCounter,
                            timestampMs = System.currentTimeMillis(),
                            packageName = pkg,
                            windowName = scenario.windowSignature,
                            windowType = windowType,
                            candidateLabel = label,
                            breakdown = scored.breakdown,
                            source = SmartDecisionSource.CONFIDENCE_ENGINE,
                            selectedAction = "Müdahale Yok",
                            outcomeLabel = "Yoksayıldı",
                            explanation = scored.explanation
                        )
                    )
                    withContext(Dispatchers.Main) {
                        _uiState.update {
                            it.copy(
                                activeOverlay = it.activeOverlay?.copy(
                                    stage = OverlayStage.IDLE,
                                    score = scored.breakdown.totalScore,
                                    decisionLabel = "Düşük skor (${scored.breakdown.totalScore}/100) · Müdahale yok"
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Unity / Flutter Canvas gibi boş erişilebilirlik ağaçlarında opsiyonel OCR yedek katmanı testi.
     */
    fun runVisionOcrFallbackTest() {
        engineScope.launch {
            val input = VisionTriggerInput(
                ocrEnabled = _uiState.value.ocrFallbackEnabled,
                isTreeEmptyOrOpaque = true,
                isFullscreenTransition = true,
                recentAdWindowActive = true,
                simulatedCornerToken = "Atla",
                simulatedCornerIndex = 1
            )
            val match = visionFallback.scanCorners(input)
            if (match == null) {
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(statusBannerMessage = "OCR yedek katmanı kapalı olduğu için tarama tetiklenmedi.")
                    }
                }
                return@launch
            }
            stateMachine.transitionTo(SmartEngineState.CLOSING_AD, "OCR yedek: ${match.cornerLabel} '${match.detectedToken}'")
            delay(match.preClickDelayMs)
            appendDecision(
                SmartDecisionRecord(
                    id = ++decisionCounter,
                    timestampMs = System.currentTimeMillis(),
                    packageName = "com.example.unitygame",
                    windowName = "UnityPlayerActivity",
                    windowType = WindowType.FULLSCREEN_ACTIVITY,
                    candidateLabel = match.detectedToken,
                    breakdown = ScoreBreakdown(textScore = 26, geometryScore = 18, hierarchyScore = 8, windowTypeScore = 10, timingScore = 10, packageScore = 4),
                    source = SmartDecisionSource.VISION_OCR_FALLBACK,
                    selectedAction = "dispatchGesture (${match.tapX}, ${match.tapY})",
                    outcomeLabel = "OCR Eşleşti · ${match.preClickDelayMs}ms",
                    explanation = "${match.reason}. ${match.cornerLabel} köşede \"${match.detectedToken}\" bulundu (jitter ${match.jitterX}px/${match.jitterY}px)."
                )
            )
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        stats = it.stats.copy(
                            totalClosed = it.stats.totalClosed + 1,
                            ocrFallbackHits = it.stats.ocrFallbackHits + 1
                        ),
                        statusBannerMessage = "OCR yedek: ${match.cornerLabel} \"${match.detectedToken}\" → (${match.tapX}, ${match.tapY}) jitter."
                    )
                }
            }
            delay(400L)
            stateMachine.transitionTo(SmartEngineState.TARGET_FOREGROUND, "Oyun ekranına dönüldü.")
        }
    }

    /**
     * Chrome / Play Store / market:// yönlendirmesini ve 4 aşamalı akıllı geri dönüş merdivenini simüle eder.
     */
    fun runRedirectRescueTest() {
        engineScope.launch {
            intentDetector.clearGracePeriod()
            val intentResult = intentDetector.evaluateTransition(
                targetPackage = "com.example.targetapp",
                newPackage = "com.android.vending",
                intentAction = "market://details?id=com.advertiser.app"
            )
            profileManager.recordKickout()
            refreshDeviceContext()

            _uiState.update { it.copy(lastUserIntentSummary = "${intentResult.classification.label}: ${intentResult.reason}") }

            if (intentResult.suppressAutoReturn || !_uiState.value.effectiveProfile.antiKickoutEnabled) {
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(statusBannerMessage = "Geri dönüş baskılandı: ${if (!_uiState.value.effectiveProfile.antiKickoutEnabled) "Profil koruması kapalı" else intentResult.reason}")
                    }
                }
                return@launch
            }

            stateMachine.transitionTo(SmartEngineState.REDIRECT_DETECTED, intentResult.reason)
            delay(500L)

            val step = stateMachine.nextReturnStep(0)
            delay(450L)
            val step2 = stateMachine.nextReturnStep(1)
            delay(450L)
            stateMachine.enterGraceVerify(coldStart = false)
            delay(SmartStateMachine.GRACE_VERIFY_MS)
            val cooldownMs = stateMachine.enterCooldown()

            appendDecision(
                SmartDecisionRecord(
                    id = ++decisionCounter,
                    timestampMs = System.currentTimeMillis(),
                    packageName = "com.android.vending",
                    windowName = "market://redirect",
                    windowType = WindowType.FULLSCREEN_ACTIVITY,
                    candidateLabel = "Play Store Redirect",
                    breakdown = ScoreBreakdown(textScore = 20, geometryScore = 10, hierarchyScore = 8, windowTypeScore = 12, timingScore = 12, packageScore = 8),
                    source = SmartDecisionSource.REDIRECT_GUARD,
                    selectedAction = "${step.label} → ${step2.label}",
                    outcomeLabel = "Kurtarıldı · Cooldown ${cooldownMs / 1000.0}s",
                    explanation = "${intentResult.reason} Ardından 800 ms yaşam döngüsü doğrulandı."
                )
            )
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        stats = it.stats.copy(redirectsBlocked = it.stats.redirectsBlocked + 1),
                        statusBannerMessage = "Yönlendirme yakalandı → hedefe dönüldü (Backoff: ${cooldownMs / 1000.0} sn)."
                    )
                }
            }
            delay(900L)
            stateMachine.transitionTo(SmartEngineState.TARGET_FOREGROUND, "Hedef uygulama kararlı.")
        }
    }

    /**
     * Bilinçli kullanıcı çıkışı (Home / Çift Geri) simülasyonu -> 15 sn Grace Period başlatır.
     */
    fun simulateUserDeliberateExit() {
        intentDetector.recordHomeOrRecentsPress()
        val result = intentDetector.evaluateTransition(
            targetPackage = "com.example.targetapp",
            newPackage = "com.android.launcher"
        )
        _uiState.update {
            it.copy(
                lastUserIntentSummary = "${result.classification.label}: ${result.reason}",
                graceRemainingSeconds = (result.gracePeriodMs / 1000L).toInt(),
                statusBannerMessage = result.reason
            )
        }
        stateMachine.transitionTo(SmartEngineState.IDLE, "15 sn Kullanıcı Çıkışı Grace Period.")
    }

    fun runAntiLoopSpamTest() {
        engineScope.launch {
            val tree = AdScenario.INTERSTITIAL_RIGHT.buildNodeTree()
            val hash = antiLoopGuard.computeTreeHash(tree)
            var skipped = 0
            repeat(3) { idx ->
                val gd = antiLoopGuard.checkContentEvent(hash)
                if (gd !is GuardDecision.Allow) skipped++
                appendDecision(
                    SmartDecisionRecord(
                        id = ++decisionCounter,
                        timestampMs = System.currentTimeMillis(),
                        packageName = "com.android.chrome",
                        windowName = "content_spam_#${idx + 1}",
                        windowType = WindowType.FULLSCREEN_ACTIVITY,
                        candidateLabel = "Hash ${hash.toString(16)}",
                        breakdown = ScoreBreakdown(),
                        source = SmartDecisionSource.ANTI_LOOP,
                        selectedAction = when (gd) {
                            GuardDecision.Allow -> "İlk tarama izinli"
                            is GuardDecision.DuplicateContent -> "Aynı hash atlandı"
                            is GuardDecision.Throttled -> "250 ms Throttle"
                            is GuardDecision.QuietWait -> "Sessiz Bekleme"
                        },
                        outcomeLabel = if (gd is GuardDecision.Allow) "İzin Verildi" else "Engellendi",
                        explanation = "İçerik değişmediyse derin ağaç taraması atlanır (250 ms throttle)."
                    )
                )
                if (idx < 2) delay(120L)
            }
            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        stats = it.stats.copy(throttledOrDebounced = it.stats.throttledOrDebounced + skipped),
                        statusBannerMessage = "Anti-loop testi: 3 olaydan $skipped tanesi throttle/hash ile atlandı."
                    )
                }
            }
        }
    }

    private suspend fun finishOverlayAutoClose(
        matchedNodeId: String,
        matchedMarker: String,
        score: Int,
        actionNote: String
    ) {
        withContext(Dispatchers.Main) {
            _uiState.update { state ->
                state.copy(
                    stats = state.stats.copy(
                        totalClosed = state.stats.totalClosed + 1,
                        memoryFastHits = if (actionNote.startsWith("Hafıza")) {
                            state.stats.memoryFastHits + 1
                        } else {
                            state.stats.memoryFastHits
                        }
                    ),
                    lastMatchedNodeId = matchedNodeId,
                    lastMatchedMarker = matchedMarker,
                    activeOverlay = state.activeOverlay?.copy(
                        stage = OverlayStage.MATCHED,
                        score = score,
                        decisionLabel = actionNote,
                        actionNote = actionNote
                    )
                )
            }
        }
        delay(800L)
        stateMachine.enterGraceVerify(coldStart = false)
        withContext(Dispatchers.Main) {
            _uiState.update { it.copy(activeOverlay = it.activeOverlay?.copy(stage = OverlayStage.CLOSING)) }
        }
        delay(260L)
        withContext(Dispatchers.Main) {
            _uiState.update { it.copy(activeOverlay = null) }
        }
        delay(300L)
        stateMachine.transitionTo(SmartEngineState.TARGET_FOREGROUND, "Hedef uygulama ön planda.")
    }

    private suspend fun recordBlacklisted(
        pkg: String,
        scenario: AdScenario,
        windowType: WindowType,
        label: String,
        sigId: String?
    ) {
        appendDecision(
            SmartDecisionRecord(
                id = ++decisionCounter,
                timestampMs = System.currentTimeMillis(),
                packageName = pkg,
                windowName = scenario.windowSignature,
                windowType = windowType,
                candidateLabel = label,
                breakdown = ScoreBreakdown(),
                source = SmartDecisionSource.BLACKLISTED,
                selectedAction = "Kara Liste nedeniyle atlandı",
                outcomeLabel = "Engellendi",
                explanation = "Kullanıcı bu kararı daha önce kara listeye aldı.",
                signatureId = sigId,
                wasBlocked = true
            )
        )
        withContext(Dispatchers.Main) {
            _uiState.update {
                it.copy(
                    activeOverlay = it.activeOverlay?.copy(
                        stage = OverlayStage.IDLE,
                        decisionLabel = "Kara Liste: \"$label\" atlandı"
                    ),
                    statusBannerMessage = "Kara liste devrede: \"$label\" kapatılmadı."
                )
            }
        }
    }

    private fun appendDecision(record: SmartDecisionRecord) {
        _uiState.update { state ->
            state.copy(smartDecisions = (listOf(record) + state.smartDecisions).take(100))
        }
    }

    private fun syncMemoryToUi() {
        _uiState.update {
            it.copy(
                learnedSignatures = memoryStore.getAllSignatures(),
                blacklistRules = memoryStore.getBlacklist(),
                taughtRewardButtons = watchAdMemory.getAll()
            )
        }
    }

    // ---- 4. Etap: Ödüllü Reklam Otomasyonu Aksiyonları ----

    fun setRewardedOnlyMode(enabled: Boolean) {
        _uiState.update {
            it.copy(
                rewardedOnlyMode = enabled,
                statusBannerMessage = if (enabled) {
                    "Sadece Ödüllü Modu açık: normal banner ve interstitial reklamlar atlanır."
                } else {
                    "Tüm reklam türleri için otomatik kapatma açıldı."
                }
            )
        }
    }

    fun setRewardedEnabled(enabled: Boolean) {
        refreshDeviceContext()
        rewardController.setEnabled(enabled, _uiState.value.deviceContext.batteryPercent)
    }

    fun setRewardedMode(mode: RewardAutomationMode) {
        rewardController.setMode(mode)
    }

    fun toggleRewardedMode() {
        val next = if (_uiState.value.rewardedSnapshot.mode == RewardAutomationMode.WATCH_AND_CLOSE) {
            RewardAutomationMode.WATCH_ONLY
        } else {
            RewardAutomationMode.WATCH_AND_CLOSE
        }
        rewardController.setMode(next)
    }

    fun setRewardedAskConfirm(enabled: Boolean) {
        rewardController.setAskConfirmation(enabled)
    }

    fun setRewardedDailyLimit(limit: Int) {
        rewardController.setDailyLimit(limit)
    }

    fun resetRewardedStats() {
        rewardButtonDetector.resetCooldown()
        rewardController.resetAllStats()
    }

    fun teachSampleRewardButton(type: TaughtButtonType) {
        val node = if (type == TaughtButtonType.WATCH_AD) {
            UiNode(
                id = "taught_watch_ad_btn",
                className = "Button",
                text = "Reklam İzle",
                contentDescription = "Ödüllü Reklam İzle",
                isClickable = true,
                bounds = NodeRect(240, 1680, 840, 1840)
            )
        } else {
            UiNode(
                id = "taught_skip_btn",
                className = "ImageButton",
                text = "×",
                contentDescription = "Close",
                isClickable = true,
                bounds = NodeRect(936, 96, 1044, 204)
            )
        }
        watchAdMemory.saveSignature(
            type = type,
            packageName = "com.example.targetapp",
            node = node,
            classChain = "FrameLayout>Button"
        )
        syncMemoryToUi()
        _uiState.update {
            it.copy(statusBannerMessage = "${type.label} buton imzası öğretildi ve kaydedildi.")
        }
    }

    fun removeTaughtRewardButton(id: String) {
        watchAdMemory.remove(id)
        syncMemoryToUi()
    }

    fun confirmPendingRewardClick() {
        val match = _uiState.value.rewardedSnapshot.pendingConfirmMatch ?: return
        rewardController.setPendingConfirmation(null)
        rewardButtonDetector.recordClicked(match.node.id)
        runRewardedFullFlow(customScore = match.breakdown.total)
    }

    fun dismissPendingRewardConfirm() {
        rewardController.setPendingConfirmation(null)
        rewardController.transition(RewardedSessionState.IDLE, "Kullanıcı 'Tıkla?' onayını reddetti.", bubbleLabel = "")
    }

    fun runRewardedFullFlow(customScore: Int = 92) {
        val (allowed, reason) = rewardController.canStartNewSession(_uiState.value.deviceContext.batteryPercent)
        if (!allowed) {
            _uiState.update { it.copy(statusBannerMessage = reason) }
            return
        }
        engineScope.launch {
            rewardController.transition(
                RewardedSessionState.CLICKING_WATCH_AD,
                "Watch Ad butonuna ACTION_CLICK gönderildi (skor $customScore).",
                networkLabel = DetectedAdNetwork.UNITY_ADS.label
            )
            rewardController.recordWatchAdTriggered(customScore, "Unity Ads Ödüllü", "Hedef uygulamada 'Reklam İzle' tıklandı.")
            delay(450L)

            rewardController.transition(
                RewardedSessionState.WAITING_AD_START,
                "com.unity3d.services.ads bekleniyor (zaman aşımı 45 sn)...",
                networkLabel = DetectedAdNetwork.UNITY_ADS.label
            )
            delay(450L)

            rewardController.transition(
                RewardedSessionState.AD_PLAYING,
                "Ödüllü video oynatılıyor (300 ms throttle aktif).",
                networkLabel = DetectedAdNetwork.UNITY_ADS.label
            )
            delay(500L)

            // Geri sayım bekleme (ör: "3 saniye sonra atla")
            for (sec in 3 downTo 1) {
                rewardController.transition(
                    RewardedSessionState.WAIT_FOR_CLOSE_OR_SKIP,
                    "Geri sayım metni algılandı: \"Skip in ${sec}s\" — erken tıklama engelli.",
                    countdownSec = sec
                )
                delay(420L)
            }

            if (_uiState.value.rewardedSnapshot.mode == RewardAutomationMode.WATCH_ONLY) {
                rewardController.transition(
                    RewardedSessionState.WAIT_FOR_CLOSE_OR_SKIP,
                    "Sadece İzle modu: kapatma bekleniyor (otomatik tıklanmadı).",
                    countdownSec = 0
                )
                rewardController.recordCancelledOrBlocked(
                    title = "Sadece İzle Modu",
                    score = customScore,
                    action = "Kapatma Atlandı",
                    detail = "Kullanıcı 'Sadece izle, kapatma' modunu seçtiği için kapatma düğmesine tıklanmadı.",
                    isConfirmationOrBlocked = true
                )
                return@launch
            }

            rewardController.transition(
                RewardedSessionState.CLICKING_CLOSE_SKIP,
                "Sağ üst köşe Close/Skip düğmesi bulundu → ACTION_CLICK.",
                countdownSec = 0
            )
            delay(420L)

            rewardController.transition(
                RewardedSessionState.CLAIMING_REWARD,
                "'Ödülü Al' düğmesine tıklandı."
            )
            delay(400L)

            rewardController.transition(
                RewardedSessionState.RETURNING_TO_TARGET,
                "REORDER_TO_FRONT | NEW_TASK | SINGLE_TOP ile hedefe dönüldü."
            )
            delay(380L)

            val verifyTree = UiNode(
                id = "reward_dialog",
                className = "FrameLayout",
                bounds = NodeRect(0, 0, 1080, 2400),
                children = listOf(
                    UiNode("r1", "TextView", text = "Tebrikler! Ödül kazandın (+50)", bounds = NodeRect(120, 900, 960, 1100))
                )
            )
            val verification = rewardVerifier.verifyRewardGranted(verifyTree)
            rewardController.recordSessionCompleted(
                title = "Unity Ads Ödüllü",
                durationSec = 15,
                rewardGranted = verification.rewardGranted,
                detail = verification.reason,
                networkLabel = DetectedAdNetwork.UNITY_ADS.label
            )
            val cooldownMs = rewardController.nextCooldownBackoffMs()
            rewardController.transition(
                RewardedSessionState.COOLDOWN,
                "Ödül alındı · Cooldown ${cooldownMs / 1000} sn.",
                bubbleLabel = "Ödül alındı"
            )
            delay(1_200L)
            rewardController.transition(RewardedSessionState.IDLE, "Yeni ödüllü oturuma hazır.", bubbleLabel = "")
        }
    }

    fun runRewardedMediumScorePromptTest() {
        val tree = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 1080, 2400),
            children = listOf(
                UiNode(
                    id = "maybe_reward_btn",
                    className = "View",
                    text = "Ücretsiz",
                    isClickable = true,
                    bounds = NodeRect(300, 1400, 780, 1560)
                )
            )
        )
        val match = rewardButtonDetector.detectBestButton(
            root = tree,
            currentPackage = "com.example.targetapp",
            targetPackages = setOf("com.example.targetapp"),
            isTargetActivity = false,
            isAdCurrentlyActive = false,
            askConfirmationEnabled = _uiState.value.rewardedSnapshot.askConfirmationForMediumScore
        )
        if (match != null && match.decision == RewardButtonDecision.ASK_CONFIRMATION) {
            rewardController.setPendingConfirmation(match)
            rewardController.recordCancelledOrBlocked(
                title = "Orta Skor Butonu",
                score = match.breakdown.total,
                action = "Baloncuk Onayı Soruldu",
                detail = match.reason,
                isConfirmationOrBlocked = true
            )
        } else if (match != null) {
            rewardController.recordCancelledOrBlocked(
                title = "Buton Skoru",
                score = match.breakdown.total,
                action = match.decision.label,
                detail = match.reason,
                isConfirmationOrBlocked = true
            )
        }
    }

    fun runRewardedPurchaseBlacklistTest() {
        val tree = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 1080, 2400),
            children = listOf(
                UiNode(
                    id = "buy_btn",
                    className = "Button",
                    text = "Satın Al - Reklamsız Paket",
                    isClickable = true,
                    bounds = NodeRect(240, 1200, 840, 1380)
                )
            )
        )
        val match = rewardButtonDetector.detectBestButton(
            root = tree,
            currentPackage = "com.example.targetapp",
            targetPackages = setOf("com.example.targetapp"),
            isTargetActivity = true,
            isAdCurrentlyActive = false
        )
        if (match != null) {
            rewardController.recordCancelledOrBlocked(
                title = "Satın Alma Koruması",
                score = 0,
                action = "Kara Liste Engeli",
                detail = match.reason,
                isConfirmationOrBlocked = true
            )
            _uiState.update { it.copy(statusBannerMessage = match.reason) }
        }
    }

    fun runRewardedBannerGuardTest() {
        val bannerTree = UiNode(
            id = "root",
            className = "FrameLayout",
            bounds = NodeRect(0, 2040, 1080, 2400),
            children = listOf(
                UiNode("footer", "TextView", text = "Google reklamları · Neden bu reklam?", bounds = NodeRect(20, 2060, 720, 2120))
            )
        )
        val assessment = rewardNetworkDetector.assessWindow(
            packageName = "com.google.android.gms.ads",
            activityName = "AdBannerView",
            windowType = WindowType.POPUP,
            root = bannerTree,
            rewardedSessionActive = false
        )
        rewardController.recordCancelledOrBlocked(
            title = "Banner Ayrımı",
            score = 0,
            action = if (assessment.isBannerOnly) "Watch Ad Atlandı (Banner)" else "Oturum Açıldı",
            detail = assessment.reason,
            isConfirmationOrBlocked = true
        )
        _uiState.update { it.copy(statusBannerMessage = assessment.reason) }
    }

    fun runRewardedNoRewardVerifyTest() {
        val emptyTarget = UiNode(
            id = "target",
            className = "FrameLayout",
            bounds = NodeRect(0, 0, 1080, 2400),
            children = listOf(UiNode("plain", "TextView", text = "Ana Menü", bounds = NodeRect(100, 300, 600, 420)))
        )
        val result = rewardVerifier.verifyRewardGranted(emptyTarget)
        rewardController.recordSessionCompleted(
            title = "Erken Kapanma Testi",
            durationSec = 6,
            rewardGranted = result.rewardGranted,
            detail = result.reason,
            networkLabel = DetectedAdNetwork.ADMOB.label
        )
        _uiState.update { it.copy(statusBannerMessage = result.reason) }
    }

    private fun findNodeById(root: UiNode, id: String?): UiNode? {
        if (id == null) return null
        if (root.id == id) return root
        for (child in root.children) {
            val found = findNodeById(child, id)
            if (found != null) return found
        }
        return null
    }

    private fun mapWindowType(scenario: AdScenario): WindowType = when (scenario) {
        AdScenario.ADMOB_BANNER -> WindowType.POPUP
        AdScenario.OVERLAY_BOTTOM_LEFT -> WindowType.TYPE_APPLICATION_OVERLAY
        AdScenario.INTERSTITIAL_LEFT,
        AdScenario.INTERSTITIAL_RIGHT,
        AdScenario.REWARDED_CLOSE_TEXT,
        AdScenario.FULLSCREEN_NO_BUTTON -> WindowType.FULLSCREEN_ACTIVITY
    }
}
