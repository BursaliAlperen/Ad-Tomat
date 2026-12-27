package com.example.detector

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

data class CloseSignature(
    val id: String,
    val packageName: String,
    val windowName: String,
    val resourceId: String,
    val contentDescription: String,
    val text: String,
    val normalizedLeft: Float,
    val normalizedTop: Float,
    val normalizedWidth: Float,
    val normalizedHeight: Float,
    val parentClassChain: String,
    val hitCount: Int = 1,
    val lastUsedMs: Long = System.currentTimeMillis(),
    val disabledUntilMs: Long = 0L,
    val learnedByUser: Boolean = false
) {
    fun isDisabled(nowMs: Long = System.currentTimeMillis()): Boolean = disabledUntilMs > nowMs
}

data class BlacklistRule(
    val key: String,
    val packageName: String,
    val label: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Öğrenen kapatma hafızası (maks. 200 imza) ve yanlış karar kara listesi.
 * Hafif JSON / SharedPreferences depolaması kullanır; ekstra veritabanı bağımlılığı gerektirmez.
 */
class CloseMemoryStore(
    private val prefs: SharedPreferences? = null,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    constructor(context: Context) : this(
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    private val signatures = mutableListOf<CloseSignature>()
    private val blacklist = mutableListOf<BlacklistRule>()

    init {
        loadFromPrefs()
    }

    fun getAllSignatures(): List<CloseSignature> = signatures.toList()
    fun getBlacklist(): List<BlacklistRule> = blacklist.toList()

    fun isBlacklisted(packageName: String, nodeLabel: String?): Boolean {
        val labelKey = nodeLabel?.trim().orEmpty().lowercase()
        return blacklist.any { rule ->
            rule.packageName.equals(packageName, ignoreCase = true) &&
                (rule.label.isEmpty() || rule.label.equals(labelKey, ignoreCase = true))
        }
    }

    fun addToBlacklist(packageName: String, label: String): BlacklistRule {
        val cleanedLabel = label.trim().lowercase()
        val key = "${packageName.lowercase()}::$cleanedLabel"
        val existing = blacklist.firstOrNull { it.key == key }
        if (existing != null) return existing
        val rule = BlacklistRule(
            key = key,
            packageName = packageName,
            label = cleanedLabel,
            createdAtMs = clockMs()
        )
        blacklist.add(0, rule)
        saveToPrefs()
        return rule
    }

    fun removeBlacklistRule(key: String) {
        blacklist.removeAll { it.key == key }
        saveToPrefs()
    }

    /**
     * Başarılı bir kapatma imzasını kaydeder (veya mevcut imzanın hit sayacını artırır).
     * Maksimum 200 imza sınırını LRU mantığıyla korur.
     */
    fun recordSuccess(
        packageName: String,
        windowName: String,
        node: UiNode,
        parentClassChain: String,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400,
        learnedByUser: Boolean = false
    ): CloseSignature {
        val now = clockMs()
        val sw = screenWidth.coerceAtLeast(1).toFloat()
        val sh = screenHeight.coerceAtLeast(1).toFloat()
        val signatureId = buildSignatureId(packageName, windowName, node)

        val idx = signatures.indexOfFirst { it.id == signatureId }
        val updated = if (idx >= 0) {
            val prev = signatures[idx]
            prev.copy(
                hitCount = prev.hitCount + 1,
                lastUsedMs = now,
                disabledUntilMs = 0L,
                learnedByUser = prev.learnedByUser || learnedByUser
            ).also { signatures[idx] = it }
        } else {
            CloseSignature(
                id = signatureId,
                packageName = packageName,
                windowName = windowName,
                resourceId = node.id,
                contentDescription = node.contentDescription.orEmpty(),
                text = node.text.orEmpty(),
                normalizedLeft = node.bounds.left / sw,
                normalizedTop = node.bounds.top / sh,
                normalizedWidth = node.bounds.width / sw,
                normalizedHeight = node.bounds.height / sh,
                parentClassChain = parentClassChain,
                hitCount = 1,
                lastUsedMs = now,
                learnedByUser = learnedByUser
            ).also { signatures.add(0, it) }
        }

        // LRU temizliği: maksimum 200 imza
        if (signatures.size > MAX_SIGNATURES) {
            signatures.sortByDescending { it.lastUsedMs }
            while (signatures.size > MAX_SIGNATURES) {
                signatures.removeAt(signatures.lastIndex)
            }
        }
        saveToPrefs()
        return updated
    }

    /**
     * Tüm ağacı skorlamadan önce aktif hafızadan doğrudan eşleşme arar.
     */
    fun findMatchingNode(
        root: UiNode,
        packageName: String,
        windowName: String,
        screenWidth: Int = 1080,
        screenHeight: Int = 2400
    ): Pair<CloseSignature, UiNode>? {
        val now = clockMs()
        val candidates = signatures.filter {
            !it.isDisabled(now) &&
                it.packageName.equals(packageName, ignoreCase = true) &&
                it.windowName.equals(windowName, ignoreCase = true)
        }.sortedByDescending { it.hitCount }

        if (candidates.isEmpty()) return null

        val allNodes = mutableListOf<UiNode>()
        collectNodes(root, allNodes)
        val sw = screenWidth.coerceAtLeast(1).toFloat()
        val sh = screenHeight.coerceAtLeast(1).toFloat()

        for (sig in candidates) {
            val matched = allNodes.firstOrNull { node ->
                val idMatch = sig.resourceId.isNotBlank() && node.id == sig.resourceId
                val descMatch = sig.contentDescription.isNotBlank() &&
                    node.contentDescription.equals(sig.contentDescription, ignoreCase = true)
                val textMatch = sig.text.isNotBlank() &&
                    node.text.equals(sig.text, ignoreCase = true)
                val boundsClose =
                    abs((node.bounds.left / sw) - sig.normalizedLeft) <= 0.08f &&
                    abs((node.bounds.top / sh) - sig.normalizedTop) <= 0.08f &&
                    abs((node.bounds.width / sw) - sig.normalizedWidth) <= 0.08f &&
                    abs((node.bounds.height / sh) - sig.normalizedHeight) <= 0.08f

                idMatch || ((descMatch || textMatch) && boundsClose) || (node.isClickable && boundsClose)
            }
            if (matched != null) {
                return sig to matched
            }
        }
        return null
    }

    /**
     * Negatif geri bildirim: imzayı 24 saat boyunca devre dışı bırakır.
     */
    fun applyNegativeFeedback(signatureId: String): CloseSignature? {
        val idx = signatures.indexOfFirst { it.id == signatureId }
        if (idx < 0) return null
        val disabled = signatures[idx].copy(disabledUntilMs = clockMs() + NEGATIVE_COOLDOWN_MS)
        signatures[idx] = disabled
        saveToPrefs()
        return disabled
    }

    fun clearAll() {
        signatures.clear()
        blacklist.clear()
        saveToPrefs()
    }

    private fun buildSignatureId(packageName: String, windowName: String, node: UiNode): String {
        val key = listOf(
            packageName.lowercase(),
            windowName.lowercase(),
            node.id,
            node.contentDescription.orEmpty().lowercase(),
            node.text.orEmpty().lowercase()
        ).joinToString("|")
        return key.hashCode().toString(16)
    }

    private fun collectNodes(node: UiNode, out: MutableList<UiNode>) {
        out += node
        for (child in node.children) collectNodes(child, out)
    }

    private fun saveToPrefs() {
        val targetPrefs = prefs ?: return
        val sigArray = JSONArray()
        for (s in signatures) {
            sigArray.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("packageName", s.packageName)
                    put("windowName", s.windowName)
                    put("resourceId", s.resourceId)
                    put("contentDescription", s.contentDescription)
                    put("text", s.text)
                    put("normalizedLeft", s.normalizedLeft.toDouble())
                    put("normalizedTop", s.normalizedTop.toDouble())
                    put("normalizedWidth", s.normalizedWidth.toDouble())
                    put("normalizedHeight", s.normalizedHeight.toDouble())
                    put("parentClassChain", s.parentClassChain)
                    put("hitCount", s.hitCount)
                    put("lastUsedMs", s.lastUsedMs)
                    put("disabledUntilMs", s.disabledUntilMs)
                    put("learnedByUser", s.learnedByUser)
                }
            )
        }
        val blackArray = JSONArray()
        for (b in blacklist) {
            blackArray.put(
                JSONObject().apply {
                    put("key", b.key)
                    put("packageName", b.packageName)
                    put("label", b.label)
                    put("createdAtMs", b.createdAtMs)
                }
            )
        }
        targetPrefs.edit()
            .putString(KEY_SIGNATURES, sigArray.toString())
            .putString(KEY_BLACKLIST, blackArray.toString())
            .apply()
    }

    private fun loadFromPrefs() {
        val targetPrefs = prefs ?: return
        runCatching {
            val rawSig = targetPrefs.getString(KEY_SIGNATURES, null)
            if (!rawSig.isNullOrBlank()) {
                val arr = JSONArray(rawSig)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    signatures += CloseSignature(
                        id = o.getString("id"),
                        packageName = o.getString("packageName"),
                        windowName = o.getString("windowName"),
                        resourceId = o.optString("resourceId"),
                        contentDescription = o.optString("contentDescription"),
                        text = o.optString("text"),
                        normalizedLeft = o.optDouble("normalizedLeft", 0.0).toFloat(),
                        normalizedTop = o.optDouble("normalizedTop", 0.0).toFloat(),
                        normalizedWidth = o.optDouble("normalizedWidth", 0.0).toFloat(),
                        normalizedHeight = o.optDouble("normalizedHeight", 0.0).toFloat(),
                        parentClassChain = o.optString("parentClassChain"),
                        hitCount = o.optInt("hitCount", 1),
                        lastUsedMs = o.optLong("lastUsedMs", 0L),
                        disabledUntilMs = o.optLong("disabledUntilMs", 0L),
                        learnedByUser = o.optBoolean("learnedByUser", false)
                    )
                }
            }
            val rawBlack = targetPrefs.getString(KEY_BLACKLIST, null)
            if (!rawBlack.isNullOrBlank()) {
                val arr = JSONArray(rawBlack)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    blacklist += BlacklistRule(
                        key = o.getString("key"),
                        packageName = o.getString("packageName"),
                        label = o.optString("label"),
                        createdAtMs = o.optLong("createdAtMs", 0L)
                    )
                }
            }
        }
    }

    companion object {
        const val PREFS_NAME = "smart_close_memory_prefs"
        const val KEY_SIGNATURES = "close_signatures_json"
        const val KEY_BLACKLIST = "decision_blacklist_json"
        const val MAX_SIGNATURES = 200
        const val NEGATIVE_COOLDOWN_MS = 24L * 60L * 60L * 1000L
    }
}
