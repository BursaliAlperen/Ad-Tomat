package com.example.rewarded

import com.example.detector.UiNode
import com.example.detector.WindowType

enum class DetectedAdNetwork(val label: String) {
    ADMOB("Google AdMob"),
    UNITY_ADS("Unity Ads"),
    APPLOVIN("AppLovin"),
    IRONSOURCE("ironSource"),
    META_AUDIENCE("Meta Audience Network"),
    VUNGLE("Vungle / Liftoff"),
    MINTEGRAL("Mintegral"),
    CHROME_CUSTOM_TAB("Chrome Custom Tab"),
    UNKNOWN("Bilinmeyen Ağ")
}

data class AdWindowAssessment(
    val isAdSessionWindow: Boolean,
    val isBannerOnly: Boolean,
    val network: DetectedAdNetwork,
    val reason: String
)

/**
 * Ödüllü reklam ağlarını, pencere türlerini ve banner alt barını ayırt eder.
 */
class RewardedAdNetworkDetector {

    private val networkSignatures: List<Pair<String, DetectedAdNetwork>> = listOf(
        "com.google.android.gms.ads" to DetectedAdNetwork.ADMOB,
        "adactivity" to DetectedAdNetwork.ADMOB,
        "com.unity3d.services" to DetectedAdNetwork.UNITY_ADS,
        "unityads" to DetectedAdNetwork.UNITY_ADS,
        "com.applovin" to DetectedAdNetwork.APPLOVIN,
        "com.ironsource" to DetectedAdNetwork.IRONSOURCE,
        "com.facebook.ads" to DetectedAdNetwork.META_AUDIENCE,
        "com.vungle" to DetectedAdNetwork.VUNGLE,
        "com.mbridge" to DetectedAdNetwork.MINTEGRAL,
        "mintegral" to DetectedAdNetwork.MINTEGRAL,
        "com.android.chrome" to DetectedAdNetwork.CHROME_CUSTOM_TAB
    )

    private val adSessionWindowTypes = setOf(
        WindowType.TYPE_APPLICATION_OVERLAY,
        WindowType.TYPE_SYSTEM_ALERT,
        WindowType.DIALOG,
        WindowType.POPUP,
        WindowType.FULLSCREEN_ACTIVITY
    )

    fun detectNetwork(packageName: String, activityName: String, intentUri: String? = null): DetectedAdNetwork {
        if (intentUri?.startsWith("market://", ignoreCase = true) == true) {
            return DetectedAdNetwork.UNKNOWN
        }
        val combined = "${packageName.lowercase()} ${activityName.lowercase()}"
        return networkSignatures.firstOrNull { (token, _) -> combined.contains(token) }?.second
            ?: DetectedAdNetwork.UNKNOWN
    }

    fun hasBannerFooter(root: UiNode): Boolean {
        val texts = collectAllText(root)
        return texts.any { raw ->
            val norm = AdTextPatterns.normalize(raw)
            AdTextPatterns.BANNER_FOOTER_PATTERNS.any { pattern ->
                norm.contains(AdTextPatterns.normalize(pattern))
            }
        }
    }

    /**
     * Küçük banner alt barı ile tam ekran ödüllü reklam/end-card penceresini (ör: yatay ekran
     * "Google reklamları" + "Yükleyin" ekranı) alan oranına göre ayırır.
     */
    fun isFullscreenAdOverlay(root: UiNode, screenWidth: Int, screenHeight: Int): Boolean {
        val safeW = screenWidth.coerceAtLeast(1).toLong()
        val safeH = screenHeight.coerceAtLeast(1).toLong()
        val screenArea = safeW * safeH
        val rootArea = root.bounds.width.coerceAtLeast(0).toLong() * root.bounds.height.coerceAtLeast(0).toLong()
        val coversScreen = rootArea >= (screenArea * 60L) / 100L
        if (!coversScreen) return false

        val texts = collectAllText(root).map(AdTextPatterns::normalize)
        val hasAdFooter = texts.any { t ->
            AdTextPatterns.BANNER_FOOTER_PATTERNS.any { t.contains(AdTextPatterns.normalize(it)) }
        }
        val hasStoreCta = texts.any { t ->
            t.contains("yukleyin") || t.contains("install") || t.contains("download") || t.contains("indir")
        }
        val hasRewardCue = texts.any { t ->
            t.contains("odul") || t.contains("reward") || t.contains("skip") || t.contains("atla") || t.contains("reklami kapat")
        }
        return hasAdFooter || hasStoreCta || hasRewardCue
    }

