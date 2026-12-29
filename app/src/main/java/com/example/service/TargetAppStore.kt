package com.example.service

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build

/**
 * Cihazda yüklü başlatılabilir uygulama bilgisi (Home uygulama seçici için).
 */
data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val icon: Bitmap?
)

/**
 * Yatay oyun ekranı üzerinde normalize (0f..1f) hedef dokunma koordinatları.
 * Varsayılan değerler kullanıcının paylaştığı gerçek Blobs ekran görüntülerinden kalibre edilmiştir.
 */
data class AutomationTapPoints(
    val wheelXRatio: Float = DEFAULT_WHEEL_X,
    val wheelYRatio: Float = DEFAULT_WHEEL_Y,
    val freeXRatio: Float = DEFAULT_FREE_X,
    val freeYRatio: Float = DEFAULT_FREE_Y
) {
    fun clamped(): AutomationTapPoints = copy(
        wheelXRatio = wheelXRatio.coerceIn(0.05f, 0.98f),
        wheelYRatio = wheelYRatio.coerceIn(0.05f, 0.95f),
        freeXRatio = freeXRatio.coerceIn(0.05f, 0.98f),
        freeYRatio = freeYRatio.coerceIn(0.05f, 0.95f)
    )

    companion object {
        // Screenshot_20261229_134555_Blobs (sağ üstteki Şanslı Çark ikonu)
        const val DEFAULT_WHEEL_X = 0.950f
        const val DEFAULT_WHEEL_Y = 0.190f

        // Screenshot_20261229_134552_Blobs (sağ alttaki yeşil ÜCRETSİZ butonu)
        const val DEFAULT_FREE_X = 0.781f
        const val DEFAULT_FREE_Y = 0.922f
    }
}

/**
 * Kullanıcının seçtiği hedef uygulamaları, otomasyon ayarlarını ve hedef dokunma noktalarını
 * SharedPreferences'ta kalıcı olarak saklar.
 */
object TargetAppStore {
    private const val PREFS_NAME = "rewarded_target_prefs"
    private const val KEY_SELECTED_PACKAGES = "selected_target_packages"
    private const val KEY_AUTO_CLICK_WATCH_AD = "auto_click_watch_ad"
    private const val KEY_AUTO_WHEEL_FREE_LOOP = "auto_wheel_free_loop"
    private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    private const val KEY_AUTO_VISION_X = "auto_vision_x"
    private const val KEY_REWARDED_SKIPPED_COUNT = "rewarded_skipped_count"
    private const val KEY_WHEEL_X = "tap_wheel_x"
    private const val KEY_WHEEL_Y = "tap_wheel_y"
    private const val KEY_FREE_X = "tap_free_x"
    private const val KEY_FREE_Y = "tap_free_y"

    fun loadSelectedPackages(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_SELECTED_PACKAGES, emptySet())?.toSet() ?: emptySet()
    }

    fun saveSelectedPackages(context: Context, packages: Set<String>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_SELECTED_PACKAGES, packages.toSet()).apply()
    }

    fun loadAutoClickWatchAd(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_CLICK_WATCH_AD, true)
    }

    fun saveAutoClickWatchAd(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_AUTO_CLICK_WATCH_AD, enabled).apply()
    }

    fun loadAutoWheelFreeLoop(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_WHEEL_FREE_LOOP, true)
    }

    fun saveAutoWheelFreeLoop(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_AUTO_WHEEL_FREE_LOOP, enabled).apply()
    }

    fun loadKeepScreenOn(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_KEEP_SCREEN_ON, true)
    }

    fun saveKeepScreenOn(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, enabled).apply()
    }

    fun loadAutoVisionX(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTO_VISION_X, true)
    }

    fun saveAutoVisionX(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_AUTO_VISION_X, enabled).apply()
    }

    fun loadTapPoints(context: Context): AutomationTapPoints {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return AutomationTapPoints(
            wheelXRatio = prefs.getFloat(KEY_WHEEL_X, AutomationTapPoints.DEFAULT_WHEEL_X),
            wheelYRatio = prefs.getFloat(KEY_WHEEL_Y, AutomationTapPoints.DEFAULT_WHEEL_Y),
            freeXRatio = prefs.getFloat(KEY_FREE_X, AutomationTapPoints.DEFAULT_FREE_X),
            freeYRatio = prefs.getFloat(KEY_FREE_Y, AutomationTapPoints.DEFAULT_FREE_Y)
        ).clamped()
    }

    fun saveTapPoints(context: Context, points: AutomationTapPoints) {
        val p = points.clamped()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putFloat(KEY_WHEEL_X, p.wheelXRatio)
            .putFloat(KEY_WHEEL_Y, p.wheelYRatio)
            .putFloat(KEY_FREE_X, p.freeXRatio)
            .putFloat(KEY_FREE_Y, p.freeYRatio)
            .apply()
    }

    fun resetTapPoints(context: Context): AutomationTapPoints {
        val defaults = AutomationTapPoints()
        saveTapPoints(context, defaults)
        return defaults
    }

    fun loadSkippedCount(context: Context): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_REWARDED_SKIPPED_COUNT, 0)
    }

    fun saveSkippedCount(context: Context, count: Int) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_REWARDED_SKIPPED_COUNT, count).apply()
    }

    /**
     * <queries> ile launcher intent'li uygulamaları QUERY_ALL_PACKAGES izni gerektirmeden listeler.
     */
    fun queryLaunchableApps(context: Context): List<InstalledAppItem> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launcherIntent, 0)
            }
        }.getOrDefault(emptyList())

        val seen = mutableSetOf<String>()
        val items = mutableListOf<InstalledAppItem>()
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == selfPkg || !seen.add(pkg)) continue
            val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
            val iconBitmap = runCatching { drawableToBitmap(info.loadIcon(pm), 96) }.getOrNull()
            items += InstalledAppItem(
                packageName = pkg,
                label = label.ifBlank { pkg },
                icon = iconBitmap
            )
        }
        return items.sortedBy { it.label.lowercase() }
    }

    private fun drawableToBitmap(drawable: Drawable, targetPx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, targetPx, targetPx, true)
        }
        val bitmap = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
