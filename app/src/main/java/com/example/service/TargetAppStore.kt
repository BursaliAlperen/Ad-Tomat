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
 * Kullanıcının seçtiği hedef uygulamaları ve ödüllü otomasyon tercihlerini SharedPreferences'ta saklar.
 */
object TargetAppStore {
    private const val PREFS_NAME = "rewarded_target_prefs"
    private const val KEY_SELECTED_PACKAGES = "selected_target_packages"
    private const val KEY_AUTO_CLICK_WATCH_AD = "auto_click_watch_ad"
    private const val KEY_REWARDED_SKIPPED_COUNT = "rewarded_skipped_count"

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
        return prefs.getBoolean(KEY_AUTO_CLICK_WATCH_AD, false)
    }

    fun saveAutoClickWatchAd(context: Context, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_AUTO_CLICK_WATCH_AD, enabled).apply()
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
