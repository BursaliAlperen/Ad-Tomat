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
import android.os.IBinder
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
 * Mobizen tarzı sistem üstünde yüzen kontrol baloncuğu:
 * - FLAG_KEEP_SCREEN_ON ile otomasyon süresince ekranı HEP AÇIK tutar!
 * - Tek tık: Oto-tıklayıcıyı başlat / duraklat
 * - Çift tık: Ana uygulamayı aç
 * - Sürükleyince kenara yapışır, alttaki X hedefine bırakınca kapanır
 * - ACTION_START_CALIBRATION ile oyun üstünde sürüklenebilir "1 Çark" ve "2 Ücretsiz" hedef pinleri açar
 */
class FloatingBubbleService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var bubbleContainer: FrameLayout? = null
    private var bubbleIconBg: GradientDrawable? = null
    private var statusDotBg: GradientDrawable? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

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
        dismissSizePx = (66f * density).toInt()
        pinSizePx = (54f * density).toInt()
        edgeMarginPx = (12f * density).toInt()
        dismissBottomMarginPx = (44f * density).toInt()

        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
        if (windowManager == null) {
            stopSelf()
            return
        }

        val overlayType = overlayWindowType()

        // 1. Alt ortadaki Mobizen tarzı X kapatma hedefi
        dismissCircleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#CC1F2422"))
            setStroke((2f * density).toInt(), Color.parseColor("#B3FFFFFF"))
        }
        val dismissIcon = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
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
        val dismissBoxPx = (96f * density).toInt()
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

        // 2. Mobizen tarzı yuvarlak yüzen baloncuk (+ FLAG_KEEP_SCREEN_ON!)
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
            alpha = 0.92f
            elevation = 10f * density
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

        val initialFlags = computeBubbleFlags(AutoAdCloserService.keepScreenOn.value)
        bubbleParams = WindowManager.LayoutParams(
            bubbleSizePx,
            bubbleSizePx,
            overlayType,
            initialFlags,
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
        val touchSlopPx = (10f * density).toInt()

        bubbleContainer?.setOnTouchListener { view, event ->
            val lp = bubbleParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    isOverDismissTarget = false
                    view.animate().alpha(1f).scaleX(1.06f).scaleY(1.06f).setDuration(90).start()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!moved && (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx)) {
                        moved = true
                        showDismissTarget()
                    }
                    if (moved) {
                        val curW = resources.displayMetrics.widthPixels
                        val curH = resources.displayMetrics.heightPixels
                        lp.x = (startX + dx).coerceIn(0, (curW - bubbleSizePx).coerceAtLeast(0))
                        lp.y = (startY + dy).coerceIn(0, (curH - bubbleSizePx).coerceAtLeast(0))
                        val hovering = isInsideDismissZone(lp.x, lp.y, curW, curH, density)
                        if (hovering != isOverDismissTarget) {
                            isOverDismissTarget = hovering
                            updateDismissHoverVisual(hovering, density)
                            if (hovering) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        if (hovering) {
                            lp.x = curW / 2 - bubbleSizePx / 2
                            lp.y = curH - dismissBottomMarginPx - (dismissBoxPx / 2) - (bubbleSizePx / 2)
                        }
                        runCatching { windowManager?.updateViewLayout(view, lp) }
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().alpha(0.92f).scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (moved) {
                        hideDismissTarget()
                        if (isOverDismissTarget && event.actionMasked == MotionEvent.ACTION_UP) {
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            Toast.makeText(this, getString(R.string.bubble_closed_toast), Toast.LENGTH_SHORT).show()
                            stopSelf()
                            return@setOnTouchListener true
                        }
                        snapToNearestEdge(view, lp)
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapUpMs < 320L) {
                            lastTapUpMs = 0L
                            openMainApp()
                        } else {
                            lastTapUpMs = now
                            val nextEnabled = !AutoAdCloserService.engineEnabled.value
                            AutoAdCloserService.setEngineEnabled(nextEnabled)
                            Toast.makeText(
                                this,
                                if (nextEnabled) getString(R.string.bubble_resumed_toast) else getString(R.string.bubble_paused_toast),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    true
                }

                else -> false
            }
        }

        // Canlı motor + FLAG_KEEP_SCREEN_ON senkronizasyonu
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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_START_CALIBRATION) {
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

            var sx = 0
            var sy = 0
            var tx = 0f
            var ty = 0f
            frame.setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = lp.x; sy = lp.y; tx = ev.rawX; ty = ev.rawY; true
                    }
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
        runCatching { wheelPinView?.let { windowManager?.removeView(it) } }
        runCatching { freePinView?.let { windowManager?.removeView(it) } }
        runCatching { calibrateBarView?.let { windowManager?.removeView(it) } }
        wheelPinView = null; wheelPinParams = null
        freePinView = null; freePinParams = null
        calibrateBarView = null; calibrateBarParams = null
        AutoAdCloserService.setCalibrating(false)
    }

    private fun computeBubbleFlags(keepScreenOn: Boolean): Int {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (keepScreenOn) {
            flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        }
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
        val view = bubbleContainer ?: return
        val lp = bubbleParams ?: return
        val curW = resources.displayMetrics.widthPixels
        val curH = resources.displayMetrics.heightPixels
        lp.y = lp.y.coerceIn(0, (curH - bubbleSizePx).coerceAtLeast(0))
        lp.x = if (lp.x + bubbleSizePx / 2 < curW / 2) {
            edgeMarginPx
        } else {
            (curW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        }
        runCatching { windowManager?.updateViewLayout(view, lp) }
    }

    private fun showDismissTarget() {
        val target = dismissContainer ?: return
        target.visibility = View.VISIBLE
        target.scaleX = 0.72f
        target.scaleY = 0.72f
        target.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140).start()
    }

    private fun hideDismissTarget() {
        val target = dismissContainer ?: return
        target.animate()
            .alpha(0f)
            .scaleX(0.75f)
            .scaleY(0.75f)
            .setDuration(120)
            .withEndAction { target.visibility = View.GONE }
            .start()
        isOverDismissTarget = false
    }

    private fun updateDismissHoverVisual(hovering: Boolean, density: Float) {
        val circle = dismissCircle ?: return
        val bg = dismissCircleBg ?: return
        if (hovering) {
            bg.setColor(Color.parseColor("#E5D32F2F"))
            bg.setStroke((3f * density).toInt(), Color.WHITE)
            circle.animate().scaleX(1.24f).scaleY(1.24f).setDuration(110).start()
        } else {
            bg.setColor(Color.parseColor("#CC1F2422"))
            bg.setStroke((2f * density).toInt(), Color.parseColor("#B3FFFFFF"))
            circle.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
        }
    }

    private fun isInsideDismissZone(
        bubbleX: Int,
        bubbleY: Int,
        screenW: Int,
        screenH: Int,
        density: Float
    ): Boolean {
        val bubbleCenterX = bubbleX + bubbleSizePx / 2f
        val bubbleCenterY = bubbleY + bubbleSizePx / 2f
        val dismissCenterX = screenW / 2f
        val dismissCenterY = screenH - dismissBottomMarginPx - (48f * density)
        val magnetRadius = 86f * density
        return hypot(bubbleCenterX - dismissCenterX, bubbleCenterY - dismissCenterY) <= magnetRadius
    }

    private fun snapToNearestEdge(view: View, lp: WindowManager.LayoutParams) {
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        lp.x = if (lp.x + bubbleSizePx / 2 < screenW / 2) {
            edgeMarginPx
        } else {
            (screenW - bubbleSizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        }
        lp.y = lp.y.coerceIn(0, (screenH - bubbleSizePx).coerceAtLeast(0))
        runCatching { windowManager?.updateViewLayout(view, lp) }
    }

    private fun applyBubbleVisualState(enabled: Boolean) {
        if (enabled) {
            bubbleIconBg?.setColor(Color.parseColor("#006B58"))
            bubbleIconBg?.setStroke((2.5f * resources.displayMetrics.density).toInt(), Color.parseColor("#7BF8DA"))
            statusDotBg?.setColor(Color.parseColor("#4DE0BD"))
        } else {
            bubbleIconBg?.setColor(Color.parseColor("#354741"))
            bubbleIconBg?.setStroke((2.5f * resources.displayMetrics.density).toInt(), Color.parseColor("#9BAEA7"))
            statusDotBg?.setColor(Color.parseColor("#FFB779"))
        }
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
        hideCalibrationOverlay()
        serviceScope.cancel()
        runCatching { dismissContainer?.let { windowManager?.removeView(it) } }
        runCatching { bubbleContainer?.let { windowManager?.removeView(it) } }
        dismissContainer = null
        bubbleContainer = null
        _isRunning.value = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_CALIBRATION = "com.example.action.START_CALIBRATION"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
