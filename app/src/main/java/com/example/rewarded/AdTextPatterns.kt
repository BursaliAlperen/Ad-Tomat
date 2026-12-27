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
        "Skip",
        "Atla",
        "Geç",
        "×",
        "X",
        "✕",
        "Geri",
        "Devam",
        "Continue",
        "Claim",
        "Ödülü Al",
        "Reward",
        "Done",
        "Tamam"
    )

    val CLAIM_REWARD_PATTERNS: List<String> = listOf(
        "Claim",
        "Ödülü Al",
        "Topla",
        "Reward",
        "Done",
        "Tamam"
    )

    val REWARD_GRANTED_PATTERNS: List<String> = listOf(
        "Ödül kazandın",
        "Reward granted",
        "+50",
        "Başarılı",
        "Tebrikler",
        "Ödül verildi",
        "You earned"
    )

    val BANNER_FOOTER_PATTERNS: List<String> = listOf(
        "Google reklamları",
        "Geri bildirim gönderin",
        "Neden bu reklam?"
    )

    val OCR_CLOSE_SKIP_TOKENS: List<String> = listOf(
        "×", "X", "✕", "Close", "Kapat", "Skip", "Atla", "Geç"
    )

    private val countdownRegexPrimary = Regex("""(\d+)\s*(s|sn|sec|saniye)\b""", RegexOption.IGNORE_CASE)
    private val countdownRegexPrefix = Regex("""(?:skip in|reklamı kapat\s*\()\s*(\d+)""", RegexOption.IGNORE_CASE)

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
