package pl.xtbanalyzer.app.domain.model

import kotlinx.serialization.Serializable

enum class MarketCategory(val label: String) {
    ALL("Wszystkie"),
    WATCHED("Obserwowane"),
    US("USA"),
    GPW("GPW"),
    EUROPE("Europa / Indeksy"),
    ETF("ETF"),
    OPTIONS("Opcje"),
    COMMODITIES("Surowce"),
    FOREX_CRYPTO("Forex / Krypto")
}

enum class RiskLevel(val label: String) {
    LOW("Niskie"),
    MEDIUM("Średnie"),
    HIGH("Wysokie")
}

enum class SentimentType(val label: String) {
    POSITIVE("Pozytywny"),
    NEUTRAL("Neutralny"),
    NEGATIVE("Negatywny")
}

enum class RecommendationStance(val label: String) {
    CONSIDER_BUY("Warto rozważyć"),
    WATCH("Obserwuj"),
    CAUTION("Ostrożność")
}

enum class DataSourceBadge(val label: String) {
    FINNHUB_LIVE("Finnhub"),
    YAHOO_LIVE("Yahoo"),
    STOOQ_EOD("Stooq"),
    DEMO("Dane poglądowe")
}

@Serializable
data class MarketInstrument(
    val symbol: String,
    val xtbSymbol: String,
    val name: String,
    val categoryName: String,
    val currency: String,
    val stooqCode: String? = null,
    val yahooSymbol: String? = null,
    val lastPrice: Double,
    val previousClose: Double,
    val changePercent: Double,
    val dataSource: String = DataSourceBadge.DEMO.name,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val isWatched: Boolean = false
) {
    val category: MarketCategory
        get() = when (categoryName) {
            "ETF_COMMODITIES" -> MarketCategory.ETF
            else -> runCatching { MarketCategory.valueOf(categoryName) }.getOrDefault(MarketCategory.US)
        }

    val sourceBadge: DataSourceBadge
        get() = runCatching { DataSourceBadge.valueOf(dataSource) }.getOrDefault(DataSourceBadge.DEMO)
}

@Serializable
data class InstrumentAnalysis(
    val symbol: String,
    val stanceName: String,
    val successChancePercent: Int,
    val riskRewardRatio: Double,
    val riskLevelName: String,
    val profitabilityScore: Int,
    val sentimentName: String,
    val sentimentScore: Double,
    val justification: String,
    val keyRisks: List<String>,
    val providerUsed: String,
    val isModelEstimate: Boolean = true,
    val isLiveAiResult: Boolean = false,
    val generatedAtEpochMs: Long = System.currentTimeMillis(),
    val verdictName: String = "",
    val confidenceLabel: String = "",
    val riskPercent: Int = 0,
    val suggestedAmountPln: Double = 0.0,
    val suggestedPositionPercent: Double = 0.0,
    val suggestedAmountLabel: String = "",
    val whyYes: String = "",
    val whyNot: String = "",
    val purpose: String = "",
    val whatToDo: String = "",
    val howToDo: String = ""
) {
    val stance: RecommendationStance
        get() = runCatching { RecommendationStance.valueOf(stanceName) }.getOrDefault(RecommendationStance.WATCH)

    val riskLevel: RiskLevel
        get() = runCatching { RiskLevel.valueOf(riskLevelName) }.getOrDefault(RiskLevel.MEDIUM)

    val sentiment: SentimentType
        get() = runCatching { SentimentType.valueOf(sentimentName) }.getOrDefault(SentimentType.NEUTRAL)

    /** Jawne TAK / NIE inwestować — starsze zapisane analizy wyprowadzają je z oceny. */
    val isYes: Boolean
        get() = when (verdictName.trim().uppercase()) {
            "TAK", "YES", "TRUE" -> true
            "NIE", "NO", "FALSE" -> false
            else -> stance == RecommendationStance.CONSIDER_BUY && riskLevel != RiskLevel.HIGH && successChancePercent >= 55
        }

    val verdictLabel: String
        get() = when (verdictName.trim().uppercase()) {
            "TAK", "YES", "TRUE" -> "TAK"
            "NIE", "NO", "FALSE" -> "NIE"
            else -> if (isYes) "TAK" else "NIE"
        }

    val effectiveConfidenceLabel: String
        get() = confidenceLabel.ifBlank {
            if (isYes) {
                if (successChancePercent >= 65) "Umiarkowane TAK" else "Ostrożne TAK"
            } else {
                if (successChancePercent >= 48) "Blisko progu (NIE)" else "Wyraźne NIE"
            }
        }

    val effectiveRiskPercent: Int
        get() = if (riskPercent in 5..95) riskPercent else when (riskLevel) {
            RiskLevel.LOW -> 28
            RiskLevel.MEDIUM -> 52
            RiskLevel.HIGH -> 76
        }

    val effectiveAmountLabel: String
        get() = suggestedAmountLabel.ifBlank {
            if (isYes && suggestedAmountPln > 0.0) {
                "${suggestedAmountPln.toInt()} PLN (${"%.1f".format(suggestedPositionPercent)}% kapitału, model 10 000 PLN)"
            } else if (isYes) {
                "Rozważ niewielką pozycję (1–5% kapitału) po potwierdzeniu sygnału"
            } else {
                "0 PLN — nie inwestuj teraz"
            }
        }
}

