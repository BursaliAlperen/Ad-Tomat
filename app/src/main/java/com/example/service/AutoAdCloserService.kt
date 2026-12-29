package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.detector.AntiLoopGuard
import com.example.detector.ContextProfileManager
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class AutoLoopStep(val label: String) {
    CLICK_WHEEL("Çark bekleniyor"),
    CLICK_FREE("Ücretsiz bekleniyor"),
    WAIT_AD_START("Reklam açılıyor"),
    WATCHING_AD("Reklam izleniyor / X bekleniyor"),
    COOLDOWN_AFTER_AD("Dönüldü, tekrar hazırlanıyor")
}

/**
 * GERÇEK AccessibilityService oto-tıklayıcı:
 * 1) Seçili oyun (ör: Blobs) açılınca sağ üstteki Çark'a otomatik basar.
 * 2) Ardından yeşil ÜCRETSİZ butonuna (düğüm veya gerçek koordinat jesti ile) basar.
 * 3) Ödüllü reklamda X / × / ✕ / ← / Close / Skip çıktığı AN otomatik tıklar.
 * 4) Google Play Store veya tarayıcıya atarsa X kapatır / Geri basar / seçili oyuna geri yollar.
 * 5) Keep-screen-on açıkken CPU uyanıklığını (PARTIAL_WAKE_LOCK) korur.
 */
