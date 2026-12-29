package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.MainActivity
import com.example.detector.AntiLoopGuard
import com.example.detector.ContextProfileManager
import com.example.detector.NodeRect
import com.example.detector.UiNode
import com.example.detector.UserIntentDetector
import com.example.rewarded.AdTextPatterns
import com.example.rewarded.RewardButtonDecision
import com.example.rewarded.RewardButtonDetector
import com.example.rewarded.RewardedAdNetworkDetector
import com.example.rewarded.RewardedAdSessionController
import com.example.rewarded.RewardedSessionState
import com.example.vision.TemplateKind
import com.example.vision.TemplateStorage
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class AutoLoopStep(val label: String) {
    CLICK_WHEEL("Çark bekleniyor"),
    CLICK_FREE("Ücretsiz bekleniyor"),
    WAIT_AD_START("Reklam açılıyor"),
    WATCHING_AD("Reklam izleniyor / X bekleniyor"),
    COOLDOWN_AFTER_AD("Dönüldü, tekrar hazırlanıyor")
}

/**
 * GERÇEK AccessibilityService + Görsel Şablon + Otomatik Köşe-X motoru:
 * 1) Play Store / Tarayıcı açıldığında: Düğüm X → Kırpılmış X → Oto Köşe X → Geri → Oyuna Dön.
 * 2) Ödüllü reklam açıkken (AdMob, AppLovin, Unity, WebView):
 *    - Önce geri sayım rozetini/metnini bekler.
 *    - Düğüm X/←/Skip bulamazsa takeScreenshot() ile kırpılmış X şablonları ve otomatik X dedektörü tarar!
 * 3) Oyun içinde (Blobs): Kırpılmış Çark/Ücretsiz şablonu varsa ekranda görünce tıklar; yoksa kalibre noktalara basar.
 * 4) Canlı teşhis günlüğüyle (recentLogs) her adımı şeffaf gösterir.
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
    private lateinit var rewardController: RewardedAdSessionController

    private var launcherPackages: Set<String> = emptySet()

    @Volatile private var lastActiveTargetPackage: String? = null
    @Volatile private var lastTargetSeenAtMs: Long = 0L
    @Volatile private var lastLauncherSeenAtMs: Long = 0L
    @Volatile private var adSessionStartedAtMs: Long = 0L
    @Volatile private var lastClickTime: Long = 0L
    @Volatile private var lastActionAtMs: Long = 0L
    @Volatile private var lastWindowKey: String? = null
    @Volatile private var lastActivityPkg: String = ""
    @Volatile private var lastActivityClassName: String = ""
    @Volatile private var popupDismissAttempts: Int = 0
    @Volatile private var closeNodeRepeatCount: Int = 0
    @Volatile private var backFallbackCount: Int = 0
    @Volatile private var isProcessingTick: Boolean = false

    @Volatile private var loopStep: AutoLoopStep = AutoLoopStep.CLICK_WHEEL
    @Volatile private var nextLoopActionAtMs: Long = 0L
    @Volatile private var freeRetriesWithoutAd: Int = 0
    @Volatile private var lastClaimTapAtMs: Long = 0L
    @Volatile private var lastWheelTapAtMs: Long = 0L
    @Volatile private var lastFreeTapAtMs: Long = 0L
    @Volatile private var spinTapUntilMs: Long = 0L
    @Volatile private var lastSpinTapAtMs: Long = 0L
    @Volatile private var spinTapX: Float = -1f
    @Volatile private var spinTapY: Float = -1f
    @Volatile private var spinCycleCount: Int = 0
    @Volatile private var adCycleCount: Int = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)

        intentDetector = UserIntentDetector()
        antiLoopGuard = AntiLoopGuard()
        profileManager = ContextProfileManager()
        rewardButtonDetector = RewardButtonDetector()
        rewardNetworkDetector = RewardedAdNetworkDetector()
        rewardController = RewardedAdSessionController()

        launcherPackages = resolveHomeLauncherPackages()
        TemplateStorage.ensureLoaded(applicationContext)
        val initialSelected = TargetAppStore.loadSelectedPackages(applicationContext)
        _selectedPackages.value = if (initialSelected.isEmpty()) {
            TargetAppStore.autoSelectBlobsIfInstalled(applicationContext)?.let { autoPkg ->
                pushLog("Blobs otomatik seçildi: $autoPkg")
                setOf(autoPkg)
            } ?: emptySet()
        } else {
            initialSelected
        }
        _autoClickWatchAd.value = TargetAppStore.loadAutoClickWatchAd(applicationContext)
        _autoWheelFreeLoop.value = TargetAppStore.loadAutoWheelFreeLoop(applicationContext)
        _keepScreenOn.value = TargetAppStore.loadKeepScreenOn(applicationContext)
        _autoVisionX.value = TargetAppStore.loadAutoVisionX(applicationContext)
        _tapPoints.value = TargetAppStore.loadTapPoints(applicationContext)
        _skippedCount.value = TargetAppStore.loadSkippedCount(applicationContext)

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
        pushLog(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                "Servis bağlandı · Görsel X + Şablon aktif (Android ${Build.VERSION.RELEASE})"
            } else {
                "Servis bağlandı · Düğüm modu (Android <11 screenshot desteklemez)"
            }
        )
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
                if (selected.isEmpty() || isProcessingTick) continue

                // Foreground uygulamayı her turda yeniden doğrula. Sadece ilk etkileşim
                // anındaki timestamp'e güvenmek, sessiz ekranlarda 5 dakika sonra döngüyü öldürüyordu.
                val foregroundPackage = runCatching {
                    rootInActiveWindow?.let { foregroundRoot ->
                        try {
                            foregroundRoot.packageName?.toString()
                        } finally {
                            recycleSafely(foregroundRoot)
                        }
                    }
                }.getOrNull()
                val targetIsForeground = foregroundPackage != null && foregroundPackage in selected
                if (targetIsForeground) {
                    lastActiveTargetPackage = foregroundPackage
                    lastTargetSeenAtMs = System.currentTimeMillis()
                }

                val hasActiveContext = adSessionStartedAtMs > 0L ||
                    targetIsForeground ||
                    (lastActiveTargetPackage != null &&
                        lastActiveTargetPackage in selected &&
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

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && className.isNotEmpty()) {
            lastActivityPkg = pkg
            lastActivityClassName = className
        }

        val now = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            intentDetector.recordUserTouch()
            return
        }

        if (pkg in launcherPackages && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            lastLauncherSeenAtMs = now
            clearAdSession()
            loopStep = AutoLoopStep.CLICK_WHEEL
            _currentStepLabel.value = "Ana ekranda bekliyor"
            return
        }

        if (pkg.startsWith("com.android.settings") || pkg.startsWith("com.samsung.android.settings")) {
            return
        }

        val selected = _selectedPackages.value
        if (selected.isEmpty()) return

        val isKnownAdClass = isAdActivityOrClass(pkg, className)
        if (pkg in selected && !isKnownAdClass) {
            val newlyEntered = lastActiveTargetPackage != pkg || (now - lastTargetSeenAtMs) > 20_000L
            lastActiveTargetPackage = pkg
            lastTargetSeenAtMs = now

            // KRİTİK DÜZELTME: TYPE_WINDOW_CONTENT_CHANGED sırasında adSessionStartedAtMs'i SIFIRLAMA!
            // Aksi halde oyun içi reklam WebView'i açıkken oturum sürekli sıfırlanıp reklam üstüne tıklıyordu.
            if (newlyEntered && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && adSessionStartedAtMs == 0L) {
                resetLoopToStart(delayMs = INITIAL_ENTER_DELAY_MS)
                pushLog("Oyun açıldı: ${pkg.substringAfterLast('.')}")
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

    private suspend fun inspectInteractiveWindows(selected: Set<String>) {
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

        if (roots.isEmpty()) {
            // Erişilebilirlik ağacı boşken oyun içindeysek (Çark → Ücretsiz) X/geri BASMA!
            // Sadece aktif bir reklam oturumu başladıysa görsel X tara.
            if (adSessionStartedAtMs > 0L &&
                (_autoVisionX.value || TemplateStorage.templatesOf(TemplateKind.CLOSE_X).isNotEmpty())
            ) {
                tryVisionCloseAndTap("Boş ağaç", allowBottomLeftArrow = false)
            }
            return
        }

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

        val (screenW, screenH) = readRealScreenSize()
        val targetToReturn = lastActiveTargetPackage ?: selected.firstOrNull()

        // 1) Play Store / Chrome yönlendirmesini ANINDA kapat ve oyuna dön
        val redirectWindow = roots.firstOrNull { (pkg, _, _) -> isRedirectPopupPackage(pkg) }
        if (redirectWindow != null && (hasGoogleAdBehind || hasSelectedBehind || adSessionStartedAtMs > 0L || (now - lastTargetSeenAtMs) < 90_000L)) {
            loopStep = AutoLoopStep.WATCHING_AD
            _currentStepLabel.value = "Play Store kapatılıyor"
            handleRedirectPopup(redirectWindow.first, redirectWindow.second, redirectWindow.third, targetToReturn)
            return
        }

        // 2) Bilinen reklam penceresi veya DOĞRULANMIŞ tam ekran Google reklam overlay'i
        // (Hedef oyun penceresindeki "Ödül Kaydı" / "Büyük Ödül" / küçük banner ASLA reklam sayılmaz!)
        val adWindow = roots.firstOrNull { (pkg, cls, node) ->
            val effectiveCls = if (pkg == lastActivityPkg && lastActivityClassName.isNotEmpty()) {
                lastActivityClassName
            } else {
                cls
            }
            isAdActivityOrClass(pkg, cls) ||
                isAdActivityOrClass(pkg, effectiveCls) ||
                if (pkg in selected) {
                    rewardNetworkDetector.isConfirmedInAppAdOverlay(node, screenW, screenH)
                } else {
                    rewardNetworkDetector.isFullscreenAdOverlay(node, screenW, screenH)
                }
        }
        if (adWindow != null) {
            loopStep = AutoLoopStep.WATCHING_AD
            _currentStepLabel.value = AutoLoopStep.WATCHING_AD.label
            handleRewardedAdWindow(adWindow.first, adWindow.second, adWindow.third, screenW, screenH, targetToReturn)
            return
        }

        // 3) Oyun penceresi (ama oyun içi WebView reklam açık olabilir!)
        val gameWindow = roots.firstOrNull { it.first in selected } ?: return

        // Yanlışlıkla "Blobs'tan çıkılsın mı?" penceresi açıldıysa "Kal"a bas
        if (tryDismissExitDialog(gameWindow.first, gameWindow.second, gameWindow.third)) {
            return
        }

        // Reklam/çark sonrası "Dokun ve Al" çıktıysa ekrana 1 kez tıkla
        if (tryTapClaimOnce(gameWindow.first, gameWindow.second, gameWindow.third, screenW, screenH, now)) {
            if (adSessionStartedAtMs > 0L) {
                clearAdSession()
                loopStep = AutoLoopStep.COOLDOWN_AFTER_AD
                nextLoopActionAtMs = now + POST_AD_COOLDOWN_MS
            }
            return
        }

        // Reklam yeni başladıysa önce reklam X'i var mı bak (asla sol-üst ← okuna basma)
        if (adSessionStartedAtMs > 0L) {
            val closedInGameAd = tryVisionCloseAndTap("Oyun içi X", allowBottomLeftArrow = false)
            if (closedInGameAd) return
            // 1.8 sn geçtiyse ve artık reklam penceresi yoksa oyuna döndük demektir
            if ((now - lastActionAtMs) > 1_800L && (now - adSessionStartedAtMs) > 2_500L) {
                clearAdSession()
                loopStep = AutoLoopStep.COOLDOWN_AFTER_AD
                nextLoopActionAtMs = now + POST_AD_COOLDOWN_MS
                _currentStepLabel.value = AutoLoopStep.COOLDOWN_AFTER_AD.label
                pushLog("Oyuna dönüldü, ${POST_AD_COOLDOWN_MS / 1000} sn bekleme")
            }
            return
        }

        // 4) Oyun içindeyken GERÇEK Çark → Ücretsiz döngüsü
        if (_autoWheelFreeLoop.value) {
            runGameAutoLoopTick(gameWindow.first, gameWindow.second, gameWindow.third, screenW, screenH, now)
        } else if (_autoClickWatchAd.value) {
            val clicked = tryClickWatchAdNode(gameWindow.first, gameWindow.second, gameWindow.third, selected)
            if (!clicked && (_autoVisionX.value || TemplateStorage.templatesOf(TemplateKind.CLOSE_X).isNotEmpty())) {
                tryVisionCloseAndTap("X tarama", allowBottomLeftArrow = false)
            }
        }
    }

    private suspend fun runGameAutoLoopTick(
        pkg: String,
        windowClass: String,
        root: UiNode,
        screenW: Int,
        screenH: Int,
        now: Long
    ) {
        val pts = _tapPoints.value.clamped()
        val wheelTemplatesExist = TemplateStorage.templatesOf(TemplateKind.WHEEL).isNotEmpty()
        val freeTemplatesExist = TemplateStorage.templatesOf(TemplateKind.FREE).isNotEmpty()
        val hasGameTemplates = wheelTemplatesExist || freeTemplatesExist
        val canScanCloseX = _autoVisionX.value ||
            TemplateStorage.templatesOf(TemplateKind.CLOSE_X).isNotEmpty()

        var freeMatch: com.example.service.ScreenShotMatch? = null
        var wheelMatch: com.example.service.ScreenShotMatch? = null
        var closeTapped = false

        // TEK KARE / TEK TUR: X, Ücretsiz ve Çark aynı ekran karesinden değerlendirilir.
        // WAIT_AD_START durumunda X önce aranır; buton görseli reklamın arkasında kalsa bile
        // X taramasını engelleyemez.
        val frame = VisionCloseHelper.captureFrameWithRealSize(this, mainExecutor)
        if (frame != null) {
            val (bmp, rw, rh) = frame
            try {
                if (loopStep == AutoLoopStep.WAIT_AD_START && canScanCloseX) {
                    closeTapped = tryVisionCloseWithBitmap(
                        bmp = bmp,
                        rw = rw,
                        rh = rh,
                        contextLabel = "Döngü reklam X",
                        allowBottomLeftArrow = false,
                        searchCenterPopupX = false,
                        now = now
                    )
                }

                if (!closeTapped) {
                    if (freeTemplatesExist) {
                        freeMatch = VisionCloseHelper.findTemplateMatch(
                            bmp, TemplateKind.FREE, threshold = 0.58f,
                            realScreenW = rw, realScreenH = rh
                        )
                    }
                    if (wheelTemplatesExist) {
                        wheelMatch = VisionCloseHelper.findTemplateMatch(
                            bmp, TemplateKind.WHEEL, threshold = 0.58f,
                            realScreenW = rw, realScreenH = rh
                        )
                    }
                }

                // Butonlardan hiçbiri görünmüyorsa reklam X'i her turda kontrol edilir.
                if (!closeTapped && freeMatch == null && wheelMatch == null && canScanCloseX) {
                    closeTapped = tryVisionCloseWithBitmap(
                        bmp = bmp,
                        rw = rw,
                        rh = rh,
                        contextLabel = "Döngü reklam X",
                        allowBottomLeftArrow = false,
                        searchCenterPopupX = false,
                        now = now
                    )
                }
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }

        if (closeTapped) {
            if (adSessionStartedAtMs == 0L) _adCycleCount.value = _adCycleCount.value + 1
            adSessionStartedAtMs = now
            freeRetriesWithoutAd = 0
            loopStep = AutoLoopStep.WAIT_AD_START
            nextLoopActionAtMs = now + WAIT_AD_START_MS
            _currentStepLabel.value = "Reklam X tıklandı · tekrar taranıyor"
            return
        }

        // ÇARK aşamasında iki şablon da görünüyorsa ÇARK daima önceliklidir.
        // Eski akış Ücretsiz'i koşulsuz öne alıp Çark düğmesini aç bırakıyordu.
        if (loopStep == AutoLoopStep.CLICK_WHEEL && wheelMatch != null) {
            freeMatch = null
        }

        // EKRAN DURUMU HER ZAMAN ÖNCELİKLİ: Ücretsiz aşamasında önce Ücretsiz.
        if (freeMatch != null && loopStep != AutoLoopStep.CLICK_WHEEL) {
            spinTapUntilMs = 0L
            lastSpinTapAtMs = 0L
            if (now - lastFreeTapAtMs < LOOP_BUTTON_RETRY_MS) {
                loopStep = AutoLoopStep.WAIT_AD_START
                nextLoopActionAtMs = lastFreeTapAtMs + LOOP_BUTTON_RETRY_MS
                _currentStepLabel.value = "Ücretsiz tıklaması doğrulanıyor"
                return
            }

            val ok = dispatchGestureAndAwait(freeMatch!!.tapX, freeMatch!!.tapY)
            if (ok) {
                lastFreeTapAtMs = now
                _freeTapCount.value = _freeTapCount.value + 1
                loopStep = AutoLoopStep.WAIT_AD_START
                nextLoopActionAtMs = now + WAIT_AD_START_MS
                _currentStepLabel.value = "Ücretsiz tıklandı · reklam/X bekleniyor"
                pushLog("Ücretsiz şablonu %${(freeMatch!!.score * 100).roundToInt()} → tıklama gönderildi")
            } else {
                nextLoopActionAtMs = now + LOOP_RETRY_DELAY_MS
                _currentStepLabel.value = "Ücretsiz tıklaması yeniden denenecek"
            }
            return
        }

        // Animasyon penceresinde çarkın merkezine tekrar dokunma.
        // Her watcher turunda yeni kare alınır; Ücretsiz görünürse üstteki dal işler.
        // Süre dolduğunda çark hâlâ görünüyorsa kontrollü yeniden deneme yapılır.
        if (spinTapUntilMs > now) {
            _currentStepLabel.value = "Çark animasyonu izleniyor · Ücretsiz bekleniyor"
            return
        }

        // Çark görseli ekrandaysa, aynı buton hâlâ görünüyorsa tekrar dene.
        // Böylece dispatchGesture true dönse bile oyun tıklamayı almadıysa akış kilitlenmez.
        if (wheelMatch != null) {
            if (now - lastWheelTapAtMs < LOOP_BUTTON_RETRY_MS) {
                loopStep = AutoLoopStep.CLICK_WHEEL
                nextLoopActionAtMs = lastWheelTapAtMs + LOOP_BUTTON_RETRY_MS
                _currentStepLabel.value = "Çark tıklaması doğrulanıyor"
                return
            }

            val ok = dispatchGestureAndAwait(wheelMatch!!.tapX, wheelMatch!!.tapY)
            if (ok) {
                lastWheelTapAtMs = now
                spinTapX = wheelMatch!!.tapX
                spinTapY = wheelMatch!!.tapY
                spinTapUntilMs = now + SPIN_TAP_WINDOW_MS
                lastSpinTapAtMs = 0L
                _wheelTapCount.value = _wheelTapCount.value + 1
                _spinCycleCount.value = _spinCycleCount.value + 1
                loopStep = AutoLoopStep.CLICK_FREE
                nextLoopActionAtMs = now + AFTER_WHEEL_DELAY_MS
                _currentStepLabel.value = "Çark tıklandı · Ücretsiz aranıyor"
                pushLog("Çark şablonu %${(wheelMatch!!.score * 100).roundToInt()} → tıklama gönderildi")
            } else {
                nextLoopActionAtMs = now + LOOP_RETRY_DELAY_MS
                _currentStepLabel.value = "Çark tıklaması yeniden denenecek"
            }
            return
        }

        // Erişilebilirlik ağacındaki Ücretsiz / Watch Ad kontrolünü tek sefer değil,
        // her uygun turda dene. Görsel şablon eşleşmemesi bu yolu kapatmamalı.
        val freeNodeRetryReady = lastFreeTapAtMs == 0L ||
            now - lastFreeTapAtMs >= LOOP_BUTTON_RETRY_MS
        if (_autoClickWatchAd.value && freeNodeRetryReady &&
            (loopStep == AutoLoopStep.CLICK_FREE || loopStep == AutoLoopStep.WAIT_AD_START)
        ) {
            if (tryClickWatchAdNode(pkg, windowClass, root, setOf(pkg))) {
                lastFreeTapAtMs = now
                _freeTapCount.value = _freeTapCount.value + 1
                loopStep = AutoLoopStep.WAIT_AD_START
                nextLoopActionAtMs = now + WAIT_AD_START_MS
                _currentStepLabel.value = "Ücretsiz düğümü tıklandı · reklam/X bekleniyor"
                pushLog("Erişilebilirlik Ücretsiz/Watch Ad düğmesine tıklama gönderildi")
                return
            }
        }

        // Şablon bulunamadığında koordinat yedeğini devre dışı bırakma.
        // Oyun UI'si Canvas/SurfaceView ise erişilebilirlik ağacı boş olabilir;
        // bu durumda kayıtlı kalibre noktaları gerçek dokunma yoludur.
        // Kullanıcı şablonları bilerek silmişse kalibre edilmiş koordinat yedeği.
        // Bu mod da sınırsız döngüdür; her tıklamadan sonra ekranın değişmesi beklenir.
        if (now < nextLoopActionAtMs) return
        when (loopStep) {
            AutoLoopStep.CLICK_WHEEL -> {
                val tx = screenW * pts.wheelXRatio
                val ty = screenH * pts.wheelYRatio
                if (dispatchGestureAndAwait(tx, ty)) {
                    lastWheelTapAtMs = now
                    spinTapX = tx
                    spinTapY = ty
                    spinTapUntilMs = now + SPIN_TAP_WINDOW_MS
                    lastSpinTapAtMs = 0L
                    _wheelTapCount.value = _wheelTapCount.value + 1
                    _spinCycleCount.value = _spinCycleCount.value + 1
                    loopStep = AutoLoopStep.CLICK_FREE
                    nextLoopActionAtMs = now + AFTER_WHEEL_DELAY_MS
                    pushLog("Kalibre Çark koordinatı → (${tx.toInt()}, ${ty.toInt()})")
                } else nextLoopActionAtMs = now + LOOP_RETRY_DELAY_MS
            }
            AutoLoopStep.CLICK_FREE -> {
                val tx = screenW * pts.freeXRatio
                val ty = screenH * pts.freeYRatio
                if (dispatchGestureAndAwait(tx, ty)) {
                    lastFreeTapAtMs = now
                    _freeTapCount.value = _freeTapCount.value + 1
                    loopStep = AutoLoopStep.WAIT_AD_START
                    nextLoopActionAtMs = now + WAIT_AD_START_MS
                    pushLog("Kalibre Ücretsiz koordinatı → (${tx.toInt()}, ${ty.toInt()})")
                } else nextLoopActionAtMs = now + LOOP_RETRY_DELAY_MS
            }
            AutoLoopStep.WAIT_AD_START -> {
                // Reklam başlamadıysa aynı ödül düğmesini yeniden dene; çarka dönüp
                // ücretsiz akışını atlama.
                loopStep = AutoLoopStep.CLICK_FREE
                nextLoopActionAtMs = now + LOOP_RETRY_DELAY_MS
                _currentStepLabel.value = "Reklam başlamadı · Ücretsiz yeniden denenecek"
                pushLog("Reklam açılmadı; Ücretsiz aşamasına geri dönülüyor")
            }
            AutoLoopStep.COOLDOWN_AFTER_AD, AutoLoopStep.WATCHING_AD -> {
                loopStep = AutoLoopStep.CLICK_WHEEL
                nextLoopActionAtMs = now + LOOP_RETRY_DELAY_MS
            }
        }
    }

    private suspend fun handleRedirectPopup(
        pkg: String,
        windowClass: String,
        node: UiNode,
        targetPkg: String?
    ) {
        val now = System.currentTimeMillis()
        if (now - lastActionAtMs < REDIRECT_COOLDOWN_MS) return
        val windowKey = "$pkg::$windowClass"

        // 1) İlk denemede Play Store X düğümünü dene; ikinci denemeden itibaren görsel Popup-X'i öncele!
        if (popupDismissAttempts == 0) {
            val closeX = rewardController.findPopupCloseNode(node, node.bounds)
            if (closeX != null) {
                val clicked = clickNodeReliably(closeX, pkg, windowKey, forceGesture = false)
                if (clicked) {
                    popupDismissAttempts++
                    lastActionAtMs = now
                    recordSkippedSuccess("Play Store X")
                    pushLog("Play Store X tıklandı (${closeX.id.substringAfterLast('/')})")
                    return
                }
            }
        }

        // 2) Gerçek ekran görüntüsü → Kırpılmış X veya Play Store orta-kart sağ üst X (sol-üst ok yok!)
        if (_autoVisionX.value || TemplateStorage.templatesOf(TemplateKind.CLOSE_X).isNotEmpty()) {
            val visionHit = tryVisionCloseAndTap(
                contextLabel = "Play Store görsel",
                allowBottomLeftArrow = false,
                searchCenterPopupX = true
            )
            if (visionHit) {
                popupDismissAttempts++
                lastActionAtMs = now
                return
            }
        }

        // 3) Geri tuşu (Play Store mini penceresi kapanana kadar en fazla 4 deneme)
        if (popupDismissAttempts < 4) {
            popupDismissAttempts++
            lastActionAtMs = now
            val backed = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }.getOrDefault(false)
            if (backed) {
                pushLog("Play Store → GLOBAL_ACTION_BACK ($popupDismissAttempts/4)")
                _lastStatus.value = "Play Store kapatılıyor (Geri)…"
                return
            }
        }

        // 4) Doğrudan hedef oyuna geri dön
        if (targetPkg != null) {
            lastActionAtMs = now
            popupDismissAttempts = 0
            bringTargetAppToFront(targetPkg)
        }
    }

    private suspend fun handleRewardedAdWindow(
        pkg: String,
        windowClass: String,
        node: UiNode,
        screenW: Int,
        screenH: Int,
        targetPkg: String?
    ) {
        val now = System.currentTimeMillis()
        if (adSessionStartedAtMs == 0L) {
            _adCycleCount.value = _adCycleCount.value + 1
            adSessionStartedAtMs = now
            backFallbackCount = 0
            popupDismissAttempts = 0
            closeNodeRepeatCount = 0
            freeRetriesWithoutAd = 0
            pushLog("Reklam algılandı: ${pkg.substringAfterLast('.')}")
        }
        val windowKey = "$pkg::$windowClass"
        if (now - lastActionAtMs < ACTION_COOLDOWN_MS) return

        // Geri sayım varsa ödül kaybını önlemek için bekle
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

        // 1) Erişilebilirlik düğümünden X / ← / Close / Skip
        val closeNode = rewardController.findPrioritizedCloseOrSkipNode(
            root = node,
            screenWidth = screenW,
            screenHeight = screenH,
            allowCornerIconFallback = true
        )
        if (closeNode != null) {
            val label = closeNode.text ?: closeNode.contentDescription ?: closeNode.id.substringAfterLast('/')
            val forceGesture = closeNodeRepeatCount >= 1
            val clicked = clickNodeReliably(closeNode, pkg, windowKey, forceGesture = forceGesture)
            if (clicked) {
                closeNodeRepeatCount++
                lastActionAtMs = now
                recordSkippedSuccess(label.ifBlank { "X / ←" })
                pushLog("${if (forceGesture) "Jest X" else "Düğüm X"}: $label")
                return
            }
        }

        val isTargetGameWindow = pkg in _selectedPackages.value && !isAdActivityOrClass(pkg, windowClass)

        // 2) Düğüm yoksa / çalışmadıysa: GERÇEK takeScreenshot() → Kırpılmış X → Oto-X (+ AdMob sol-alt ← ok)
        if (_autoVisionX.value || TemplateStorage.templatesOf(TemplateKind.CLOSE_X).isNotEmpty()) {
            val visionHit = tryVisionCloseAndTap("Reklam görsel", allowBottomLeftArrow = !isTargetGameWindow)
            if (visionHit) {
                lastActionAtMs = now
                return
            }
        }

        val elapsedAdMs = now - adSessionStartedAtMs
        // KRİTİK: Hedef oyun penceresindeyken ASLA GLOBAL_ACTION_BACK basma ("Blobs'tan çıkılsın mı?" açılıyor!)
        if (!isTargetGameWindow && elapsedAdMs in 4_000L..120_000L && backFallbackCount < 2) {
            backFallbackCount++
            lastActionAtMs = now
            val backed = runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }.getOrDefault(false)
            if (backed) {
                recordSkippedSuccess("Geri")
                pushLog("X bulunamadı → GLOBAL_ACTION_BACK ($backFallbackCount/2)")
                return
            }
        }

        if (elapsedAdMs >= 8_000L && targetPkg != null && pkg != targetPkg && isRedirectPopupPackage(pkg)) {
            lastActionAtMs = now
            bringTargetAppToFront(targetPkg)
        }
    }

    private suspend fun tryVisionCloseAndTap(
        contextLabel: String,
        allowBottomLeftArrow: Boolean,
        searchCenterPopupX: Boolean = false
    ): Boolean {
        val now = System.currentTimeMillis()
        val minCooldown = if (ScreenCaptureService.isCapturing.value) 550L else VISION_ACTION_COOLDOWN_MS
        if (now - lastActionAtMs < minCooldown) return false
        val frame = VisionCloseHelper.captureFrameWithRealSize(this, mainExecutor) ?: return false
        val (bmp, rw, rh) = frame
        val hit = tryVisionCloseWithBitmap(
            bmp = bmp,
            rw = rw,
            rh = rh,
            contextLabel = contextLabel,
            allowBottomLeftArrow = allowBottomLeftArrow,
            searchCenterPopupX = searchCenterPopupX,
            now = now
        )
        bmp.recycle()
        return hit
    }

    private fun tryVisionCloseWithBitmap(
        bmp: android.graphics.Bitmap,
        rw: Int,
        rh: Int,
        contextLabel: String,
        allowBottomLeftArrow: Boolean,
        searchCenterPopupX: Boolean,
        now: Long
    ): Boolean {
        val minCooldown = if (ScreenCaptureService.isCapturing.value) 500L else ACTION_COOLDOWN_MS
        if (now - lastActionAtMs < minCooldown) return false
        val match = VisionCloseHelper.findCloseMatch(
            fullBitmap = bmp,
            allowAutoX = _autoVisionX.value,
            realScreenW = rw,
            realScreenH = rh,
            allowBottomLeftArrow = allowBottomLeftArrow,
            searchCenterPopupX = searchCenterPopupX
        )
        if (match != null) {
            val tapped = dispatchHumanTap(match.tapX, match.tapY)
            if (tapped) {
                lastActionAtMs = now
                recordSkippedSuccess("${match.label} %${(match.score * 100).roundToInt()}")
                pushLog("$contextLabel → ${match.label} %${(match.score * 100).roundToInt()} (${match.tapX.toInt()}, ${match.tapY.toInt()})")
                return true
            }
        }
        return false
    }

    /**
     * Yanlışlıkla "Blobs'tan çıkılsın mı?" / "Lobiden ayrılacaksınız" penceresi açılırsa
     * "Kal" butonuna basarak oyundan çıkılmasını engeller.
     */
    private fun tryDismissExitDialog(pkg: String, windowClass: String, root: UiNode): Boolean {
        val hasExitTitle = findFirstNode(root) { node ->
            val norm = AdTextPatterns.normalize(listOfNotNull(node.text, node.contentDescription).joinToString(" "))
            norm.contains("cikilsin mi") || norm.contains("lobiden ayrilacaksiniz") || norm.contains("uygulama kapanacak")
        } != null
        if (!hasExitTitle) return false

        val stayBtn = findFirstNode(root) { node ->
            val norm = AdTextPatterns.normalize(listOfNotNull(node.text, node.contentDescription).joinToString(" "))
            norm == "kal" || norm == "stay" || norm == "hayir" || norm == "iptal" || norm == "cancel"
        } ?: return false

        val clicked = clickNodeReliably(stayBtn, pkg, "$pkg::$windowClass", forceGesture = true)
        if (clicked) {
            lastActionAtMs = System.currentTimeMillis()
            pushLog("Çıkış uyarısı → 'Kal' tıklandı")
            _lastStatus.value = "Oyundan çıkış engellendi (Kal)"
        }
        return clicked
    }

    /**
     * "Dokun ve Al" / "Tap to claim" / kaydedilmiş CLAIM şablonu çıktığında ekrana 1 kez tıklar.
     */
    private suspend fun tryTapClaimOnce(
        pkg: String,
        windowClass: String,
        root: UiNode,
        screenW: Int,
        screenH: Int,
        now: Long
    ): Boolean {
        if (now - lastClaimTapAtMs < CLAIM_TAP_COOLDOWN_MS) return false

        // 1) Erişilebilirlik metin düğümünden "Dokun ve Al" yakala
        val claimNode = findClaimTapTarget(root)
        if (claimNode != null) {
            // Metin düğümünün gerçek ekran sınırlarına dokun; ekran merkezine kör tıklama yapma.
            val tapX = if (claimNode.bounds.width > 0) {
                (claimNode.bounds.left + claimNode.bounds.right) / 2f
            } else screenW * 0.5f
            val tapY = if (claimNode.bounds.height > 0) {
                (claimNode.bounds.top + claimNode.bounds.bottom) / 2f
            } else screenH * 0.5f
            val tapped = dispatchGestureAndAwait(tapX, tapY)
            if (tapped) {
                lastClaimTapAtMs = now
                lastActionAtMs = now
                nextLoopActionAtMs = now + 1_600L
                pushLog("Dokun ve Al → hedef (${tapX.toInt()}, ${tapY.toInt()}) tıklama gönderildi")
                _lastStatus.value = "Dokun ve Al → 1 kez tıklandı"
                _currentStepLabel.value = "Ödül alındı (1× dokun)"
                return true
            }
        }

        // 2) Unity/canvas gizli metinler için kullanıcının kırptığı CLAIM şablonu
        if (TemplateStorage.templatesOf(TemplateKind.CLAIM).isNotEmpty()) {
            val frame = VisionCloseHelper.captureFrameWithRealSize(this, mainExecutor)
            if (frame != null) {
                val (bmp, rw, rh) = frame
                val match = try {
                    VisionCloseHelper.findTemplateMatch(
                        fullBitmap = bmp,
                        kind = TemplateKind.CLAIM,
                        threshold = 0.58f,
                        realScreenW = rw,
                        realScreenH = rh
                    )
                } finally {
                    if (!bmp.isRecycled) bmp.recycle()
                }
                if (match != null) {
                    val tapped = dispatchGestureAndAwait(match.tapX, match.tapY)
                    if (tapped) {
                        lastClaimTapAtMs = now
                        lastActionAtMs = now
                        nextLoopActionAtMs = now + 1_600L
                        pushLog("Dokun ve Al şablonu %${(match.score * 100).roundToInt()} → (${match.tapX.toInt()}, ${match.tapY.toInt()}) tıklandı")
                        _lastStatus.value = "Dokun ve Al → 1 kez tıklandı"
                        _currentStepLabel.value = "Ödül alındı (1× dokun)"
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun findFirstNode(root: UiNode, predicate: (UiNode) -> Boolean): UiNode? {
        if (predicate(root)) return root
        for (child in root.children) {
            findFirstNode(child, predicate)?.let { return it }
        }
        return null
    }

    // Canvas/WebView games often expose the prompt as a non-clickable TextView inside a clickable parent.
    private fun findClaimTapTarget(root: UiNode, clickableAncestor: UiNode? = null): UiNode? {
        val activeClickable = if (root.isClickable) root else clickableAncestor
        val combined = listOfNotNull(root.text, root.contentDescription).joinToString(" ")
        if (AdTextPatterns.isClaimTapPrompt(combined)) return activeClickable ?: root
        for (child in root.children) {
            findClaimTapTarget(child, activeClickable)?.let { return it }
        }
        return null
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
            if (clickNodeReliably(match.node, pkg, windowKey, forceGesture = false)) {
                rewardButtonDetector.recordClicked(match.node.id)
                pushLog("Düğüm tıklandı: ${match.matchedLabel}")
                return true
            }
        }
        return false
    }

    private fun clickNodeReliably(
        target: UiNode,
        targetPkg: String,
        windowKey: String,
        forceGesture: Boolean
    ): Boolean {
        val now = System.currentTimeMillis()
        if (!forceGesture && lastWindowKey == windowKey && now - lastClickTime < DEBOUNCE_MS) return false

        var actedByAction = false
        if (!forceGesture) {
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
        }

        var actedByGesture = false
        if ((!actedByAction || forceGesture) && target.bounds.width > 0 && target.bounds.height > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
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

    private fun clearAdSession() {
        adSessionStartedAtMs = 0L
        spinTapUntilMs = 0L
        lastSpinTapAtMs = 0L
        spinTapX = -1f
        spinTapY = -1f
        popupDismissAttempts = 0
        closeNodeRepeatCount = 0
        backFallbackCount = 0
        freeRetriesWithoutAd = 0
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
                clearAdSession()
                pushLog("Oyuna dönüldü: ${targetPkg.substringAfterLast('.')}")
                _lastStatus.value = "Otomatik geri dönüldü: ${targetPkg.substringAfterLast('.')}"
            }
        }
    }

    private fun resetLoopToStart(delayMs: Long) {
        loopStep = AutoLoopStep.CLICK_WHEEL
        spinTapUntilMs = 0L
        lastSpinTapAtMs = 0L
        spinTapX = -1f
        spinTapY = -1f
        freeRetriesWithoutAd = 0
        nextLoopActionAtMs = System.currentTimeMillis() + delayMs
        _currentStepLabel.value = AutoLoopStep.CLICK_WHEEL.label
    }

    private fun collectLiveRootsForPackage(targetPkg: String): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        runCatching {
            for (win in windows.orEmpty()) {
                val r = win.root ?: continue
                if (r.packageName?.toString() == targetPkg) out += r else recycleSafely(r)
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
            val (displayW, displayH) = readRealScreenSize()
            val safeX = x.coerceIn(1f, (displayW - 2).coerceAtLeast(1).toFloat())
            val safeY = y.coerceIn(1f, (displayH - 2).coerceAtLeast(1).toFloat())
            val path = Path().apply { moveTo(safeX, safeY) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 110L)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val accepted = dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription) {
                        // Android gesture completion does not guarantee that the game accepted the tap.
                        _simulationTapCount.value = _simulationTapCount.value + 1
                    }
                    override fun onCancelled(gestureDescription: GestureDescription) {
                        pushLog("Android dokunma hareketini iptal etti · hedef yeniden denenecek")
                    }
                },
                android.os.Handler(android.os.Looper.getMainLooper())
            )
            if (!accepted) pushLog("Android dokunmayı kabul etmedi · tekrar denenecek")
            accepted
        }.getOrElse {
            pushLog("Dokunma hatası: ${it.javaClass.simpleName}")
            false
        }
    }

    /**
     * dispatchGesture() true only means queued. Wait for Android's completion callback
     * before advancing the wheel/free/claim state machine.
     */
    private suspend fun dispatchGestureAndAwait(x: Float, y: Float): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val completed = withTimeoutOrNull(1_800L) {
            suspendCancellableCoroutine { continuation ->
                runCatching {
                    val (displayW, displayH) = readRealScreenSize()
                    val safeX = x.coerceIn(1f, (displayW - 2).coerceAtLeast(1).toFloat())
                    val safeY = y.coerceIn(1f, (displayH - 2).coerceAtLeast(1).toFloat())
                    val path = Path().apply { moveTo(safeX, safeY) }
                    val gesture = GestureDescription.Builder()
                        .addStroke(GestureDescription.StrokeDescription(path, 0L, 110L))
                        .build()
                    val accepted = dispatchGesture(
                        gesture,
                        object : AccessibilityService.GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription) {
                                _simulationTapCount.value = _simulationTapCount.value + 1
                                if (continuation.isActive) continuation.resume(true)
                            }
                            override fun onCancelled(gestureDescription: GestureDescription) {
                                pushLog("Android jesti iptal etti · hedef yeniden taranacak")
                                if (continuation.isActive) continuation.resume(false)
                            }
                        },
                        android.os.Handler(android.os.Looper.getMainLooper())
                    )
                    if (!accepted && continuation.isActive) {
                        pushLog("Android jesti kuyruğa almadı · tekrar denenecek")
                        continuation.resume(false)
                    }
                }.onFailure {
                    pushLog("Jest hatası: ${it.javaClass.simpleName}")
                    if (continuation.isActive) continuation.resume(false)
                }
            }
        }
        if (completed == null) pushLog("Jest zaman aşımı · hedef tekrar doğrulanacak")
        return completed == true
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

        if (sameId && sameBounds) return runCatching { AccessibilityNodeInfo.obtain(root) }.getOrNull()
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

    private fun readRealScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            return bounds.width().coerceAtLeast(320) to bounds.height().coerceAtLeast(320)
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(dm)
        val w = if (dm.widthPixels > 0) dm.widthPixels else resources.displayMetrics.widthPixels
        val h = if (dm.heightPixels > 0) dm.heightPixels else resources.displayMetrics.heightPixels
        return w.coerceAtLeast(320) to h.coerceAtLeast(320)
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
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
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
            _autoWheelFreeLoop.value -> "Aktif · $count oyunda Çark → Ücretsiz → Görsel X hazır."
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
        pushLog("Erişilebilirlik servisi kesintiye uğradı")
    }

    override fun onDestroy() {
        instanceRef = null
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
        private const val VISION_ACTION_COOLDOWN_MS = 1_150L
        private const val REDIRECT_COOLDOWN_MS = 600L
        private const val WATCHER_INTERVAL_MS = 350L
        private const val INITIAL_ENTER_DELAY_MS = 1_000L
        private const val AFTER_WHEEL_DELAY_MS = 450L
        private const val WAIT_AD_START_MS = 2_200L
        private const val LOOP_BUTTON_RETRY_MS = 850L
        private const val LOOP_RETRY_DELAY_MS = 300L
        private const val SPIN_TAP_INTERVAL_MS = 450L
        private const val SPIN_TAP_WINDOW_MS = 6_000L
        private const val POST_AD_COOLDOWN_MS = 3_500L
        private const val CLAIM_TAP_COOLDOWN_MS = 2_800L
        private const val MAX_TREE_DEPTH = 26
        private const val SESSION_GRACE_WINDOW_MS = 5 * 60 * 1000L

        private var instanceRef: WeakReference<AutoAdCloserService>? = null
        private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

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

        private val _autoVisionX = MutableStateFlow(true)
        val autoVisionX: StateFlow<Boolean> = _autoVisionX.asStateFlow()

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

        private val _spinCycleCount = MutableStateFlow(0)
        val spinCycleCount: StateFlow<Int> = _spinCycleCount.asStateFlow()

        private val _adCycleCount = MutableStateFlow(0)
        val adCycleCount: StateFlow<Int> = _adCycleCount.asStateFlow()

        private val _simulationTapCount = MutableStateFlow(0)
        val simulationTapCount: StateFlow<Int> = _simulationTapCount.asStateFlow()

        private val _currentStepLabel = MutableStateFlow("Beklemede")
        val currentStepLabel: StateFlow<String> = _currentStepLabel.asStateFlow()

        private val _lastStatus = MutableStateFlow("Hazır · İzin verin, oyunu seçin ve başlatın.")
        val lastStatus: StateFlow<String> = _lastStatus.asStateFlow()

        private val _recentLogs = MutableStateFlow<List<String>>(emptyList())
        val recentLogs: StateFlow<List<String>> = _recentLogs.asStateFlow()

        fun pushLog(message: String) {
            val line = "${timeFormat.format(Date())} · $message"
            _recentLogs.value = (listOf(line) + _recentLogs.value).take(8)
        }

        fun captureScreenAndOpenCrop(onResult: (Boolean) -> Unit = {}) {
            val svc = instanceRef?.get()
            if (svc == null) {
                pushLog("Ekran yakalanamadı: Erişilebilirlik servisi kapalı")
                onResult(false)
                return
            }
            svc.serviceScope.launch {
                val bmp = VisionCloseHelper.captureBitmap(svc, svc.mainExecutor, force = true)
                if (bmp != null) {
                    TemplateStorage.setPendingCropBitmap(bmp)
                    pushLog("Ekran yakalandı (${bmp.width}×${bmp.height}) → Kırpma açılıyor")
                    val intent = Intent(svc, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    }
                    runCatching { svc.startActivity(intent) }
                    onResult(true)
                } else {
                    pushLog("Ekran yakalanamadı (Android 11+ & canTakeScreenshot gerekli)")
                    onResult(false)
                }
            }
        }

        fun setEngineEnabled(enabled: Boolean) {
            _engineEnabled.value = enabled
            _lastStatus.value = if (enabled) {
                val c = _selectedPackages.value.size
                if (c > 0) "Aktif · $c oyunda oto Çark → Ücretsiz → Görsel X çalışıyor." else "Hazır · Oyun seçin."
            } else {
                "Oto-tıklayıcı duraklatıldı."
            }
        }

        fun setAutoClickWatchAd(enabled: Boolean) { _autoClickWatchAd.value = enabled }
        fun setAutoWheelFreeLoop(enabled: Boolean) { _autoWheelFreeLoop.value = enabled }
        fun setKeepScreenOn(enabled: Boolean) { _keepScreenOn.value = enabled }
        fun setAutoVisionX(enabled: Boolean) { _autoVisionX.value = enabled }
        fun setCalibrating(calibrating: Boolean) { _isCalibrating.value = calibrating }
        fun setTapPoints(points: AutomationTapPoints) { _tapPoints.value = points.clamped() }

        fun setSelectedPackages(packages: Set<String>) {
            _selectedPackages.value = packages.toSet()
            _lastStatus.value = if (!_engineEnabled.value) {
                "Duraklatıldı."
            } else if (packages.isEmpty()) {
                "Önce Home ekranından oyun seçin."
            } else {
                "Aktif · ${packages.size} oyunda oto Çark → Ücretsiz → Görsel X hazır."
            }
        }

        fun resetSkippedCount() {
            _skippedCount.value = 0
            _wheelTapCount.value = 0
            _freeTapCount.value = 0
            _spinCycleCount.value = 0
            _adCycleCount.value = 0
            _simulationTapCount.value = 0
            _recentLogs.value = emptyList()
        }
    }
}