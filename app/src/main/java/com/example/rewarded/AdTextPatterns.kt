package com.example.rewarded

/**
 * Tüm TR / EN reklam, ödüllü buton, geri sayım, kara liste ve ödül doğrulama
 * metin desenlerinin tek merkezi kaynağı (genişletilebilir).
 */
object AdTextPatterns {

    val WATCH_AD_PATTERNS: List<String> = listOf(
        "Reklam İzle",
        "Reklam izle",
        "Ödüllü Reklam",
        "Ödül İzle",
        "Video İzle",
        "Ücretsiz Al",
        "Ücretsiz",
        "Ödül Kazan",
        "Devam Et",
        "Watch Ad",
        "Watch Video",
        "Rewarded Ad",
        "Free Reward",
        "Get Reward",
        "Claim",
        "Ödülü Al",
        "Topla"
    )

    val BLACKLIST_PURCHASE_PATTERNS: List<String> = listOf(
        "Satın Al",
        "Abone Ol",
        "Purchase",
        "Subscribe",
        "Remove Ads",
        "Reklamsız",
        "Buy Now",
        "Ödeme"
    )

    val CLOSE_OR_SKIP_PATTERNS: List<String> = listOf(
        "Close",
        "Kapat",
        "Reklamı Kapat",
        "Skip",
        "Skip Ad",
        "Atla",
        "Reklamı Atla",
        "Geç",
        "Dismiss",
        "×",
        "X",
        "x",
        "✕",
        "✖",
        "╳",
        "←",
        "→",
        "»",
        "›",
        "Geri",
        "Devam",
        "Continue",
        "Claim",
        "Ödülü Al",
        "Reward",
        "Done",
        "Tamam"
    )

    val CLOSE_RESOURCE_ID_TOKENS: List<String> = listOf(
        "close_button",
        "close_btn",
        "btn_close",
        "iv_close",
        "img_close",
        "ic_close",
        "action_close",
        "mraid_close",
        "skip_button",
        "skip_btn",
        "btn_skip",
        "al_skip",
        "ia_clickable_close_button",
        "skip_ad_button",
        "ad_close",
        "dismiss_button",
        "dismiss_icon",
        "reward_close",
        "close_icon",
        "exit_button",
        "mbridge_video_common_alertview_close_btn"
    )

    /**
     * Reklam kapatma düğmesi sanılmaması gereken CTA, ses, arama ve Google geri bildirim metinleri.
     */
    val NON_CLOSE_EXCLUSION_PATTERNS: List<String> = listOf(
        "geri bildirim",
        "send feedback",
        "feedback",
        "neden bu reklam",
        "why this ad",
        "adchoices",
        "google reklamlari",
        "yukleyin",
        "yukle",
        "install",
        "download",
        "indir",
        "play now",
        "oyna",
        "satin al",
        "buy now",
        "abone ol",
        "subscribe",
        "learn more",
        "daha fazla",
        "mute",
        "unmute",
        "volume",
        "audio",
        "sound",
        "speaker",
        "sessiz",
        "search",
        "ara",
        "arama",
        "istek listesi",
        "wishlist",
        "paylas",
        "share",
        "more options",
        "daha fazla secenek",
        "menu"
    )

    val CLAIM_REWARD_PATTERNS: List<String> = listOf(
        "Claim",
        "Ödülü Al",
        "Topla",
        "Reward",
        "Done",
        "Tamam"
    )

    val CLAIM_TAP_PATTERNS: List<String> = listOf(
        "dokun ve al",
        "dokunarak al",
        "almak icin dokun",
        "ekrana dokun",
        "devam etmek icin dokun",
        "dokun ve devam",
        "tap to claim",
        "tap to continue",
        "tap anywhere",
        "odulu topla"
    )

    val REWARD_GRANTED_PATTERNS: List<String> = listOf(
        "Ödül kazandın",
        "Reward granted",
        "+50",
        "Başarılı",
        "Tebrikler",
        "Ödül verildi",
        "Ödül alındı",
        "You earned"
    )

    fun isClaimTapPrompt(rawText: String?): Boolean {
        if (rawText.isNullOrBlank()) return false
        val norm = normalize(rawText)
        if (norm.contains("satin al") || norm.contains("abone ol") || norm.contains("cikilsin mi")) {
            return false
        }
        return CLAIM_TAP_PATTERNS.any { norm.contains(it) }
    }

    val BANNER_FOOTER_PATTERNS: List<String> = listOf(
        "Google reklamları",
        "Geri bildirim gönderin",
        "Neden bu reklam?"
    )

    val OCR_CLOSE_SKIP_TOKENS: List<String> = listOf(
        "×", "X", "✕", "←", "→", "»", "Close", "Kapat", "Skip", "Atla", "Geç"
    )

    private val countdownRegexPrimary = Regex("""(\d+)\s*(s|sn|sec|saniye)\b""", RegexOption.IGNORE_CASE)
    private val countdownRegexPrefix = Regex(
        """(?:skip in|close in|reward in|reklamı kapat\s*\(|kapatmak için|ödül için)\s*(\d+)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * "Skip in 5", "5 saniye sonra atla", "Reklamı kapat (5)" gibi metinlerden
     * kalan saniyeyi güvenli biçimde çıkarır.
     */
    fun extractCountdownSeconds(rawText: String?): Int? {
        if (rawText.isNullOrBlank()) return null
        val matchPrefix = countdownRegexPrefix.find(rawText)
        if (matchPrefix != null) {
            return matchPrefix.groupValues[1].toIntOrNull()?.takeIf { it in 1..180 }
        }
        val matchPrimary = countdownRegexPrimary.find(rawText)
        if (matchPrimary != null) {
            return matchPrimary.groupValues[1].toIntOrNull()?.takeIf { it in 1..180 }
        }
        return null
    }

    fun isLikelyExcludedNonClose(rawText: String?, resourceId: String?): Boolean {
        val normText = normalize(rawText.orEmpty())
        val normId = resourceId.orEmpty().lowercase()
        if (normText.isNotEmpty()) {
            if (NON_CLOSE_EXCLUSION_PATTERNS.any { normText.contains(normalize(it)) }) {
                return true
            }
        }
        if (normId.isNotEmpty()) {
            val idExclusions = listOf(
                "mute", "volume", "audio", "sound", "speaker",
                "install", "download", "cta", "feedback", "adchoices",
                "info", "search", "menu", "share", "wishlist", "more_options", "overflow"
            )
            if (idExclusions.any { normId.contains(it) }) {
                return true
            }
        }
        return false
    }

    fun normalize(value: String): String {
        return value.lowercase()
            .replace('ı', 'i')
            .replace('ğ', 'g')
            .replace('ü', 'u')
            .replace('ş', 's')
            .replace('ö', 'o')
            .replace('ç', 'c')
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}
