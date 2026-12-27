package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.detector.AntiLoopGuard
import com.example.detector.CloseMemoryStore
import com.example.detector.ConfidenceDecision
import com.example.detector.ContextProfile
import com.example.detector.ContextProfileManager
import com.example.detector.GuardDecision
import com.example.detector.IntentClassification
import com.example.detector.NodeRect
import com.example.detector.ScoringContext
import com.example.detector.SmartAdConfidenceEngine
import com.example.detector.SmartEngineState
import com.example.detector.SmartStateMachine
import com.example.detector.UiNode
import com.example.detector.UserIntentDetector
import com.example.detector.WindowType
import com.example.rewarded.AdTextPatterns
import com.example.rewarded.RewardButtonDecision
import com.example.rewarded.RewardButtonDetector
import com.example.rewarded.RewardVerificationHelper
import com.example.rewarded.RewardedAdNetworkDetector
import com.example.rewarded.RewardedAdSessionController
import com.example.rewarded.RewardedSessionState
import com.example.rewarded.WatchAdMemoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Gerçek AccessibilityService tabanlı Smart Ad Closer + Anti-Kickout + Rewarded Automation servisi.
 * Kullanıcı açık onayı ile kişisel APK kullanımı için yapılandırılmıştır.
 */
class AutoAdCloserService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var confidenceEngine: SmartAdConfidenceEngine
    private lateinit var intentDetector: UserIntentDetector
    private lateinit var closeMemory: CloseMemoryStore
    private lateinit var watchAdMemory: WatchAdMemoryStore
    private lateinit var stateMachine: SmartStateMachine
    private lateinit var antiLoopGuard: AntiLoopGuard
    private lateinit var profileManager: ContextProfileManager
    private lateinit var rewardButtonDetector: RewardButtonDetector
    private lateinit var rewardNetworkDetector: RewardedAdNetworkDetector
    private lateinit var rewardVerifier: RewardVerificationHelper
    private lateinit var rewardController: RewardedAdSessionController

    private var targetPackage: String? = null
    private var targetEnteredAtMs: Long = 0L
    private var lastClickTime: Long = 0L
    private var lastWindowKey: String? = null
    private var adSessionStartedAtMs: Long = 0L
    private var redirectAttempts = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        confidenceEngine = SmartAdConfidenceEngine()
        intentDetector = UserIntentDetector()
        closeMemory = CloseMemoryStore(applicationContext)
        watchAdMemory = WatchAdMemoryStore(applicationContext)
        stateMachine = SmartStateMachine()
        antiLoopGuard = AntiLoopGuard()
        profileManager = ContextProfileManager()
        rewardButtonDetector = RewardButtonDetector()
        rewardNetworkDetector = RewardedAdNetworkDetector()
        rewardVerifier = RewardVerificationHelper()
        rewardController = RewardedAdSessionController()

        _isRunning.value = true
        _lastStatus.value = "AutoAdCloserService çalışıyor (Smart Engine aktif)."
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (!_engineEnabled.value) return

        val pkg = event.packageName?.toString().orEmpty()
        val className = event.className?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return

        // Sistem pil kontrolü (< %15 ise ekonomik koruma)
        val deviceCtx = profileManager.readDeviceContext(applicationContext)
        rewardController.enforceBatteryGuard(deviceCtx.batteryPercent)

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                intentDetector.recordUserTouch()
                return
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                handleWindowStateChanged(pkg, className)
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                val rootNode = rootInActiveWindow ?: return
                val snapshotTree = snapshotNode(rootNode, maxDepth = 9)
                recycleSafely(rootNode)
                if (snapshotTree == null) return

                val hash = antiLoopGuard.computeTreeHash(snapshotTree)
                if (antiLoopGuard.checkContentEvent(hash) !is GuardDecision.Allow) {
                    return
                }
                serviceScope.launch {
                    processNodeSnapshot(pkg, className, snapshotTree, deviceCtx.batteryPercent)
                }
            }
        }
    }

    private fun handleWindowStateChanged(pkg: String, className: String) {
        val currentTarget = targetPackage
        if (currentTarget == null && !isRedirectOrAdPackage(pkg, className)) {
            targetPackage = pkg
            targetEnteredAtMs = System.currentTimeMillis()
            stateMachine.transitionTo(SmartEngineState.TARGET_FOREGROUND, "Hedef uygulama: $pkg")
            return
        }

        if (currentTarget != null && pkg != currentTarget) {
            val adNetwork = rewardNetworkDetector.detectNetwork(pkg, className)
            if (adNetwork.name != "UNKNOWN") {
                adSessionStartedAtMs = System.currentTimeMillis()
                rewardController.transition(
                    RewardedSessionState.AD_PLAYING,
                    "Reklam ağı aktif: ${adNetwork.label}",
                    networkLabel = adNetwork.label
                )
            } else if (!_rewardedOnlyMode.value) {
                val intentResult = intentDetector.evaluateTransition(currentTarget, pkg)
                if (intentResult.classification == IntentClassification.LIKELY_REDIRECT) {
                    handleRedirectDetected(currentTarget)
                } else if (intentResult.suppressAutoReturn) {
                    stateMachine.transitionTo(SmartEngineState.IDLE, intentResult.reason)
                }
            }
        } else if (currentTarget != null && pkg == currentTarget) {
            redirectAttempts = 0
            if (adSessionStartedAtMs > 0L) {
                adSessionStartedAtMs = 0L
                val rootNode = rootInActiveWindow
                val verifyTree = rootNode?.let { snapshotNode(it, maxDepth = 7) }
                if (rootNode != null) recycleSafely(rootNode)
                if (verifyTree != null) {
                    val verification = rewardVerifier.verifyRewardGranted(verifyTree)
                    _lastStatus.value = verification.reason
                }
            }
            stateMachine.transitionTo(SmartEngineState.TARGET_FOREGROUND, "Hedef ön planda.")
        }

        val rootNode = rootInActiveWindow ?: return
        val snapshotTree = snapshotNode(rootNode, maxDepth = 9)
        recycleSafely(rootNode)
        if (snapshotTree != null) {
            val battery = profileManager.readDeviceContext(applicationContext).batteryPercent
            serviceScope.launch {
                processNodeSnapshot(pkg, className, snapshotTree, battery)
            }
        }
    }

    private suspend fun processNodeSnapshot(
        pkg: String,
        windowName: String,
        root: UiNode,
        batteryPct: Int
    ) {
        val windowKey = "$pkg::$windowName"
        val now = System.currentTimeMillis()
        if (lastWindowKey == windowKey && now - lastClickTime < DEBOUNCE_MS) return

        val (effectiveProfile, _) = profileManager.resolveEffectiveProfile(
            preferredProfile = ContextProfile.NORMAL,
            autoAdjustEnabled = true,
            snapshot = profileManager.readDeviceContext(applicationContext)
        )

        val windowType = if (isRedirectOrAdPackage(pkg, windowName)) {
            WindowType.FULLSCREEN_ACTIVITY
        } else {
            WindowType.POPUP
        }

        // 1. Ödüllü oturum açıksa geri sayımı kontrol et
        val rewardedSnap = rewardController.snapshot.value
        if (rewardedSnap.state == RewardedSessionState.AD_PLAYING && adSessionStartedAtMs > 0L) {
            if (rewardController.shouldThrottlePlayingScan()) return
            val elapsedAdMs = now - adSessionStartedAtMs
            val countdown = findCountdownSeconds(root)
            if (countdown != null && countdown > 0) {
                rewardController.transition(
                    RewardedSessionState.WAIT_FOR_CLOSE_OR_SKIP,
                    "Geri sayım bekleniyor: ${countdown} sn",
                    countdownSec = countdown
                )
                return
            }
            val closeNode = rewardController.findPrioritizedCloseOrSkipNode(root)
            if (closeNode != null) {
                clickTargetNodeOrGesture(closeNode, windowKey, allowBackFallback = elapsedAdMs < 120_000L)
                return
            }
            if (elapsedAdMs >= 120_000L) {
                _lastStatus.value = "Uzun reklam (>120 sn): sadece close/skip aranıyor."
                return
            }
        }

        // 2–3. Normal Banner / Interstitial kapatma: yalnızca "Sadece Ödüllü Modu" kapalıysa çalışır
        if (!_rewardedOnlyMode.value) {
            val memHit = closeMemory.findMatchingNode(root, pkg, windowName)
            if (memHit != null) {
                val (sig, matched) = memHit
                if (!closeMemory.isBlacklisted(pkg, matched.text ?: matched.contentDescription)) {
                    val humanDelay = antiLoopGuard.computeHumanDelayMs()
                    delay(humanDelay)
                    clickTargetNodeOrGesture(matched, windowKey, allowBackFallback = false)
                    closeMemory.recordSuccess(pkg, windowName, matched, sig.parentClassChain)
                    _lastStatus.value = "Hafızadan kapatıldı: ${matched.className}"
                    return
                }
            }

            val secondsInTarget = if (targetEnteredAtMs > 0L) (now - targetEnteredAtMs) / 1000L else 0L
            val scored = confidenceEngine.evaluate(
                root = root,
                context = ScoringContext(
                    packageName = pkg,
                    windowName = windowName,
                    windowType = windowType,
                    secondsSinceTargetEntered = secondsInTarget,
                    millisSinceLastUserTap = now,
                    autoCloseThreshold = effectiveProfile.autoCloseThreshold,
                    observeThreshold = effectiveProfile.observeThreshold
                )
            )

            if (scored.decision == ConfidenceDecision.AUTO_CLOSE &&
                !closeMemory.isBlacklisted(pkg, scored.matchedLabel)
            ) {
                val humanDelay = antiLoopGuard.computeHumanDelayMs()
                delay(humanDelay)
                val clicked = clickTargetNodeOrGesture(
                    target = scored.node,
                    windowKey = windowKey,
                    allowBackFallback = windowType == WindowType.FULLSCREEN_ACTIVITY
                )
                if (clicked) {
                    closeMemory.recordSuccess(pkg, windowName, scored.node, "AccessibilityTree")
                    _lastStatus.value = "Otomatik kapatıldı (skor ${scored.breakdown.totalScore}): ${scored.matchedLabel ?: scored.node.className}"
                }
                return
            }
        } else if (rewardNetworkDetector.hasBannerFooter(root) && adSessionStartedAtMs == 0L) {
            // Sadece Ödüllü Modu: normal Google banner alt barını atla
            return
        }

        // 4. Hedef uygulama içinde güvenli Watch Ad kontrolü (ekonomik mod değilse)
        if (batteryPct >= 15 && pkg == targetPackage && rewardedSnap.enabled && adSessionStartedAtMs == 0L) {
            val rewardMatch = rewardButtonDetector.detectBestButton(
                root = root,
                currentPackage = pkg,
                targetPackages = setOf(pkg),
                isTargetActivity = true,
                isAdCurrentlyActive = false
            )
            if (rewardMatch != null && rewardMatch.decision == RewardButtonDecision.AUTO_CLICK) {
                if (clickTargetNodeOrGesture(rewardMatch.node, windowKey, allowBackFallback = false)) {
                    rewardButtonDetector.recordClicked(rewardMatch.node.id)
                    _lastStatus.value = "Ödüllü buton tıklandı: ${rewardMatch.matchedLabel}"
                }
            }
        }
    }

    private fun handleRedirectDetected(targetPkg: String) {
        serviceScope.launch {
            val step = stateMachine.nextReturnStep(redirectAttempts)
            redirectAttempts = (redirectAttempts + 1).coerceAtMost(3)
            delay(350L)
            when (step.stepNumber) {
                1, 2 -> performGlobalAction(GLOBAL_ACTION_BACK)
                3 -> performGlobalAction(GLOBAL_ACTION_RECENTS)
                else -> {
                    val launchIntent = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP
                        )
                    }
                    if (launchIntent != null) startActivity(launchIntent)
                }
            }
            _lastStatus.value = "Anti-Kickout: ${step.label}"
        }
    }

    private fun clickTargetNodeOrGesture(
        target: UiNode,
        windowKey: String,
        allowBackFallback: Boolean
    ): Boolean {
        val now = System.currentTimeMillis()
        if (lastWindowKey == windowKey && now - lastClickTime < DEBOUNCE_MS) return false

        val root = rootInActiveWindow
        val liveNode = root?.let { findLiveNodeByBoundsOrId(it, target) }
        var acted = false

        if (liveNode != null && liveNode.isClickable) {
            acted = liveNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            recycleSafely(liveNode)
        }
        if (root != null) recycleSafely(root)

        if (!acted && target.bounds.width > 0 && target.bounds.height > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val (jx, jy) = antiLoopGuard.computeJitterOffsetPx()
            val tapX = ((target.bounds.left + target.bounds.right) / 2 + jx).toFloat().coerceAtLeast(1f)
            val tapY = ((target.bounds.top + target.bounds.bottom) / 2 + jy).toFloat().coerceAtLeast(1f)
            acted = dispatchHumanTap(tapX, tapY)
        }

        if (!acted && allowBackFallback) {
            acted = performGlobalAction(GLOBAL_ACTION_BACK)
        }

        if (acted) {
            lastClickTime = now
            lastWindowKey = windowKey
            antiLoopGuard.recordClick(windowKey, true)
        } else {
            antiLoopGuard.recordClick(windowKey, false)
        }
        return acted
    }

    private fun dispatchHumanTap(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findLiveNodeByBoundsOrId(root: AccessibilityNodeInfo, target: UiNode): AccessibilityNodeInfo? {
        val targetRect = Rect()
        root.getBoundsInScreen(targetRect)
        val viewId = root.viewIdResourceName.orEmpty()
        if ((target.id.isNotBlank() && viewId == target.id) ||
            (targetRect.left == target.bounds.left && targetRect.top == target.bounds.top &&
                targetRect.right == target.bounds.right && targetRect.bottom == target.bounds.bottom)
        ) {
            return AccessibilityNodeInfo.obtain(root)
        }
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val match = findLiveNodeByBoundsOrId(child, target)
            recycleSafely(child)
            if (match != null) return match
        }
        return null
    }

    private fun snapshotNode(node: AccessibilityNodeInfo, maxDepth: Int, depth: Int = 0): UiNode? {
        if (depth > maxDepth) return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val children = mutableListOf<UiNode>()
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            snapshotNode(child, maxDepth, depth + 1)?.let(children::add)
            recycleSafely(child)
        }
        return UiNode(
            id = node.viewIdResourceName ?: "node_${depth}_${rect.left}_${rect.top}",
            className = node.className?.toString()?.substringAfterLast('.') ?: "View",
            text = node.text?.toString(),
            contentDescription = node.contentDescription?.toString(),
            isClickable = node.isClickable,
            bounds = NodeRect(rect.left, rect.top, rect.right, rect.bottom),
            children = children
        )
    }

    private fun findCountdownSeconds(root: UiNode): Int? {
        val direct = AdTextPatterns.extractCountdownSeconds(root.text)
            ?: AdTextPatterns.extractCountdownSeconds(root.contentDescription)
        if (direct != null) return direct
        for (child in root.children) {
            val nested = findCountdownSeconds(child)
            if (nested != null) return nested
        }
        return null
    }

    private fun isRedirectOrAdPackage(pkg: String, activityName: String): Boolean {
        return rewardNetworkDetector.detectNetwork(pkg, activityName).name != "UNKNOWN" ||
            UserIntentDetector.REDIRECT_PACKAGES.any { pkg.startsWith(it, ignoreCase = true) }
    }

    private fun recycleSafely(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            runCatching { node.recycle() }
        }
    }

    override fun onInterrupt() {
        _lastStatus.value = "AutoAdCloserService kesintiye uğradı."
    }

    override fun onDestroy() {
        _isRunning.value = false
        _lastStatus.value = "AutoAdCloserService durduruldu."
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val DEBOUNCE_MS = 800L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _engineEnabled = MutableStateFlow(true)
        val engineEnabled: StateFlow<Boolean> = _engineEnabled.asStateFlow()

        private val _rewardedOnlyMode = MutableStateFlow(true)
        val rewardedOnlyMode: StateFlow<Boolean> = _rewardedOnlyMode.asStateFlow()

        private val _lastStatus = MutableStateFlow("Servis başlatılmadı (Sadece Ödüllü Modu).")
        val lastStatus: StateFlow<String> = _lastStatus.asStateFlow()

        fun setEngineEnabled(enabled: Boolean) {
            _engineEnabled.value = enabled
        }

        fun setRewardedOnlyMode(enabled: Boolean) {
            _rewardedOnlyMode.value = enabled
        }
    }
}
