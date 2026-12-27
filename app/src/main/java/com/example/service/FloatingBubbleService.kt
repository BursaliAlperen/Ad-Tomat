package com.example.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Sistem üstünde yüzen (SYSTEM_ALERT_WINDOW) sürüklenebilir, kenara yapışan kontrol baloncuğu servisi.
 * İzin verilmemişse güvenli biçimde kapanır.
 */
class FloatingBubbleService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
        val sizePx = (56 * resources.displayMetrics.density).toInt()

        val iconView = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#006B58"))
                setStroke(4, Color.parseColor("#4DE0BD"))
            }
            alpha = 0.86f
            contentDescription = getString(R.string.cd_shield_status)
            setPadding(16, 16, 16, 16)
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val layoutParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - sizePx - 24
            y = resources.displayMetrics.heightPixels / 2
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        iconView.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    view.alpha = 1f
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    layoutParams.x = startX + dx
                    layoutParams.y = startY + dy
                    windowManager?.updateViewLayout(view, layoutParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.alpha = 0.86f
                    if (!moved) {
                        val nextEnabled = !AutoAdCloserService.engineEnabled.value
                        AutoAdCloserService.setEngineEnabled(nextEnabled)
                        Toast.makeText(
                            this,
                            if (nextEnabled) "Smart Engine Devam Ediyor" else "Smart Engine Duraklatıldı",
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        val screenW = resources.displayMetrics.widthPixels
                        layoutParams.x = if (layoutParams.x + sizePx / 2 < screenW / 2) 24 else screenW - sizePx - 24
                        windowManager?.updateViewLayout(view, layoutParams)
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            windowManager?.addView(iconView, layoutParams)
            bubbleView = iconView
            params = layoutParams
            _isRunning.value = true
        }.onFailure {
            stopSelf()
        }
    }

    override fun onDestroy() {
        runCatching {
            bubbleView?.let { windowManager?.removeView(it) }
        }
        bubbleView = null
        _isRunning.value = false
        super.onDestroy()
    }

    companion object {
        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
