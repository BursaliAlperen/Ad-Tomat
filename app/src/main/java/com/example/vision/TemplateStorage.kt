package com.example.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream

data class SavedTemplate(
    val id: String,
    val kind: TemplateKind,
    val filePath: String,
    val sourceScreenW: Int,
    val sourceScreenH: Int,
    val preview: Bitmap,
    val buffer: PixelBuffer,
    val isBuiltIn: Boolean = false
)

/**
 * Arka planı kaldırılmış hazır Blobs şablonlarını (Çark + ÜCRETSİZ) otomatik yükler
 * ve kullanıcının eklediği / kırptığı ek şablonları (özellikle farklı X ikonları) saklar.
 */
object TemplateStorage {
    private const val DIR_NAME = "vision_templates"
    private const val PREFS_NAME = "vision_template_meta"

    // Kullanıcının gönderdiği gerçek Blobs ekran görüntüsü ölçüleri
    private const val BUILT_IN_SRC_W = 1340
    private const val BUILT_IN_SRC_H = 800

    private val _templates = MutableStateFlow<List<SavedTemplate>>(emptyList())
    val templates: StateFlow<List<SavedTemplate>> = _templates.asStateFlow()

    private val _pendingCropBitmap = MutableStateFlow<Bitmap?>(null)
    val pendingCropBitmap: StateFlow<Bitmap?> = _pendingCropBitmap.asStateFlow()

    @Volatile
    private var loaded = false

    fun setPendingCropBitmap(bitmap: Bitmap?) {
        _pendingCropBitmap.value = bitmap
    }

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            reload(context)
            loaded = true
        }
    }

    fun reload(context: Context) {
        val dir = templateDir(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val userList = mutableListOf<SavedTemplate>()

        dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                val id = file.nameWithoutExtension
                val kind = TemplateKind.entries.firstOrNull { id == it.key || id.startsWith("${it.key}_") }
                    ?: return@forEach
                val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                    ?: return@forEach
                val srcW = prefs.getInt("${id}_sw", 0)
                val srcH = prefs.getInt("${id}_sh", 0)
                userList += SavedTemplate(
                    id = id,
                    kind = kind,
                    filePath = file.absolutePath,
                    sourceScreenW = srcW,
                    sourceScreenH = srcH,
                    preview = bmp,
                    buffer = PixelBuffer.fromBitmapExact(bmp, bmp.width, bmp.height),
                    isBuiltIn = false
                )
            }

        // Kullanıcı kendi Çark/Ücretsiz şablonunu kaydetmediyse arka plansız HAZIR Blobs görsellerini yükle!
        val merged = mutableListOf<SavedTemplate>()
        if (userList.none { it.kind == TemplateKind.WHEEL }) {
            loadBuiltInDrawable(context, "builtin_wheel", TemplateKind.WHEEL, R.drawable.tmpl_blobs_wheel)
                ?.let(merged::add)
        }
        if (userList.none { it.kind == TemplateKind.FREE }) {
            loadBuiltInDrawable(context, "builtin_free", TemplateKind.FREE, R.drawable.tmpl_blobs_free)
                ?.let(merged::add)
        }
        merged.addAll(userList)
        _templates.value = merged
    }

    private fun loadBuiltInDrawable(
        context: Context,
        id: String,
        kind: TemplateKind,
        resId: Int
    ): SavedTemplate? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inScaled = false }
            val bmp = BitmapFactory.decodeResource(context.resources, resId, opts) ?: return null
            SavedTemplate(
                id = id,
                kind = kind,
                filePath = "res://$resId",
                sourceScreenW = BUILT_IN_SRC_W,
                sourceScreenH = BUILT_IN_SRC_H,
                preview = bmp,
                buffer = PixelBuffer.fromBitmapExact(bmp, bmp.width, bmp.height),
                isBuiltIn = true
            )
        }.getOrNull()
    }

    fun saveCroppedTemplate(
        context: Context,
        kind: TemplateKind,
        croppedBitmap: Bitmap,
        sourceScreenW: Int,
        sourceScreenH: Int
    ): SavedTemplate? {
        val dir = templateDir(context)
        if (!dir.exists()) dir.mkdirs()

        val id = if (kind.allowMultiple) {
            "${kind.key}_${System.currentTimeMillis()}"
        } else {
            kind.key
        }
        val outFile = File(dir, "$id.png")

        val maxSide = 160
        val longest = maxOf(croppedBitmap.width, croppedBitmap.height)
        val downscale = if (longest > maxSide) maxSide.toFloat() / longest.toFloat() else 1f
        val toSave = if (downscale < 1f) {
            Bitmap.createScaledBitmap(
                croppedBitmap,
                (croppedBitmap.width * downscale).toInt().coerceAtLeast(16),
                (croppedBitmap.height * downscale).toInt().coerceAtLeast(16),
                true
            )
        } else {
            croppedBitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        val ok = runCatching {
            FileOutputStream(outFile).use { fos ->
                toSave.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
        }.isSuccess
        if (!ok) return null

        // Galeriden önceden kırpılmış küçük görsel (ör. 166x138) seçildiyse ekran boyutu sanıp 4-5x büyütme!
        val isFullScreenSource = sourceScreenW >= 480 && sourceScreenH >= 360
        val savedSrcW = if (isFullScreenSource) (sourceScreenW * downscale).toInt().coerceAtLeast(1) else 0
        val savedSrcH = if (isFullScreenSource) (sourceScreenH * downscale).toInt().coerceAtLeast(1) else 0

        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt("${id}_sw", savedSrcW)
            .putInt("${id}_sh", savedSrcH)
            .apply()

        reload(context)
        loaded = true
        return _templates.value.firstOrNull { it.id == id }
    }

    fun deleteTemplate(context: Context, id: String) {
        if (id.startsWith("builtin_")) return
        val dir = templateDir(context)
        runCatching { File(dir, "$id.png").delete() }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove("${id}_sw").remove("${id}_sh").apply()
        reload(context)
    }

    fun templatesOf(kind: TemplateKind): List<SavedTemplate> =
        _templates.value.filter { it.kind == kind }

    private fun templateDir(context: Context): File = File(context.applicationContext.filesDir, DIR_NAME)
}