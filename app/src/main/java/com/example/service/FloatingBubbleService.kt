package com.example.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Mobizen tarzı sistem üstünde yüzen kontrol baloncuğu (Galaxy Tab / Taskbar X hatası giderildi!):
 * - FLAG_KEEP_SCREEN_ON ile ekranı HEP AÇIK tutar.
 * - Tek tık: Hızlı menüyü aç/kapat (▶/⏸ Başlat-Durdur, ✂ Ekran Kırp, ✕ Baloncuğu Hemen Kapat!).
 * - Çift tık: Ana uygulamayı aç.
 * - Uzun bas: Doğrudan canlı ekranı yakala & kırpma ekranını aç.
 * - Sürükleyince kenara yapışır; alttaki X'e (gerçek getLocationOnScreen merkezi + 105dp mıknatıs)
 *   bırakınca tüm overlay görünümlerini ANINDA silip kapanır!
 */
class FloatingBubbleService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var bubbleContainer: FrameLayout? = null
    private var bubbleIconBg: GradientDrawable? = null
    private var statusDotBg: GradientDrawable? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var quickMenuView: LinearLayout? = null
    private var quickMenuParams: WindowManager.LayoutParams? = null
    private var quickToggleBtn: TextView? = null
    private var isQuickMenuOpen = false

    private var dismissContainer: FrameLayout? = null
    private var dismissCircle: FrameLayout? = null
    private var dismissCircleBg: GradientDrawable? = null
    private var dismissParams: WindowManager.LayoutParams? = null

    // Hedef konum kalibrasyon overlay'i
    private var wheelPinView: FrameLayout? = null
    private var wheelPinParams: WindowManager.LayoutParams? = null
    private var freePinView: FrameLayout? = null
    private var freePinParams: WindowManager.LayoutParams? = null
    private var calibrateBarView: LinearLayout? = null
    private var calibrateBarParams: WindowManager.LayoutParams? = null

    private var bubbleSizePx = 0
    private var dismissSizePx = 0
    private var pinSizePx = 0
    private var edgeMarginPx = 0
    private var dismissBottomMarginPx = 0
    private var isOverDismissTarget = false
    private var lastTapUpMs = 0L
    private var viewsRemoved = false

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val density = resources.displayMetrics.density
        bubbleSizePx = (58f * density).toInt()
        dismissSizePx = (72f * density).toInt()
        pinSizePx = (54f * density).toInt()
        edgeMarginPx = (12f * density).toInt()
        dismissBottomMarginPx = (64f * density).toInt()

        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
        if (windowManager == null) {
            stopSelf()
            return
        }

        val overlayType = overlayWindowType()

        // 1. Alt ortadaki Mobizen tarzı X kapatma hedefi (Taskbar / NavBar üstünde net görünür)
        dismissCircleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#DD1B2220"))
            setStroke((2.5f * density).toInt(), Color.parseColor("#CCFFFFFF"))
        }
        val dismissIcon = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            gravity = Gravity.CENTER
            contentDescription = getString(R.string.cd_dismiss_bubble)
        }
        dismissCircle = FrameLayout(this).apply {
            background = dismissCircleBg
            addView(dismissIcon, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        dismissContainer = FrameLayout(this).apply {
            alpha = 0f
            visibility = View.GONE
            addView(dismissCircle, FrameLayout.LayoutParams(dismissSizePx, dismissSizePx, Gravity.CENTER))
        }
        val dismissBoxPx = (108f * density).toInt()
        dismissParams = WindowManager.LayoutParams(
            dismissBoxPx,
            dismissBoxPx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dismissBottomMarginPx
        }

        // 2. Tek-tık hızlı menü hapı (▶/⏸ Başlat-Durdur, ✂ Kırp, ✕ Kapat)
        quickMenuView = buildQuickMenu(density)
        quickMenuParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        // 3. Mobizen tarzı yuvarlak yüzen baloncuk (+ FLAG_KEEP_SCREEN_ON!)
        bubbleIconBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#006B58"))
            setStroke((2.5f * density).toInt(), Color.parseColor("#7BF8DA"))
        }
        val iconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            background = bubbleIconBg
            scaleType = ImageView.ScaleType.CENTER_CROP
            val pad = (8f * density).toInt()
            setPadding(pad, pad, pad, pad)
            contentDescription = getString(R.string.cd_shield_status)
        }
        statusDotBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#4DE0BD"))
            setStroke((1.5f * density).toInt(), Color.parseColor("#070F0D"))
        }
        val dotSizePx = (14f * density).toInt()
        val statusDot = View(this).apply { background = statusDotBg }

        bubbleContainer = FrameLayout(this).apply {
            alpha = 0.94f
            elevation = 12f * density
            addView(iconView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(
                statusDot,
                FrameLayout.LayoutParams(dotSizePx, dotSizePx, Gravity.TOP or Gravity.END).apply {
                    topMargin = (2f * density).toInt()
                    marginEnd = (2f * density).toInt()
                }
            )
        }

        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels

        bubbleParams = WindowManager.LayoutParams(
            bubbleSizePx,
            bubbleSizePx,
            overlayType,
            computeBubbleFlags(AutoAdCloserService.keepScreenOn.value),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            y = (screenH / 2 - bubbleSizePx / 2).coerceAtLeast((80f * density).toInt())
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var longPressed = false
        val touchSlopPx = (10f * density).toInt()
        val handler = Handler(Looper.getMainLooper())
        val longPressRunnable = Runnable {
            if (!moved) {
                longPressed = true
                hideQuickMenu()
                bubbleContainer?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                Toast.makeText(this, "Ekran yakalanıyor… Kırpma açılacak", Toast.LENGTH_SHORT).show()
                AutoAdCloserService.captureScreenAndOpenCrop()
            }
        }

        bubbleContainer?.setOnTouchListener { view, event ->
            val lp = bubbleParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longPressed = false
                    isOverDismissTarget = false
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 550L)
                    view.animate().alpha(1f).scaleX(1.06f).scaleY(1.06f).setDuration(85).start()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx)) {
                        moved = true
                        handler.removeCallbacks(longPressRunnable)
                        hideQuickMenu()
                        showDismissTarget()
                    }
                    if (moved) {
                        val curW = resources.displayMetrics.widthPixels
                        val curH = resources.displayMetrics.heightPixels
                        lp.x = (startX + dx).coerceIn(0, (curW - bubbleSizePx).coerceAtLeast(0))
                        lp.y = (startY + dy).coerceIn(0, (curH - bubbleSizePx + dismissBottomMarginPx).coerceAtLeast(0))
                        // GERÇEK ekran pikseli üzerinden çarpışma kontrolü (Galaxy Tab Taskbar dahil!)
                        val hovering = isFingerOverDismissTarget(event.rawX, event.rawY, density)
                        if (hovering != isOverDismissTarget) {
                            isOverDismissTarget = hovering
                            updateDismissHoverVisual(hovering, density)
                            if (hovering) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        runCatching { windowManager?.updateViewLayout(view, lp) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    view.animate().alpha(0.94f).scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (longPressed) return@setOnTouchListener true
                    if (moved) {
                        val shouldClose = event.actionMasked == MotionEvent.ACTION_UP &&
                            (isOverDismissTarget || isFingerOverDismissTarget(event.rawX, event.rawY, density))
                        if (shouldClose) {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            closeBubbleImmediately()
                            return@setOnTouchListener true
                        }
                        hideDismissTarget()
                        snapToNearestEdge(view, lp)
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapUpMs < 280L) {
                            lastTapUpMs = 0L
                            hideQuickMenu()
                            openMainApp()
                        } else {
                            lastTapUpMs = now
                            if (isQuickMenuOpen) hideQuickMenu() else showQuickMenuNearBubble(lp, density)
                        }
                    }
                    true
                }

                else -> false
            }
        }

        serviceScope.launch {
            combine(
                AutoAdCloserService.engineEnabled,
                AutoAdCloserService.keepScreenOn
            ) { enabled, keepOn -> enabled to keepOn }.collect { (enabled, keepOn) ->
                applyBubbleVisualState(enabled)
                val lp = bubbleParams ?: return@collect
                val view = bubbleContainer ?: return@collect
                val nextFlags = computeBubbleFlags(keepOn)
                if (lp.flags != nextFlags) {
                    lp.flags = nextFlags
                    runCatching { windowManager?.updateViewLayout(view, lp) }
                }
            }
        }

        runCatching {
            dismissContainer?.let { windowManager?.addView(it, dismissParams) }
            bubbleContainer?.let { windowManager?.addView(it, bubbleParams) }
            _isRunning.value = true
        }.onFailure {
            stopSelf()
        }
    }

    private fun buildQuickMenu(density: Float): LinearLayout {
        val bg = GradientDrawable().apply {
            cornerRadius = 26f * density
            setColor(Color.parseColor("#EE081714"))
            setStroke((1.5f * density).toInt(), Color.parseColor("#4DE0BD"))
        }

        fun makeActionChip(label: String, textColorHex: String, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(Color.parseColor(textColorHex))
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                minimumWidth = (44f * density).toInt()
                minimumHeight = (44f * density).toInt()
                val padH = (12f * density).toInt()
                setPadding(padH, (8f * density).toInt(), padH, (8f * density).toInt())
                setOnClickListener { onClick() }
            }
        }

        val toggleBtn = makeActionChip(
            label = if (AutoAdCloserService.engineEnabled.value) "⏸ Durdur" else "▶ Başlat",
            textColorHex = "#4DE0BD"
        ) {
            val nextEnabled = !AutoAdCloserService.engineEnabled.value
            AutoAdCloserService.setEngineEnabled(nextEnabled)
            Toast.makeText(
                this,
                if (nextEnabled) getString(R.string.bubble_resumed_toast) else getString(R.string.bubble_paused_toast),
                Toast.LENGTH_SHORT
            ).show()
            hideQuickMenu()
        }
        quickToggleBtn = toggleBtn

        val cropBtn = makeActionChip("✂ Kırp", "#FFFFFF") {
            hideQuickMenu()
            Toast.makeText(this, "Ekran yakalanıyor…", Toast.LENGTH_SHORT).show()
            AutoAdCloserService.captureScreenAndOpenCrop()
        }

        val closeBtn = makeActionChip("✕", "#FF6B6B") {
            closeBubbleImmediately()
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            elevation = 14f * density
            setPadding((6f * density).toInt(), (4f * density).toInt(), (6f * density).toInt(), (4f * density).toInt())
            addView(toggleBtn)
            addView(cropBtn)
            addView(closeBtn)
        }
    }

    private fun showQuickMenuNearBubble(lp: WindowManager.LayoutParams, density: Float) {
        val menu = quickMenuView ?: return
        val mLp = quickMenuParams ?: return
        quickToggleBtn?.text = if (AutoAdCloserService.engineEnabled.value) "⏸ Durdur" else "▶ Başlat"
        val screenW = resources.displayMetrics.widthPixels
        val estW = (210f * density).toInt()
        mLp.x = if (lp.x + bubbleSizePx / 2 > screenW / 2) {
            (lp.x - estW - (8f * density).toInt()).coerceAtLeast(edgeMarginPx)
        } else {
            (lp.x + bubbleSizePx + (8f * density).toInt()).coerceAtMost((screenW - estW - edgeMarginPx).coerceAtLeast(edgeMarginPx))
        }
        mLp.y = lp.y.coerceAtLeast((16f * density).toInt())
        if (!isQuickMenuOpen) {
            runCatching { windowManager?.addView(menu, mLp) }
            isQuickMenuOpen = true
        } else {
            runCatching { windowManager?.updateViewLayout(menu, mLp) }
        }
    }

    private fun hideQuickMenu() {
        if (isQuickMenuOpen) {
            runCatching { quickMenuView?.let { windowManager?.removeViewImmediate(it) } }
            isQuickMenuOpen = false
        }
    }

    /**
     * Baloncuğu beklemeden ANINDA ekrandan siler ve servisi kapatır.
     */
    private fun closeBubbleImmediately() {
        Toast.makeText(this, getString(R.string.bubble_closed_toast), Toast.LENGTH_SHORT).show()
        removeAllOverlayViewsNow()
        _isRunning.value = false
        stopSelf()
    }

    private fun removeAllOverlayViewsNow() {
        if (viewsRemoved) return
        viewsRemoved = true
        hideQuickMenu()
        hideCalibrationOverlay()
        runCatching { dismissContainer?.let { windowManager?.removeViewImmediate(it) } }
        runCatching { bubbleContainer?.let { windowManager?.removeViewImmediate(it) } }
        dismissContainer = null
        bubbleContainer = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START_CALIBRATION) {
            hideQuickMenu()
            showCalibrationOverlay()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showCalibrationOverlay() {
        hideCalibrationOverlay()
        AutoAdCloserService.setCalibrating(true)

        val density = resources.displayMetrics.density
        val curW = resources.displayMetrics.widthPixels.coerceAtLeast(320)
        val curH = resources.displayMetrics.heightPixels.coerceAtLeast(320)
        val saved = TargetAppStore.loadTapPoints(this)
        val overlayType = overlayWindowType()

        fun createPin(label: String, colorHex: String, xRatio: Float, yRatio: Float): Pair<FrameLayout, WindowManager.LayoutParams> {
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor(colorHex))
                setStroke((3f * density).toInt(), Color.WHITE)
            }
            val tv = TextView(this).apply {
                text = label
                setTextColor(Color.WHITE)
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                gravity = Gravity.CENTER
            }
            val frame = FrameLayout(this).apply {
                background = bg
                elevation = 14f * density
                addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            val lp = WindowManager.LayoutParams(
                pinSizePx,
                pinSizePx,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (curW * xRatio - pinSizePx / 2f).toInt().coerceIn(0, (curW - pinSizePx).coerceAtLeast(0))
                y = (curH * yRatio - pinSizePx / 2f).toInt().coerceIn(0, (curH - pinSizePx).coerceAtLeast(0))
            }

            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
            frame.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = ev.rawX; ty = ev.rawY; true }
                    MotionEvent.ACTION_MOVE -> {
                        val w = resources.displayMetrics.widthPixels
                        val h = resources.displayMetrics.heightPixels
                        lp.x = (sx + (ev.rawX - tx).toInt()).coerceIn(0, (w - pinSizePx).coerceAtLeast(0))
                        lp.y = (sy + (ev.rawY - ty).toInt()).coerceIn(0, (h - pinSizePx).coerceAtLeast(0))
                        runCatching { windowManager?.updateViewLayout(v, lp) }
                        true
                    }
                    else -> true
                }
            }
            return frame to lp
        }

        val (wPin, wLp) = createPin("1\nÇark", "#CCFF8F00", saved.wheelXRatio, saved.wheelYRatio)
        val (fPin, fLp) = createPin("2\nÜcretsiz", "#CC00A67E", saved.freeXRatio, saved.freeYRatio)
        wheelPinView = wPin; wheelPinParams = wLp
        freePinView = fPin; freePinParams = fLp

        val barBg = GradientDrawable().apply {
            cornerRadius = 24f * density
            setColor(Color.parseColor("#E6071814"))
            setStroke((1.5f * density).toInt(), Color.parseColor("#4DE0BD"))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = barBg
            setPadding((14f * density).toInt(), (8f * density).toInt(), (14f * density).toInt(), (8f * density).toInt())

            val saveBtn = Button(this@FloatingBubbleService).apply {
                text = "Kaydet"
                setTextColor(Color.parseColor("#042822"))
                setBackgroundColor(Color.parseColor("#4DE0BD"))
                setOnClickListener {
                    val w = resources.displayMetrics.widthPixels.coerceAtLeast(1).toFloat()
                    val h = resources.displayMetrics.heightPixels.coerceAtLeast(1).toFloat()
                    val updated = AutomationTapPoints(
                        wheelXRatio = (wLp.x + pinSizePx / 2f) / w,
                        wheelYRatio = (wLp.y + pinSizePx / 2f) / h,
                        freeXRatio = (fLp.x + pinSizePx / 2f) / w,
                        freeYRatio = (fLp.y + pinSizePx / 2f) / h
                    ).clamped()
                    TargetAppStore.saveTapPoints(this@FloatingBubbleService, updated)
                    AutoAdCloserService.setTapPoints(updated)
                    hideCalibrationOverlay()
                    Toast.makeText(this@FloatingBubbleService, "Hedef noktalar kaydedildi!", Toast.LENGTH_SHORT).show()
                }
            }
            val cancelBtn = Button(this@FloatingBubbleService).apply {
                text = "İptal"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener { hideCalibrationOverlay() }
            }
            addView(saveBtn)
            addView(cancelBtn)
        }
        val barLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (28f * density).toInt()
        }
        calibrateBarView = bar; calibrateBarParams = barLp

        runCatching {
            windowManager?.addView(wPin, wLp)
            windowManager?.addView(fPin, fLp)
            windowManager?.addView(bar, barLp)
        }
    }

    private fun hideCalibrationOverlay() {
        runCatching { wheelPinView?.let { windowManager?.removeViewImmediate(it) } }
        runCatching { freePinView?.let { windowManager?.removeViewImmediate(it) } }
        runCatching { calibrateBarView?.let { windowManager?.removeViewImmediate(it) } }
        wheelPinView = null; wheelPinParams = null
        freePinView = null; freePinParams = null
        calibrateBarView = null; calibrateBarParams = null
        AutoAdCloserService.setCalibrating(false)
    }

    private fun computeBubbleFlags(keepScreenOn: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (keepScreenOn) flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        return flags
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hideQuickMenu()
        val view = bubbleContainer ?: return
        val lp = bubbleParams ?: return
        val curW = resources.displayMetrics.widthPixels
        val curH = resources.displayMetrics.heightPixels
        lp.y = lp.y.coerceIn(0, (curH - bubbleSizePx).coerceAtLeast(0))
        lp.x = if (lp.x + bubbleSizePx / 2 < curW / 2) edgeMarginPx else (curW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        runCatching { windowManager?.updateViewLayout(view, lp) }
    }

    private fun showDismissTarget() {
        val target = dismissContainer ?: return
        target.visibility = View.VISIBLE
        target.scaleX = 0.78f
        target.scaleY = 0.78f
        target.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120).start()
    }

    private fun hideDismissTarget() {
        val target = dismissContainer ?: return
        target.animate()
            .alpha(0f)
            .scaleX(0.75f)
            .scaleY(0.75f)
            .setDuration(110)
            .withEndAction { target.visibility = View.GONE }
            .start()
        isOverDismissTarget = false
    }

    private fun updateDismissHoverVisual(hovering: Boolean, density: Float) {
        val circle = dismissCircle ?: return
        val bg = dismissCircleBg ?: return
        if (hovering) {
            bg.setColor(Color.parseColor("#E5D32F2F"))
            bg.setStroke((3.5f * density).toInt(), Color.WHITE)
            circle.animate().scaleX(1.26f).scaleY(1.26f).setDuration(90).start()
        } else {
            bg.setColor(Color.parseColor("#DD1B2220"))
            bg.setStroke((2.5f * density).toInt(), Color.parseColor("#CCFFFFFF"))
            circle.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
        }
    }

    /**
     * Galaxy Tab / Taskbar / NavBar / Yatay ekranlarda sıfır kayma ile gerçek X hedef çarpışma testi.
     */
    private fun isFingerOverDismissTarget(rawX: Float, rawY: Float, density: Float): Boolean {
        val circle = dismissCircle ?: return false
        if (dismissContainer?.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        circle.getLocationOnScreen(loc)
        val cx = loc[0] + circle.width / 2f
        val cy = loc[1] + circle.height / 2f
        val magnetRadius = 104f * density
        return hypot(rawX - cx, rawY - cy) <= magnetRadius
    }

    private fun snapToNearestEdge(view: View, lp: WindowManager.LayoutParams) {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        lp.x = if (lp.x + bubbleSizePx / 2 < screenW / 2) edgeMarginPx else (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        lp.y = lp.y.coerceIn(0, (screenH - bubbleSizePx).coerceAtLeast(0))
        runCatching { windowManager?.updateViewLayout(view, lp) }
    }

    private fun applyBubbleVisualState(enabled: Boolean) {
        val density = resources.displayMetrics.density
        if (enabled) {
            bubbleIconBg?.setColor(Color.parseColor("#006B58"))
            bubbleIconBg?.setStroke((2.5f * density).toInt(), Color.parseColor("#7BF8DA"))
            statusDotBg?.setColor(Color.parseColor("#4DE0BD"))
        } else {
            bubbleIconBg?.setColor(Color.parseColor("#354741"))
            bubbleIconBg?.setStroke((2.5f * density).toInt(), Color.parseColor("#9BAEA7"))
            statusDotBg?.setColor(Color.parseColor("#FFB779"))
        }
        quickToggleBtn?.text = if (enabled) "⏸ Durdur" else "▶ Başlat"
    }

    private fun openMainApp() {
        runCatching {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(intent)
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        removeAllOverlayViewsNow()
        _isRunning.value = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_CALIBRATION = "com.example.action.START_CALIBRATION"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
