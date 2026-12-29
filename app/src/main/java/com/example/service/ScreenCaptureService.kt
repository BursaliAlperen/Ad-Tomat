package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Gerçek canlı ekran tarama Foreground Service (MediaProjection + VirtualDisplay + ImageReader).
 * AccessibilityService.takeScreenshot()'un ~1000ms sınırına takılmadan her ~400ms'de
 * taze ekran karesi üretir; X / ← / Çark / ÜCRETSİZ şablonları anında yakalanır!
 */
class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var lastFrameAtMs: Long = 0L
    private var activeRealW: Int = 0
    private var activeRealH: Int = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCaptureAndSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA_INTENT)
                }
                if (resultCode != Activity.RESULT_OK || dataIntent == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundSafe()
                startProjection(resultCode, dataIntent)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafe() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Canlı Ekran Tarama",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Ödüllü reklam X butonlarını canlı taramak için çalışır."
                setShowBadge(false)
            }
            nm?.createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            },
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Canlı ekran tarama aktif · X / Çark / ÜCRETSİZ")
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(null, "Durdur", stopIntent).build()
            )
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun startProjection(resultCode: Int, dataIntent: Intent) {
        releaseProjection()

        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: run {
            stopCaptureAndSelf()
            return
        }
        val projection = runCatching { mgr.getMediaProjection(resultCode, dataIntent) }.getOrNull() ?: run {
            stopCaptureAndSelf()
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("ScreenScanThread").also { it.start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                AutoAdCloserService.pushLog("Canlı ekran tarama sistem tarafından durduruldu")
                stopCaptureAndSelf()
            }
        }, handler)

        if (!recreateVirtualDisplayForCurrentOrientation(projection, handler)) {
            stopCaptureAndSelf()
            return
        }

        _isCapturing.value = true
    }

    private fun readRealDisplayMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(WINDOW_SERVICE) as? WindowManager
        val dpi = resources.displayMetrics.densityDpi.coerceAtLeast(160)
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            return Triple(b.width().coerceAtLeast(320), b.height().coerceAtLeast(320), dpi)
        }
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(dm)
        return Triple(
            dm.widthPixels.coerceAtLeast(320),
            dm.heightPixels.coerceAtLeast(320),
            dm.densityDpi.coerceAtLeast(dpi)
        )
    }

    private fun recreateVirtualDisplayForCurrentOrientation(
        projection: MediaProjection,
        handler: Handler
    ): Boolean {
        val (realW, realH, dpi) = readRealDisplayMetrics()
        activeRealW = realW
        activeRealH = realH

        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        clearLatestFrame()

        // Hızlı CPU taraması için yarı çözünürlükte canlı akış (max uzun kenar ~960px)
        val scale = (960f / maxOf(realW, realH).toFloat()).coerceAtMost(1f)
        val capW = (realW * scale).toInt().coerceAtLeast(160)
        val capH = (realH * scale).toInt().coerceAtLeast(160)

        val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameAtMs < FRAME_THROTTLE_MS) return@setOnImageAvailableListener
                lastFrameAtMs = now

                val plane = img.planes.firstOrNull() ?: return@setOnImageAvailableListener
                val buf = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * capW
                val tempW = capW + rowPadding / pixelStride
                val rawBmp = Bitmap.createBitmap(tempW, capH, Bitmap.Config.ARGB_8888)
                rawBmp.copyPixelsFromBuffer(buf)
                val clean = if (tempW == capW) rawBmp else Bitmap.createBitmap(rawBmp, 0, 0, capW, capH).also {
                    rawBmp.recycle()
                }
                setLatestFrame(clean, realW, realH)
            } catch (_: Throwable) {
                // Tek kare hatası taramayı durdurmasın
            } finally {
                runCatching { img.close() }
            }
        }, handler)

        virtualDisplay = runCatching {
            projection.createVirtualDisplay(
                "ReklamKapaticiScan",
                capW,
                capH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
        }.getOrNull()

        if (virtualDisplay == null) return false
        AutoAdCloserService.pushLog("Canlı ekran kaydı/tarama hazır (${capW}×${capH})")
        return true
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val projection = mediaProjection ?: return
        val handler = captureHandler ?: return
        val (realW, realH, _) = readRealDisplayMetrics()
        if (realW != activeRealW || realH != activeRealH) {
            handler.post {
                if (mediaProjection === projection) {
                    recreateVirtualDisplayForCurrentOrientation(projection, handler)
                }
            }
        }
    }

    private fun releaseProjection() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        clearLatestFrame()
        _isCapturing.value = false
    }

    private fun stopCaptureAndSelf() {
        releaseProjection()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        releaseProjection()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.example.action.CAPTURE_START"
        const val ACTION_STOP = "com.example.action.CAPTURE_STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA_INTENT = "data_intent"

        private const val CHANNEL_ID = "screen_scan_channel"
        private const val NOTIF_ID = 4107
        private const val FRAME_THROTTLE_MS = 380L
        private const val MAX_FRAME_AGE_MS = 900L

        private val _isCapturing = MutableStateFlow(false)
        val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

        private val frameLock = Any()
        private var latestBitmap: Bitmap? = null
        @Volatile private var latestRealW: Int = 0
        @Volatile private var latestRealH: Int = 0
        @Volatile private var latestFrameTimeMs: Long = 0L

        private fun setLatestFrame(bmp: Bitmap, realW: Int, realH: Int) {
            synchronized(frameLock) {
                val old = latestBitmap
                latestBitmap = bmp
                latestRealW = realW
                latestRealH = realH
                latestFrameTimeMs = System.currentTimeMillis()
                if (old != null && !old.isRecycled) old.recycle()
            }
        }

        private fun clearLatestFrame() {
            synchronized(frameLock) {
                latestBitmap?.let { if (!it.isRecycled) it.recycle() }
                latestBitmap = null
                latestFrameTimeMs = 0L
            }
        }

        /**
         * Son canlı kareyi (taze ise < 2.5 sn) kopyalayarak ve gerçek ekran çözünürlüğünü bildirerek döner.
         */
        fun copyLatestFrame(): Triple<Bitmap, Int, Int>? {
            synchronized(frameLock) {
                val bmp = latestBitmap ?: return null
                if (bmp.isRecycled) return null
                if (System.currentTimeMillis() - latestFrameTimeMs > MAX_FRAME_AGE_MS) return null
                val copy = runCatching { bmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
                return Triple(copy, latestRealW.coerceAtLeast(bmp.width), latestRealH.coerceAtLeast(bmp.height))
            }
        }
    }
}