    /**
     * Hedef oyun paketinin (ör: Blobs) kendi penceresinde çalışırken oyun içi "Ödül Kaydı",
     * "Büyük Ödül" veya küçük lobi banner'ının tam ekran reklam sanılıp Geri/← tetiklemesini önler.
     * Sadece açık bir "Google reklamları" alt barı VE "Yükleyin / Install / Reklamı kapat"
     * sinyali birlikte varsa true döner.
     */
    fun isConfirmedInAppAdOverlay(root: UiNode, screenWidth: Int, screenHeight: Int): Boolean {
        val safeW = screenWidth.coerceAtLeast(1).toLong()
        val safeH = screenHeight.coerceAtLeast(1).toLong()
        val screenArea = safeW * safeH
        val rootArea = root.bounds.width.coerceAtLeast(0).toLong() * root.bounds.height.coerceAtLeast(0).toLong()
        if (rootArea < (screenArea * 70L) / 100L) return false

        val texts = collectAllText(root).map(AdTextPatterns::normalize)
        val hasGameWheelCue = texts.any { t ->
            t.contains("sansli cark") ||
                t.contains("odul kaydi") ||
                t.contains("buyuk odul") ||
                t.contains("ucretsiz") ||
                t.contains("cikilsin mi") ||
                t.contains("lobiden ayrilacaksiniz")
        }
        if (hasGameWheelCue) return false

        val hasAdFooter = texts.any { t ->
            AdTextPatterns.BANNER_FOOTER_PATTERNS.any { t.contains(AdTextPatterns.normalize(it)) }
        }
        val hasStoreCta = texts.any { t ->
            t.contains("yukleyin") ||
                t.contains("install") ||
                t.contains("in-app purchases") ||
                t.contains("applovin") ||
                t.contains("reklami kapat") ||
                t.contains("reklami atla") ||
                t.contains("skip ad") ||
                t.contains("close ad")
        }
        return (hasAdFooter && hasStoreCta) || hasStoreCta
    }

    fun assessWindow(
        packageName: String,
        activityName: String,
        windowType: WindowType,
        root: UiNode,
        rewardedSessionActive: Boolean,
        intentUri: String? = null
    ): AdWindowAssessment {
        val network = detectNetwork(packageName, activityName, intentUri)
        val bannerFooter = hasBannerFooter(root)
        val isMarket = intentUri?.startsWith("market://", ignoreCase = true) == true

        // Google reklam alt barı varsa ve ödüllü oturum aktif değilse -> sadece Banner!
        if (bannerFooter && !rewardedSessionActive) {
            return AdWindowAssessment(
                isAdSessionWindow = false,
                isBannerOnly = true,
                network = if (network != DetectedAdNetwork.UNKNOWN) network else DetectedAdNetwork.ADMOB,
                reason = "Google reklamları alt barı tespit edildi (Banner modu; Watch Ad başlatılmaz)."
            )
        }

        // Ödüllü reklamda alt bar olmasa bile ağ paketinden doğrula
        if (!isMarket && network != DetectedAdNetwork.UNKNOWN && windowType in adSessionWindowTypes) {
            return AdWindowAssessment(
                isAdSessionWindow = true,
                isBannerOnly = false,
                network = network,
                reason = "Reklam ağı doğrulandı: ${network.label} (${windowType.label})."
            )
        }

        if (rewardedSessionActive && windowType in adSessionWindowTypes && !isMarket) {
            return AdWindowAssessment(
                isAdSessionWindow = true,
                isBannerOnly = false,
                network = network,
                reason = "Aktif ödüllü oturum penceresi (${windowType.label})."
            )
        }

        return AdWindowAssessment(
            isAdSessionWindow = false,
            isBannerOnly = false,
            network = DetectedAdNetwork.UNKNOWN,
            reason = "Normal uygulama penceresi."
        )
    }

    private fun collectAllText(root: UiNode): List<String> {
        val out = mutableListOf<String>()
        fun walk(node: UiNode) {
            node.text?.takeIf { it.isNotBlank() }?.let(out::add)
            node.contentDescription?.takeIf { it.isNotBlank() }?.let(out::add)
            node.children.forEach(::walk)
        }
        walk(root)
        return out
    }
}