data class NewsArticle(
    val id: String,
    val title: String,
    val summary: String,
    val source: String,
    val url: String,
    val publishedAtEpochMs: Long,
    val relatedSymbols: List<String>,
    val sentiment: SentimentType,
    val sentimentScore: Double
)

enum class EmailDeliveryMode(val label: String) {
    INTENT("Aplikacja pocztowa (Intent)"),
    WEBHOOK_API("Bezpośrednio przez API / Webhook")
}

data class EmailSettings(
    val defaultRecipient: String = "",
    val mode: EmailDeliveryMode = EmailDeliveryMode.INTENT,
    val webhookUrl: String = "https://api.resend.com/emails",
    val fromAddress: String = "XTB Analizator <onboarding@resend.dev>",
    val hasApiKey: Boolean = false,
    val maskedApiKey: String = ""
)

data class MarketDataSettings(
    val hasFinnhubKey: Boolean = false,
    val maskedFinnhubKey: String = "",
    val hasTwelveDataKey: Boolean = false,
    val maskedTwelveDataKey: String = "",
    val hasAlphaVantageKey: Boolean = false,
    val maskedAlphaVantageKey: String = "",
    val useStooqForGpw: Boolean = true,
    val useGoogleNewsRss: Boolean = true
)

data class CompanyFinancialReport(val period: String, val values: Map<String, String>)
data class CompanyDividendRecord(val date: String, val amount: String, val currency: String)
data class CompanyResearchData(
    val description: String = "",
    val profile: Map<String, String> = emptyMap(),
    val metrics: Map<String, String> = emptyMap(),
    val incomeAnnual: List<CompanyFinancialReport> = emptyList(),
    val incomeQuarterly: List<CompanyFinancialReport> = emptyList(),
    val balanceAnnual: List<CompanyFinancialReport> = emptyList(),
    val balanceQuarterly: List<CompanyFinancialReport> = emptyList(),
    val cashflowAnnual: List<CompanyFinancialReport> = emptyList(),
    val cashflowQuarterly: List<CompanyFinancialReport> = emptyList(),
    val dividends: List<CompanyDividendRecord> = emptyList(),
    val recommendations: Map<String, String> = emptyMap(),
    val sources: List<String> = emptyList(),
    val errors: List<String> = emptyList()
)

data class AlertPreferences(
    val gpwOpenCloseEnabled: Boolean = true,
    val usOpenCloseEnabled: Boolean = true,
    val priceSignalAlertsEnabled: Boolean = true,
    val newsAlertsEnabled: Boolean = true,
    val minPriceChangePercentAlert: Double = 3.0
)

data class AlertHistoryItem(
    val id: String,
    val title: String,
    val message: String,
    val timestampEpochMs: Long,
    val typeLabel: String
)

data class MarketSessionState(
    val exchange: String,
    val isOpen: Boolean,
    val statusText: String,
    val nextEventText: String
)

object LegalConstants {
    const val SHORT_DISCLAIMER =
        "Wyłącznie analiza i szacunki modelu AI — nie stanowi porady inwestycyjnej ani nie składa zleceń."

    const val FULL_DISCLAIMER =
        "OSTRZEŻENIE O RYZYKU INWESTYCYJNYM\n\n" +
            "Wszystkie wskaźniki, procenty prawdopodobieństwa sukcesu, oceny ryzyka i opłacalności " +
            "prezentowane w aplikacji XTB Analizator są szacunkami modelu analitycznego / AI opartymi " +
            "na dostępnych danych historycznych, bieżących notowaniach oraz sentymencie mediów. " +
            "Nie stanowią one gwarancji przyszłych wyników ani rekomendacji inwestycyjnej w rozumieniu " +
            "przepisów prawa.\n\n" +
            "Aplikacja działa wyłącznie w trybie analityczno-informacyjnym i nie składa zleceń " +
            "w imieniu użytkownika. Handel instrumentami finansowymi (w tym akcjami, ETF-ami i CFD " +
            "dostępnymi w XTB) wiąże się z wysokim ryzykiem utraty części lub całości kapitału.\n\n" +
            "Uwaga techniczna: XTB zamknęło publiczne retailowe API xStation (xAPI) 14 marca 2025 r., " +
            "dlatego aplikacja korzysta z legalnych źródeł zewnętrznych (Finnhub, Stooq, publiczne kanały RSS)."
}