class AutoAdCloserService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watcherJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private lateinit var intentDetector: UserIntentDetector
    private lateinit var antiLoopGuard: AntiLoopGuard
    private lateinit var profileManager: ContextProfileManager
    private lateinit var rewardButtonDetector: RewardButtonDetector
    private lateinit var rewardNetworkDetector: RewardedAdNetworkDetector
    private lateinit var rewardVerifier: RewardVerificationHelper
    private lateinit var rewardController: RewardedAdSessionController

    private var launcherPackages: Set<String> = emptySet()

    @Volatile
    private var lastActiveTargetPackage: String? = null
    @Volatile
    private var lastTargetSeenAtMs: Long = 0L
    @Volatile
    private var lastLauncherSeenAtMs: Long = 0L
    @Volatile
    private var adSessionStartedAtMs: Long = 0L
    @Volatile
    private var lastClickTime: Long = 0L
    @Volatile
    private var lastActionAtMs: Long = 0L
    @Volatile
    private var lastWindowKey: String? = null
    @Volatile
    private var popupDismissAttempts: Int = 0
    @Volatile
    private var backFallbackCount: Int = 0
    @Volatile
    private var isProcessingTick: Boolean = false

    // Çark -> Ücretsiz otomatik döngü durumu
    @Volatile
    private var loopStep: AutoLoopStep = AutoLoopStep.CLICK_WHEEL
    @Volatile
    private var nextLoopActionAtMs: Long = 0L
    @Volatile
    private var freeRetriesWithoutAd: Int = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        intentDetector = UserIntentDetector()
        antiLoopGuard = AntiLoopGuard()
        profileManager = ContextProfileManager()
        rewardButtonDetector = RewardButtonDetector()
        rewardNetworkDetector = RewardedAdNetworkDetector()
        rewardVerifier = RewardVerificationHelper()
        rewardController = RewardedAdSessionController()

        launcherPackages = resolveHomeLauncherPackages()
        _selectedPackages.value = TargetAppStore.loadSelectedPackages(applicationContext)
        _autoClickWatchAd.value = TargetAppStore.loadAutoClickWatchAd(applicationContext)
        _autoWheelFreeLoop.value = TargetAppStore.loadAutoWheelFreeLoop(applicationContext)
        _keepScreenOn.value = TargetAppStore.loadKeepScreenOn(applicationContext)
        _tapPoints.value = TargetAppStore.loadTapPoints(applicationContext)
        _skippedCount.value = TargetAppStore.loadSkippedCount(applicationContext)

        // Servis oyun açıkken bağlandıysa hedefi hemen yakala
        runCatching {
            val activePkg = rootInActiveWindow?.packageName?.toString()
            if (activePkg != null && activePkg in _selectedPackages.value) {
                lastActiveTargetPackage = activePkg
                lastTargetSeenAtMs = System.currentTimeMillis()
                resetLoopToStart(delayMs = 900L)
            }
        }

        _isRunning.value = true
        updateWakeLock()
        updateReadyStatus()
        startActiveWatcher()
    }

    private fun startActiveWatcher() {
        watcherJob?.cancel()
        watcherJob = serviceScope.launch {
            while (isActive) {
                delay(WATCHER_INTERVAL_MS)
                updateWakeLock()

                if (!_engineEnabled.value || _isCalibrating.value) continue
                val selected = _selectedPackages.value
                if (selected.isEmpty()) continue
                if (isProcessingTick) continue

                val hasActiveContext = adSessionStartedAtMs > 0L ||
                    (lastActiveTargetPackage != null &&
                        (System.currentTimeMillis() - lastTargetSeenAtMs) < SESSION_GRACE_WINDOW_MS &&
                        lastTargetSeenAtMs >= lastLauncherSeenAtMs)
                if (!hasActiveContext) continue

                isProcessingTick = true
                try {
                    inspectInteractiveWindows(selected)
                } finally {
                    isProcessingTick = false
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        if (!_engineEnabled.value || _isCalibrating.value) return

        val pkg = event.packageName?.toString().orEmpty()
        val className = event.className?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return

        val now = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            intentDetector.recordUserTouch()
            return
        }

        // Kullanıcı bilerek Ana Ekran / Launcher'a gittiyse oturumu durdur
        if (pkg in launcherPackages && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastLauncherSeenAtMs = now
            adSessionStartedAtMs = 0L
            popupDismissAttempts = 0
            backFallbackCount = 0
            loopStep = AutoLoopStep.CLICK_WHEEL
            _currentStepLabel.value = "Ana ekranda bekliyor"
            return
        }

        if (pkg.startsWith("com.android.settings") || pkg.startsWith("com.samsung.android.settings")) {
            return
        }

        val selected = _selectedPackages.value
        if (selected.isEmpty()) {
            _lastStatus.value = "Önce Home ekranından en az bir oyun seçin."
            return
        }

        val isKnownAdClass = isAdActivityOrClass(pkg, className)
        if (pkg in selected && !isKnownAdClass) {
            val freshReturn = adSessionStartedAtMs > 0L || popupDismissAttempts > 0
            val newlyEntered = lastActiveTargetPackage != pkg || (now - lastTargetSeenAtMs) > 15_000L
            lastActiveTargetPackage = pkg
            lastTargetSeenAtMs = now

            if (freshReturn) {
                adSessionStartedAtMs = 0L
                popupDismissAttempts = 0
                backFallbackCount = 0
                freeRetriesWithoutAd = 0
                // Ödülden dönüldü: çark animasyonu için kısa bekle, sonra tekrar ÜCRETSİZ'e bas
                loopStep = AutoLoopStep.COOLDOWN_AFTER_AD
                nextLoopActionAtMs = now + POST_AD_COOLDOWN_MS
                _currentStepLabel.value = AutoLoopStep.COOLDOWN_AFTER_AD.label
                _lastStatus.value = "Oyuna dönüldü: ${pkg.substringAfterLast('.')} · ${POST_AD_COOLDOWN_MS / 1000} sn sonra tekrar"
            } else if (newlyEntered) {
                resetLoopToStart(delayMs = INITIAL_ENTER_DELAY_MS)
            }
            return
        }

        if (isProcessingTick) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            serviceScope.launch {
                if (isProcessingTick) return@launch
                isProcessingTick = true
                try {
                    inspectInteractiveWindows(selected)
                } finally {
                    isProcessingTick = false
                }
            }
        }
    }

    private fun inspectInteractiveWindows(selected: Set<String>) {
        val now = System.currentTimeMillis()
        val windowList = runCatching { windows.orEmpty() }.getOrDefault(emptyList())

        val roots = mutableListOf<Triple<String, String, UiNode>>()
        var seenActive = false

        for (win in windowList) {
            val root = runCatching { win.root }.getOrNull() ?: continue
            val pkg = root.packageName?.toString().orEmpty()
            val cls = root.className?.toString().orEmpty()
            if (pkg.isEmpty() || pkg == packageName) {
                recycleSafely(root)
                continue
            }
            val snap = snapshotNode(root, maxDepth = MAX_TREE_DEPTH)
            recycleSafely(root)
            if (snap != null) {
                roots += Triple(pkg, cls, snap)
                if (win.isActive) seenActive = true
            }
        }

        if (roots.isEmpty() || !seenActive) {
            val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
            if (activeRoot != null) {
                val pkg = activeRoot.packageName?.toString().orEmpty()
                val cls = activeRoot.className?.toString().orEmpty()
                val snap = if (pkg.isNotEmpty() && pkg != packageName) {
                    snapshotNode(activeRoot, maxDepth = MAX_TREE_DEPTH)
                } else null
                recycleSafely(activeRoot)
                if (snap != null && roots.none { it.first == pkg && it.third.bounds == snap.bounds }) {
                    roots.add(0, Triple(pkg, cls, snap))
                }
            }
        }

        if (roots.isEmpty()) return

        val hasSelectedBehind = roots.any { (pkg, _, _) -> pkg in selected }
        val hasGoogleAdBehind = roots.any { (_, _, node) -> rewardNetworkDetector.hasBannerFooter(node) }
        val sessionValid = (lastActiveTargetPackage != null &&
            lastActiveTargetPackage in selected &&
            (now - lastTargetSeenAtMs) < SESSION_GRACE_WINDOW_MS &&
            lastTargetSeenAtMs >= lastLauncherSeenAtMs) || hasSelectedBehind

        if (!sessionValid) return

        roots.firstOrNull { it.first in selected }?.let { (pkg, _, _) ->
            lastActiveTargetPackage = pkg
            lastTargetSeenAtMs = now
        }

        val screenW = resources.displayMetrics.widthPixels.coerceAtLeast(320)
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(320)
        val targetToReturn = lastActiveTargetPackage ?: selected.firstOrNull()

        // 1) EN YÜKSEK ÖNCELİK: Google Play Store / Tarayıcı yönlendirmesini ANINDA kapat ve oyuna dön!
        val redirectWindow = roots.firstOrNull { (pkg, _, _) -> isRedirectPopupPackage(pkg) }
        if (redirectWindow != null && (hasGoogleAdBehind || hasSelectedBehind || adSessionStartedAtMs > 0L || (now - lastTargetSeenAtMs) < 90_000L)) {
            loopStep = AutoLoopStep.WATCHING_AD
            _currentStepLabel.value = "Play Store kapatılıyor"
            handleRedirectPopup(
                pkg = redirectWindow.first,
                windowClass = redirectWindow.second,
                node = redirectWindow.third,
                targetPkg = targetToReturn
            )
            return
        }

        // 2) ÖNCELİK: Ödüllü reklam açık (AdActivity / SDK / tam ekran Google reklamları overlay)
        val adWindow = roots.firstOrNull { (pkg, cls, node) ->
            isAdActivityOrClass(pkg, cls) ||
                rewardNetworkDetector.isFullscreenAdOverlay(node, screenW, screenH)
        }
        if (adWindow != null) {
            loopStep = AutoLoopStep.WATCHING_AD
            _currentStepLabel.value = AutoLoopStep.WATCHING_AD.label
            handleRewardedAdWindow(
                pkg = adWindow.first,
                windowClass = adWindow.second,
                node = adWindow.third,
                screenW = screenW,
                screenH = screenH,
                targetPkg = targetToReturn
            )
            return
        }

        // Reklam kapandıysa ve seçili oyuna geri döndüysek döngüyü hazırla
        val gameWindow = roots.firstOrNull { it.first in selected } ?: return
        if (adSessionStartedAtMs > 0L) {
            adSessionStartedAtMs = 0L
            popupDismissAttempts = 0
            backFallbackCount = 0
            freeRetriesWithoutAd = 0
            loopStep = AutoLoopStep.COOLDOWN_AFTER_AD
            nextLoopActionAtMs = now + POST_AD_COOLDOWN_MS
            _currentStepLabel.value = AutoLoopStep.COOLDOWN_AFTER_AD.label
            return
        }

        // 3) Oyun içindeyken GERÇEK Çark → Ücretsiz oto-tıklama döngüsü!
        if (_autoWheelFreeLoop.value) {
            runGameAutoLoopTick(gameWindow.first, gameWindow.second, gameWindow.third, screenW, screenH, now)
        } else if (_autoClickWatchAd.value) {
            tryClickWatchAdNode(gameWindow.first, gameWindow.second, gameWindow.third, selected)
        }
    }

    private fun runGameAutoLoopTick(
        pkg: String,
        windowClass: String,
        root: UiNode,
        screenW: Int,
        screenH: Int,
        now: Long
    ) {
        if (now < nextLoopActionAtMs) return
        val pts = _tapPoints.value.clamped()

        when (loopStep) {
            AutoLoopStep.CLICK_WHEEL -> {
                val tx = screenW * pts.wheelXRatio
                val ty = screenH * pts.wheelYRatio
                val tapped = dispatchHumanTap(tx, ty)
                if (tapped) {
                    _wheelTapCount.value = _wheelTapCount.value + 1
                    _currentStepLabel.value = "Çark tıklandı → Ücretsiz"
                    _lastStatus.value = "1) Çark tıklandı (${tx.toInt()}, ${ty.toInt()})"
                    loopStep = AutoLoopStep.CLICK_FREE
                    nextLoopActionAtMs = now + AFTER_WHEEL_DELAY_MS
                }
            }

            AutoLoopStep.CLICK_FREE -> {
                // Önce gerçek erişilebilirlik düğümü ("ÜCRETSİZ" / "Reklam İzle") varsa onu tıkla
                val clickedNode = tryClickWatchAdNode(pkg, windowClass, root, setOf(pkg))
                val tapped = if (clickedNode) {
                    true
                } else {
                    val tx = screenW * pts.freeXRatio
                    val ty = screenH * pts.freeYRatio
                    dispatchHumanTap(tx, ty).also { ok ->
                        if (ok) {
                            _lastStatus.value = "2) Ücretsiz tıklandı (${tx.toInt()}, ${ty.toInt()})"
                        }
                    }
                }
                if (tapped) {
                    _freeTapCount.value = _freeTapCount.value + 1
                    _currentStepLabel.value = AutoLoopStep.WAIT_AD_START.label
                    loopStep = AutoLoopStep.WAIT_AD_START
                    nextLoopActionAtMs = now + WAIT_AD_START_MS
                }
            }

            AutoLoopStep.WAIT_AD_START -> {
                // Reklam 5 sn içinde açılmadıysa: önce tekrar ÜCRETSİZ dene, 2. denemede Çark'a dön
                freeRetriesWithoutAd++
                if (freeRetriesWithoutAd >= 2) {
                    freeRetriesWithoutAd = 0
                    loopStep = AutoLoopStep.CLICK_WHEEL
                    _currentStepLabel.value = AutoLoopStep.CLICK_WHEEL.label
                } else {
                    loopStep = AutoLoopStep.CLICK_FREE
                    _currentStepLabel.value = AutoLoopStep.CLICK_FREE.label
                }
                nextLoopActionAtMs = now + 600L
            }

            AutoLoopStep.COOLDOWN_AFTER_AD -> {
                loopStep = AutoLoopStep.CLICK_FREE
                nextLoopActionAtMs = now + 300L
            }

            AutoLoopStep.WATCHING_AD -> {
                loopStep = AutoLoopStep.CLICK_FREE
                nextLoopActionAtMs = now + 800L
            }
        }
    }

    private fun tryClickWatchAdNode(
        pkg: String,
        windowClass: String,
        root: UiNode,
        selected: Set<String>
    ): Boolean {
        val battery = profileManager.readDeviceContext(applicationContext).batteryPercent
        if (battery < 15 || adSessionStartedAtMs > 0L) return false
        val match = rewardButtonDetector.detectBestButton(
            root = root,
            currentPackage = pkg,
            targetPackages = selected,
            isTargetActivity = true,
            isAdCurrentlyActive = false,
            askConfirmationEnabled = false,
            density = resources.displayMetrics.density
        )
        if (match != null && match.decision == RewardButtonDecision.AUTO_CLICK) {
            val windowKey = "$pkg::$windowClass"
            if (clickNodeReliably(match.node, pkg, windowKey)) {
                rewardButtonDetector.recordClicked(match.node.id)
                _lastStatus.value = "Ödüllü buton tıklandı: ${match.matchedLabel}"
                return true
            }
        }
        return false
    }

    private fun handleRedirectPopup(
        pkg: String,
        windowClass: String,
        node: UiNode,
        targetPkg: String?
    ) {
        val now = System.currentTimeMillis()
        if (now - lastActionAtMs < REDIRECT_COOLDOWN_MS) return
        val windowKey = "$pkg::$windowClass"

        val closeX = rewardController.findPopupCloseNode(node, node.bounds)
        if (closeX != null) {
            _lastStatus.value = "Play Store X kapatılıyor…"
            val clicked = clickNodeReliably(closeX, pkg, windowKey)
            if (clicked) {
                popupDismissAttempts++
                lastActionAtMs = now
                recordSkippedSuccess("Play Store X")
                return
            }
        }

        if (popupDismissAttempts < 1) {
            popupDismissAttempts++
            lastActionAtMs = now
            val backed = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }.getOrDefault(false)
            if (backed) {
                _lastStatus.value = "Play Store kapatılıyor (Geri)…"
                return
            }
        }

        if (targetPkg != null) {
            lastActionAtMs = now
            popupDismissAttempts = 0
            bringTargetAppToFront(targetPkg)
        }
    }

    private fun handleRewardedAdWindow(
        pkg: String,
        windowClass: String,
        node: UiNode,
        screenW: Int,
        screenH: Int,
        targetPkg: String?
    ) {
        val now = System.currentTimeMillis()
        if (adSessionStartedAtMs == 0L) {
            adSessionStartedAtMs = now
            backFallbackCount = 0
            popupDismissAttempts = 0
            freeRetriesWithoutAd = 0
        }
        val windowKey = "$pkg::$windowClass"
        if (now - lastActionAtMs < ACTION_COOLDOWN_MS) return

        val textCountdown = findCountdownSeconds(node)
        val badgeCountdown = rewardController.findStandaloneCornerCountdown(node, screenW, screenH)
        val activeCountdown = textCountdown ?: badgeCountdown
        if (activeCountdown != null && activeCountdown > 0) {
            rewardController.transition(
                RewardedSessionState.WAIT_FOR_CLOSE_OR_SKIP,
                "Geri sayım bekleniyor: $activeCountdown sn",
                countdownSec = activeCountdown
            )
            _currentStepLabel.value = "Geri sayım: $activeCountdown sn"
            _lastStatus.value = "Geri sayım: $activeCountdown sn (ödül korunuyor)"
            return
        }

        val elapsedAdMs = now - adSessionStartedAtMs

        val closeNode = rewardController.findPrioritizedCloseOrSkipNode(
            root = node,
            screenWidth = screenW,
            screenHeight = screenH,
            allowCornerIconFallback = true
        )
        if (closeNode != null) {
            val label = closeNode.text ?: closeNode.contentDescription ?: closeNode.id.substringAfterLast('/')
            val clicked = clickNodeReliably(closeNode, pkg, windowKey)
            if (clicked) {
                lastActionAtMs = now
                recordSkippedSuccess(label.ifBlank { "X / ←" })
            }
            return
        }

        if (elapsedAdMs in 2_800L..120_000L && backFallbackCount < 2) {
            backFallbackCount++
            lastActionAtMs = now
            val backed = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }.getOrDefault(false)
            if (backed) {
                recordSkippedSuccess("Geri")
                return
            }
        }

        if (elapsedAdMs >= 7_000L && targetPkg != null && pkg != targetPkg && isRedirectPopupPackage(pkg)) {
            lastActionAtMs = now
            bringTargetAppToFront(targetPkg)
        }
    }

    private fun clickNodeReliably(target: UiNode, targetPkg: String, windowKey: String): Boolean {
        val now = System.currentTimeMillis()
        if (lastWindowKey == windowKey && now - lastClickTime < DEBOUNCE_MS) return false

        var actedByAction = false
        val candidateRoots = collectLiveRootsForPackage(targetPkg)
        for (liveRoot in candidateRoots) {
            val liveNode = findLiveNodeByBoundsOrId(liveRoot, target)
            if (liveNode != null) {
                var cur: AccessibilityNodeInfo? = liveNode
                var depth = 0
                while (cur != null && depth < 4 && !actedByAction) {
                    if (cur.isClickable && cur.isEnabled) {
                        actedByAction = runCatching {
                            cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        }.getOrDefault(false)
                    }
                    val nextParent = runCatching { cur.parent }.getOrNull()
                    if (cur !== liveNode) recycleSafely(cur)
                    cur = nextParent
                    depth++
                }
                if (cur != null && cur !== liveNode) recycleSafely(cur)
                recycleSafely(liveNode)
            }
            recycleSafely(liveRoot)
            if (actedByAction) break
        }

        // ACTION_CLICK başarısızsa veya tıklanan düğüm hala kapanmadıysa gerçek dokunma jesti gönder
        var actedByGesture = false
        if (!actedByAction && target.bounds.width > 0 && target.bounds.height > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val tapX = ((target.bounds.left + target.bounds.right) / 2f).coerceAtLeast(2f)
            val tapY = ((target.bounds.top + target.bounds.bottom) / 2f).coerceAtLeast(2f)
            actedByGesture = dispatchHumanTap(tapX, tapY)
        }

        val success = actedByAction || actedByGesture
        if (success) {
            lastClickTime = now
            lastWindowKey = windowKey
            antiLoopGuard.recordClick(windowKey, true)
        } else {
            antiLoopGuard.recordClick(windowKey, false)
        }
        return success
    }

    private fun bringTargetAppToFront(targetPkg: String) {
        val intent = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        if (intent != null) {
            val launched = runCatching { startActivity(intent) }.isSuccess
            if (launched) {
                adSessionStartedAtMs = 0L
                _lastStatus.value = "Otomatik geri dönüldü: ${targetPkg.substringAfterLast('.')}"
            }
        }
    }

    private fun resetLoopToStart(delayMs: Long) {
        loopStep = AutoLoopStep.CLICK_WHEEL
        freeRetriesWithoutAd = 0
        nextLoopActionAtMs = System.currentTimeMillis() + delayMs
        _currentStepLabel.value = AutoLoopStep.CLICK_WHEEL.label
    }

    private fun collectLiveRootsForPackage(targetPkg: String): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        runCatching {
            for (win in windows.orEmpty()) {
                val r = win.root ?: continue
                if (r.packageName?.toString() == targetPkg) {
                    out += r
                } else {
                    recycleSafely(r)
                }
            }
        }
        if (out.isEmpty()) {
            runCatching {
                rootInActiveWindow?.let { r ->
                    if (r.packageName?.toString() == targetPkg) out += r else recycleSafely(r)
                }
            }
        }
        return out
    }

    private fun dispatchHumanTap(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        return runCatching {
            val safeX = x.coerceAtLeast(2f)
            val safeY = y.coerceAtLeast(2f)
            val path = Path().apply { moveTo(safeX, safeY) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 75L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        }.getOrDefault(false)
    }

    private fun findLiveNodeByBoundsOrId(root: AccessibilityNodeInfo, target: UiNode): AccessibilityNodeInfo? {
        val targetRect = Rect()
        root.getBoundsInScreen(targetRect)
        val viewId = root.viewIdResourceName.orEmpty()
        val sameId = target.id.isNotBlank() && !target.id.startsWith("node_") && viewId == target.id
        val sameBounds = targetRect.left == target.bounds.left &&
            targetRect.top == target.bounds.top &&
            targetRect.right == target.bounds.right &&
            targetRect.bottom == target.bounds.bottom

        if (sameId && sameBounds) {
            return runCatching { AccessibilityNodeInfo.obtain(root) }.getOrNull()
        }
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val match = findLiveNodeByBoundsOrId(child, target)
            recycleSafely(child)
            if (match != null) return match
        }
        if (sameId || (sameBounds && target.bounds.width > 0 && target.bounds.height > 0)) {
            return runCatching { AccessibilityNodeInfo.obtain(root) }.getOrNull()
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

    private fun isAdActivityOrClass(pkg: String, className: String): Boolean {
        return rewardNetworkDetector.detectNetwork(pkg, className).name != "UNKNOWN" ||
            className.contains("AdActivity", ignoreCase = true) ||
            className.contains("Rewarded", ignoreCase = true) ||
            className.contains("AdUnit", ignoreCase = true) ||
            className.contains("AppLovin", ignoreCase = true) ||
            className.contains("FullscreenAd", ignoreCase = true)
    }

    private fun isRedirectPopupPackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower == "com.android.vending" ||
            lower == "com.android.chrome" ||
            lower == "com.sec.android.app.sbrowser" ||
            lower == "com.google.android.packageinstaller" ||
            lower.startsWith("org.chromium.")
    }

    private fun resolveHomeLauncherPackages(): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }
        }.getOrDefault(emptyList())
        return resolved.mapNotNull { it.activityInfo?.packageName }.toSet()
    }

    private fun updateWakeLock() {
        val shouldHold = _engineEnabled.value && _keepScreenOn.value
        if (shouldHold) {
            if (wakeLock?.isHeld != true) {
                val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "ReklamKapatici::AutoLoopWakeLock"
                ).apply {
                    setReferenceCounted(false)
                    runCatching { acquire(2 * 60 * 60 * 1000L) }
                }
            }
        } else {
            releaseWakeLock()
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun recordSkippedSuccess(reasonLabel: String) {
        val next = _skippedCount.value + 1
        _skippedCount.value = next
        runCatching { TargetAppStore.saveSkippedCount(applicationContext, next) }
        _lastStatus.value = "Geçildi ($reasonLabel) · Toplam: $next"
    }

    private fun updateReadyStatus() {
        val count = _selectedPackages.value.size
        _lastStatus.value = when {
            !_engineEnabled.value -> "Oto-tıklayıcı duraklatıldı."
            count == 0 -> "Servis hazır · Hedef oyun seçin."
            _autoWheelFreeLoop.value -> "Aktif · $count oyunda Çark → Ücretsiz → X döngüsü hazır."
            else -> "Aktif · $count oyunda sadece ödüllü reklam X kapatılıyor."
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
        watcherJob?.cancel()
        releaseWakeLock()
        _isRunning.value = false
        _lastStatus.value = "Erişilebilirlik servisi durduruldu."
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val DEBOUNCE_MS = 550L
        private const val ACTION_COOLDOWN_MS = 650L
        private const val REDIRECT_COOLDOWN_MS = 600L
        private const val WATCHER_INTERVAL_MS = 500L
        private const val INITIAL_ENTER_DELAY_MS = 1_500L
        private const val AFTER_WHEEL_DELAY_MS = 1_800L
        private const val WAIT_AD_START_MS = 5_000L
        private const val POST_AD_COOLDOWN_MS = 3_500L
        private const val MAX_TREE_DEPTH = 22
        private const val SESSION_GRACE_WINDOW_MS = 5 * 60 * 1000L

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _engineEnabled = MutableStateFlow(true)
        val engineEnabled: StateFlow<Boolean> = _engineEnabled.asStateFlow()

        private val _autoClickWatchAd = MutableStateFlow(true)
        val autoClickWatchAd: StateFlow<Boolean> = _autoClickWatchAd.asStateFlow()

        private val _autoWheelFreeLoop = MutableStateFlow(true)
        val autoWheelFreeLoop: StateFlow<Boolean> = _autoWheelFreeLoop.asStateFlow()

        private val _keepScreenOn = MutableStateFlow(true)
        val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

        private val _isCalibrating = MutableStateFlow(false)
        val isCalibrating: StateFlow<Boolean> = _isCalibrating.asStateFlow()

        private val _tapPoints = MutableStateFlow(AutomationTapPoints())
        val tapPoints: StateFlow<AutomationTapPoints> = _tapPoints.asStateFlow()

        private val _selectedPackages = MutableStateFlow<Set<String>>(emptySet())
        val selectedPackages: StateFlow<Set<String>> = _selectedPackages.asStateFlow()

        private val _skippedCount = MutableStateFlow(0)
        val skippedCount: StateFlow<Int> = _skippedCount.asStateFlow()

        private val _wheelTapCount = MutableStateFlow(0)
        val wheelTapCount: StateFlow<Int> = _wheelTapCount.asStateFlow()

        private val _freeTapCount = MutableStateFlow(0)
        val freeTapCount: StateFlow<Int> = _freeTapCount.asStateFlow()

        private val _currentStepLabel = MutableStateFlow("Beklemede")
        val currentStepLabel: StateFlow<String> = _currentStepLabel.asStateFlow()

        private val _lastStatus = MutableStateFlow("Hazır · İzin verin, oyunu seçin ve başlatın.")
        val lastStatus: StateFlow<String> = _lastStatus.asStateFlow()

        fun setEngineEnabled(enabled: Boolean) {
            _engineEnabled.value = enabled
            _lastStatus.value = if (enabled) {
                val c = _selectedPackages.value.size
                if (c > 0) "Aktif · $c oyunda oto Çark → Ücretsiz → X çalışıyor." else "Hazır · Oyun seçin."
            } else {
                "Oto-tıklayıcı duraklatıldı."
            }
        }

        fun setAutoClickWatchAd(enabled: Boolean) {
            _autoClickWatchAd.value = enabled
        }

        fun setAutoWheelFreeLoop(enabled: Boolean) {
            _autoWheelFreeLoop.value = enabled
        }

        fun setKeepScreenOn(enabled: Boolean) {
            _keepScreenOn.value = enabled
        }

        fun setCalibrating(calibrating: Boolean) {
            _isCalibrating.value = calibrating
        }

        fun setTapPoints(points: AutomationTapPoints) {
            _tapPoints.value = points.clamped()
        }

        fun setSelectedPackages(packages: Set<String>) {
            _selectedPackages.value = packages.toSet()
            _lastStatus.value = if (!_engineEnabled.value) {
                "Duraklatıldı."
            } else if (packages.isEmpty()) {
                "Önce Home ekranından oyun seçin."
            } else {
                "Aktif · ${packages.size} oyunda oto Çark → Ücretsiz → X hazır."
            }
        }

        fun resetSkippedCount() {
            _skippedCount.value = 0
            _wheelTapCount.value = 0
            _freeTapCount.value = 0
        }
    }
}
