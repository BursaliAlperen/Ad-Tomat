package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.detector.AntiLoopGuard
import com.example.detector.ContextProfileManager
import com.example.detector.GuardDecision
import com.example.detector.NodeRect
import com.example.detector.UiNode
import com.example.detector.UserIntentDetector
import com.example.rewarded.AdTextPatterns
import com.example.rewarded.RewardButtonDecision
import com.example.rewarded.RewardButtonDetector
import com.example.rewarded.RewardVerificationHelper
import com.example.rewarded.RewardedAdNetworkDetector
import com.example.rewarded.RewardedAdSessionController
import com.example.rewarded.RewardedSessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Seçili hedef uygulamalarda yalnızca ÖDÜLLÜ reklamları otomatik algılayıp
 * geri sayım bitince güvenli biçimde geçen/kapatan AccessibilityService.
 */
class AutoAdCloserService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private lateinit var intentDetector: UserIntentDetector
    private lateinit var antiLoopGuard: AntiLoopGuard
    private lateinit var profileManager: ContextProfileManager
    private lateinit var rewardButtonDetector: RewardButtonDetector
    private lateinit var rewardNetworkDetector: RewardedAdNetworkDetector
    private lateinit var rewardVerifier: RewardVerificationHelper
    private lateinit var rewardController: RewardedAdSessionController

    private var lastActiveTargetPackage: String? = null
    private var lastTargetSeenAtMs: Long = 0L
    private var lastClickTime: Long = 0L
    private var lastWindowKey: String? = null
    private var adSessionStartedAtMs: Long = 0L
    private var backFallbackCount: Int = 0
    private var lastCloseAttemptAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        intentDetector = UserIntentDetector()
        antiLoopGuard = AntiLoopGuard()
        profileManager = ContextProfileManager()
        rewardButtonDetector = RewardButtonDetector()
        rewardNetworkDetector = RewardedAdNetworkDetector()
        rewardVerifier = RewardVerificationHelper()
        rewardController = RewardedAdSessionController()

        // Home ekranından kaydedilmiş seçili uygulamaları ve sayaçları yükle
        _selectedPackages.value = TargetAppStore.loadSelectedPackages(applicationContext)
        _autoClickWatchAd.value = TargetAppStore.loadAutoClickWatchAd(applicationContext)
        _skippedCount.value = TargetAppStore.loadSkippedCount(applicationContext)

        _isRunning.value = true
        updateReadyStatus()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (!_engineEnabled.value) return

        val pkg = event.packageName?.toString().orEmpty()
        val className = event.className?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return

        val selected = _selectedPackages.value
        if (selected.isEmpty()) {
            _lastStatus.value = "Önce Home ekranından en az bir uygulama seçin."
            return
        }

        val deviceCtx = profileManager.readDeviceContext(applicationContext)
        rewardController.enforceBatteryGuard(deviceCtx.batteryPercent)

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                intentDetector.recordUserTouch()
                return
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                handleWindowStateChanged(pkg, className, selected)
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (!shouldProcessPackage(pkg, className, selected)) return
                val rootNode = runCatching { rootInActiveWindow }.getOrNull() ?: return
                val snapshotTree = snapshotNode(rootNode, maxDepth = 10)
                recycleSafely(rootNode)
                if (snapshotTree == null) return

                val hash = antiLoopGuard.computeTreeHash(snapshotTree)
                if (antiLoopGuard.checkContentEvent(hash) !is GuardDecision.Allow) {
                    return
                }
                serviceScope.launch {
                    processRewardedSnapshot(pkg, className, snapshotTree, deviceCtx.batteryPercent, selected)
                }
            }
        }
    }

    private fun handleWindowStateChanged(pkg: String, className: String, selected: Set<String>) {
        val now = System.currentTimeMillis()
        val isSelectedTarget = pkg in selected
        val detectedNet = rewardNetworkDetector.detectNetwork(pkg, className)
        val isKnownAdWindow = detectedNet.name != "UNKNOWN" ||
            className.contains("AdActivity", ignoreCase = true) ||
            className.contains("Rewarded", ignoreCase = true) ||
            className.contains("Interstitial", ignoreCase = true) ||
            className.contains("AdUnit", ignoreCase = true) ||
            className.contains("AppLovin", ignoreCase = true)

        if (isSelectedTarget && !isKnownAdWindow) {
            lastActiveTargetPackage = pkg
            lastTargetSeenAtMs = now
            if (adSessionStartedAtMs > 0L) {
                adSessionStartedAtMs = 0L
                backFallbackCount = 0
                val rootNode = runCatching { rootInActiveWindow }.getOrNull()
                val verifyTree = rootNode?.let { snapshotNode(it, maxDepth = 7) }
                if (rootNode != null) recycleSafely(rootNode)
                if (verifyTree != null) {
                    val verification = rewardVerifier.verifyRewardGranted(verifyTree)
                    _lastStatus.value = verification.reason
                }
            } else {
                _lastStatus.value = "İzleniyor: ${pkg.substringAfterLast('.')}"
            }
            return
        }

        if (isKnownAdWindow && isFromActiveSelectedSession(pkg, selected, now)) {
            if (adSessionStartedAtMs == 0L) {
                adSessionStartedAtMs = now
                backFallbackCount = 0
            }
            rewardController.transition(
                RewardedSessionState.AD_PLAYING,
                "Ödüllü reklam açık: ${if (detectedNet.name != "UNKNOWN") detectedNet.label else "AdActivity"}",
                networkLabel = detectedNet.label
            )
            _lastStatus.value = "Ödüllü reklam algılandı, kapatma bekleniyor…"
        }

        if (!shouldProcessPackage(pkg, className, selected)) return

        val rootNode = runCatching { rootInActiveWindow }.getOrNull() ?: return
        val snapshotTree = snapshotNode(rootNode, maxDepth = 10)
        recycleSafely(rootNode)
        if (snapshotTree != null) {
            val battery = profileManager.readDeviceContext(applicationContext).batteryPercent
            serviceScope.launch {
                processRewardedSnapshot(pkg, className, snapshotTree, battery, selected)
            }
        }
    }

    private fun shouldProcessPackage(pkg: String, className: String, selected: Set<String>): Boolean {
        val now = System.currentTimeMillis()
        if (pkg in selected) return true
        val isAdSdk = rewardNetworkDetector.detectNetwork(pkg, className).name != "UNKNOWN" ||
            className.contains("AdActivity", ignoreCase = true) ||
            className.contains("Rewarded", ignoreCase = true)
        return isAdSdk && isFromActiveSelectedSession(pkg, selected, now)
    }

    private fun isFromActiveSelectedSession(pkg: String, selected: Set<String>, now: Long): Boolean {
        if (pkg in selected) return true
        val lastPkg = lastActiveTargetPackage ?: return false
        return lastPkg in selected && (now - lastTargetSeenAtMs) < SESSION_GRACE_WINDOW_MS
    }

    private fun processRewardedSnapshot(
        pkg: String,
        windowName: String,
        root: UiNode,
        batteryPct: Int,
        selected: Set<String>
    ) {
        val windowKey = "$pkg::$windowName"
        val now = System.currentTimeMillis()
        if (lastWindowKey == windowKey && now - lastClickTime < DEBOUNCE_MS) return

        val screenW = resources.displayMetrics.widthPixels.coerceAtLeast(320)
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(320)

        val detectedNet = rewardNetworkDetector.detectNetwork(pkg, windowName)
        val isKnownAdActivity = detectedNet.name != "UNKNOWN" ||
            windowName.contains("AdActivity", ignoreCase = true) ||
            windowName.contains("Rewarded", ignoreCase = true) ||
            windowName.contains("AdUnit", ignoreCase = true)
        val isFullscreenOverlay = rewardNetworkDetector.isFullscreenAdOverlay(root, screenW, screenH)
        val isAdOverlayNow = isKnownAdActivity || isFullscreenOverlay

        if (isAdOverlayNow) {
            if (adSessionStartedAtMs == 0L) {
                adSessionStartedAtMs = now
                backFallbackCount = 0
            }

            if (rewardController.shouldThrottlePlayingScan()) return

            // Geri sayım varsa ödül kaybolmasın diye ASLA erken kapatma!
            val countdown = findCountdownSeconds(root)
            if (countdown != null && countdown > 0) {
                rewardController.transition(
                    RewardedSessionState.WAIT_FOR_CLOSE_OR_SKIP,
                    "Geri sayım bekleniyor: $countdown sn",
                    countdownSec = countdown
                )
                _lastStatus.value = "Geri sayım: $countdown sn (ödül korunuyor)"
                return
            }

            val elapsedAdMs = now - adSessionStartedAtMs

            // Gerçek ekran boyutlarıyla (yatay/dikey uyumlu) güvenli kapatma/skip düğmesini ara
            val closeNode = rewardController.findPrioritizedCloseOrSkipNode(
                root = root,
                screenWidth = screenW,
                screenHeight = screenH,
                allowCornerIconFallback = isFullscreenOverlay || isKnownAdActivity
            )

            if (closeNode != null) {
                val label = closeNode.text ?: closeNode.contentDescription ?: closeNode.id.substringAfterLast('/')
                val clicked = clickTargetNodeOrGesture(closeNode, windowKey, allowBackFallback = false)
                if (clicked) {
                    recordSkippedSuccess(label.ifBlank { "Kapat" })
                }
                return
            }

            // Reklam 4 sn'den uzun süredir açık ve geri sayım yoksa kontrollü BACK dene (en fazla 2 kez)
            if (elapsedAdMs in 4_000L..120_000L &&
                backFallbackCount < 2 &&
                (now - lastCloseAttemptAtMs) > BACK_RETRY_INTERVAL_MS
            ) {
                lastCloseAttemptAtMs = now
                backFallbackCount++
                val backed = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }.getOrDefault(false)
                if (backed) {
                    lastClickTime = now
                    lastWindowKey = windowKey
                    recordSkippedSuccess("Geri")
                }
            } else if (elapsedAdMs >= 120_000L) {
                _lastStatus.value = "Uzun reklam (>120 sn): sadece kapatma simgesi aranıyor."
            }
            return
        }

        // Kullanıcı küçük bir banner görüyorsa dokunma!
        if (rewardNetworkDetector.hasBannerFooter(root)) {
            return
        }

        // İsteğe bağlı: hedef uygulama içinde "Reklam İzle" butonuna otomatik tıkla
        if (_autoClickWatchAd.value && batteryPct >= 15 && pkg in selected && adSessionStartedAtMs == 0L) {
            val rewardMatch = rewardButtonDetector.detectBestButton(
                root = root,
                currentPackage = pkg,
                targetPackages = selected,
                isTargetActivity = true,
                isAdCurrentlyActive = false,
                askConfirmationEnabled = false,
                density = resources.displayMetrics.density
            )
            if (rewardMatch != null && rewardMatch.decision == RewardButtonDecision.AUTO_CLICK) {
                if (clickTargetNodeOrGesture(rewardMatch.node, windowKey, allowBackFallback = false)) {
                    rewardButtonDetector.recordClicked(rewardMatch.node.id)
                    _lastStatus.value = "Ödüllü buton tıklandı: ${rewardMatch.matchedLabel}"
                }
            }
        }
    }

    private fun recordSkippedSuccess(reasonLabel: String) {
        val next = _skippedCount.value + 1
        _skippedCount.value = next
        runCatching { TargetAppStore.saveSkippedCount(applicationContext, next) }
        _lastStatus.value = "Ödüllü reklam geçildi ($reasonLabel) · Toplam: $next"
    }

    private fun clickTargetNodeOrGesture(
        target: UiNode,
        windowKey: String,
        allowBackFallback: Boolean
    ): Boolean {
        val now = System.currentTimeMillis()
        if (lastWindowKey == windowKey && now - lastClickTime < DEBOUNCE_MS) return false

        val root = runCatching { rootInActiveWindow }.getOrNull()
        val liveNode = root?.let { findLiveNodeByBoundsOrId(it, target) }
        var acted = false

        if (liveNode != null && liveNode.isClickable) {
            acted = runCatching { liveNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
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
            acted = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }.getOrDefault(false)
        }

        if (acted) {
            lastClickTime = now
            lastCloseAttemptAtMs = now
            lastWindowKey = windowKey
            antiLoopGuard.recordClick(windowKey, true)
        } else {
            antiLoopGuard.recordClick(windowKey, false)
        }
        return acted
    }

    private fun dispatchHumanTap(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return runCatching {
            val path = Path().apply { moveTo(x, y) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        }.getOrDefault(false)
    }

    private fun findLiveNodeByBoundsOrId(root: AccessibilityNodeInfo, target: UiNode): AccessibilityNodeInfo? {
        val targetRect = Rect()
        root.getBoundsInScreen(targetRect)
        val viewId = root.viewIdResourceName.orEmpty()
        if ((target.id.isNotBlank() && !target.id.startsWith("node_") && viewId == target.id) ||
            (targetRect.left == target.bounds.left && targetRect.top == target.bounds.top &&
                targetRect.right == target.bounds.right && targetRect.bottom == target.bounds.bottom)
        ) {
            return runCatching { AccessibilityNodeInfo.obtain(root) }.getOrNull()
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

    private fun updateReadyStatus() {
        val count = _selectedPackages.value.size
        _lastStatus.value = when {
            !_engineEnabled.value -> "Otomatik geçme duraklatıldı."
            count == 0 -> "Servis hazır · Uygulama seçin."
            else -> "Aktif · $count seçili uygulamada ödüllü reklam izleniyor."
        }
    }

    private fun recycleSafely(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            runCatching { node.recycle() }
        }
    }

    override fun onInterrupt() {
        _lastStatus.value = "Erişilebilirlik servisi kesintiye uğradı."
    }

    override fun onDestroy() {
        _isRunning.value = false
        _lastStatus.value = "Erişilebilirlik servisi durduruldu."
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val DEBOUNCE_MS = 800L
        private const val BACK_RETRY_INTERVAL_MS = 3_500L
        private const val SESSION_GRACE_WINDOW_MS = 3 * 60 * 1000L // 3 dk

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _engineEnabled = MutableStateFlow(true)
        val engineEnabled: StateFlow<Boolean> = _engineEnabled.asStateFlow()

        private val _rewardedOnlyMode = MutableStateFlow(true)
        val rewardedOnlyMode: StateFlow<Boolean> = _rewardedOnlyMode.asStateFlow()

        private val _autoClickWatchAd = MutableStateFlow(false)
        val autoClickWatchAd: StateFlow<Boolean> = _autoClickWatchAd.asStateFlow()

        private val _selectedPackages = MutableStateFlow<Set<String>>(emptySet())
        val selectedPackages: StateFlow<Set<String>> = _selectedPackages.asStateFlow()

        private val _skippedCount = MutableStateFlow(0)
        val skippedCount: StateFlow<Int> = _skippedCount.asStateFlow()

        private val _lastStatus = MutableStateFlow("Hazır · İzin verin ve uygulama seçin.")
        val lastStatus: StateFlow<String> = _lastStatus.asStateFlow()

        fun setEngineEnabled(enabled: Boolean) {
            _engineEnabled.value = enabled
            _lastStatus.value = if (enabled) {
                val c = _selectedPackages.value.size
                if (c > 0) "Aktif · $c seçili uygulamada ödüllü reklam izleniyor." else "Hazır · Uygulama seçin."
            } else {
                "Duraklatıldı."
            }
        }

        fun setRewardedOnlyMode(enabled: Boolean) {
            _rewardedOnlyMode.value = enabled
        }

        fun setAutoClickWatchAd(enabled: Boolean) {
            _autoClickWatchAd.value = enabled
        }

        fun setSelectedPackages(packages: Set<String>) {
            _selectedPackages.value = packages.toSet()
            _lastStatus.value = if (!_engineEnabled.value) {
                "Duraklatıldı."
            } else if (packages.isEmpty()) {
                "Önce Home ekranından en az bir uygulama seçin."
            } else {
                "Aktif · ${packages.size} seçili uygulamada ödüllü reklam izleniyor."
            }
        }

        fun resetSkippedCount() {
            _skippedCount.value = 0
        }
    }
}
