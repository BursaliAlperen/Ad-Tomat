package com.example.rewarded

import android.content.Context
import android.content.SharedPreferences
import com.example.detector.UiNode
import org.json.JSONArray
import org.json.JSONObject

enum class TaughtButtonType(val label: String) {
    WATCH_AD("Watch Ad"),
    CLOSE_OR_SKIP("Close / Skip")
}

data class TaughtButtonSignature(
    val id: String,
    val type: TaughtButtonType,
    val packageName: String,
    val resourceId: String,
    val text: String,
    val normalizedLeft: Float,
    val normalizedTop: Float,
    val normalizedWidth: Float,
    val normalizedHeight: Float,
    val classChain: String,
    val hitCount: Int = 1,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Kullanıcı tarafından öğretilen "Watch Ad" ve "Close/Skip" buton imzalarını
 * SharedPreferences JSON içinde kalıcı saklar.
 */
class WatchAdMemoryStore(
    private val prefs: SharedPreferences? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    private val entries = mutableListOf<TaughtButtonSignature>()

    init {
        load()
    }

    fun getAll(): List<TaughtButtonSignature> = entries.toList()

    fun getByType(type: TaughtButtonType): List<TaughtButtonSignature> = entries.filter { it.type == type }

    fun saveSignature(
        type: TaughtButtonType,
        packageName: String,
        node: UiNode,
        classChain: String,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400
    ): TaughtButtonSignature {
        val sw = screenWidth.coerceAtLeast(1).toFloat()
        val sh = screenHeight.coerceAtLeast(1).toFloat()
        val id = "${type.name}|$packageName|${node.id}|${node.text.orEmpty()}".hashCode().toString(16)
        val idx = entries.indexOfFirst { it.id == id }
        val sig = if (idx >= 0) {
            entries[idx].copy(hitCount = entries[idx].hitCount + 1).also { entries[idx] = it }
        } else {
            TaughtButtonSignature(
                id = id,
                type = type,
                packageName = packageName,
                resourceId = node.id,
                text = node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription.orEmpty(),
                normalizedLeft = node.bounds.left / sw,
                normalizedTop = node.bounds.top / sh,
                normalizedWidth = node.bounds.width / sw,
                normalizedHeight = node.bounds.height / sh,
                classChain = classChain,
                createdAtMs = clockMs()
            ).also { entries.add(0, it) }
        }
        save()
        return sig
    }

    fun remove(id: String) {
        entries.removeAll { it.id == id }
        save()
    }

    fun clear() {
        entries.clear()
        save()
    }

    private fun save() {
        val p = prefs ?: return
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("type", e.type.name)
                    put("packageName", e.packageName)
                    put("resourceId", e.resourceId)
                    put("text", e.text)
                    put("normalizedLeft", e.normalizedLeft.toDouble())
                    put("normalizedTop", e.normalizedTop.toDouble())
                    put("normalizedWidth", e.normalizedWidth.toDouble())
                    put("normalizedHeight", e.normalizedHeight.toDouble())
                    put("classChain", e.classChain)
                    put("hitCount", e.hitCount)
                    put("createdAtMs", e.createdAtMs)
                }
            )
        }
        p.edit().putString(KEY_ENTRIES, arr.toString()).apply()
    }

    private fun load() {
        val p = prefs ?: return
        runCatching {
            val raw = p.getString(KEY_ENTRIES, null) ?: return
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                entries += TaughtButtonSignature(
                    id = o.getString("id"),
                    type = runCatching { TaughtButtonType.valueOf(o.getString("type")) }.getOrDefault(TaughtButtonType.WATCH_AD),
                    packageName = o.optString("packageName"),
                    resourceId = o.optString("resourceId"),
                    text = o.optString("text"),
                    normalizedLeft = o.optDouble("normalizedLeft", 0.0).toFloat(),
                    normalizedTop = o.optDouble("normalizedTop", 0.0).toFloat(),
                    normalizedWidth = o.optDouble("normalizedWidth", 0.0).toFloat(),
                    normalizedHeight = o.optDouble("normalizedHeight", 0.0).toFloat(),
                    classChain = o.optString("classChain"),
                    hitCount = o.optInt("hitCount", 1),
                    createdAtMs = o.optLong("createdAtMs", 0L)
                )
            }
        }
    }

    companion object {
        const val PREFS_NAME = "watch_ad_memory_prefs"
        const val KEY_ENTRIES = "taught_buttons_json"
    }
}
