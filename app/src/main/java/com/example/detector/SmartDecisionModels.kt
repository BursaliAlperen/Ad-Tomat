package com.example.detector

enum class SmartDecisionSource(val label: String) {
    MEMORY_FAST_PATH("Hafıza Hızlı Eşleşme"),
    CONFIDENCE_ENGINE("Çok Sinyalli Skor"),
    VISION_OCR_FALLBACK("OCR Yedek Katmanı"),
    USER_TAUGHT("Öğretme Modu"),
    REDIRECT_GUARD("Yönlendirme Koruması"),
    ANTI_LOOP("Anti-Loop / Throttle"),
    BLACKLISTED("Kara Liste")
}

data class SmartDecisionRecord(
    val id: Long,
    val timestampMs: Long,
    val packageName: String,
    val windowName: String,
    val windowType: WindowType,
    val candidateLabel: String,
    val breakdown: ScoreBreakdown,
    val source: SmartDecisionSource,
    val selectedAction: String,
    val outcomeLabel: String,
    val explanation: String,
    val signatureId: String? = null,
    val wasBlocked: Boolean = false
)

enum class DecisionFilter(val label: String) {
    ALL("Tümü"),
    AUTO_CLOSE("Otomatik"),
    OBSERVE("Gözlem"),
    MEMORY("Hafıza"),
    REDIRECT("Yönlendirme"),
    OCR("OCR"),
    BLOCKED("Engellenen")
}
