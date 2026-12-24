package pl.xtbanalyzer.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import pl.xtbanalyzer.app.domain.model.AiProtocol
import pl.xtbanalyzer.app.domain.model.AiProviderConfig
import pl.xtbanalyzer.app.domain.model.AiProviderType
import pl.xtbanalyzer.app.domain.model.InstrumentAnalysis
import pl.xtbanalyzer.app.domain.model.MarketInstrument
import pl.xtbanalyzer.app.domain.model.NewsArticle
import pl.xtbanalyzer.app.domain.model.RecommendationStance
import pl.xtbanalyzer.app.domain.model.RiskLevel
import pl.xtbanalyzer.app.domain.model.SentimentType
import pl.xtbanalyzer.app.security.SecretSanitizer
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Serializable
private data class ChatMessage(val role: String, val content: String)

@Serializable
private data class OpenAiChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double = 0.25,
    val max_tokens: Int = 700
)

@Serializable
private data class AnthropicRequest(
    val model: String,
    val max_tokens: Int = 700,
    val system: String,
    val messages: List<ChatMessage>
)

@Serializable
private data class AiAnalysisJsonPayload(
    val stance: String = "WATCH",
    val successChancePercent: Int = 55,
    val riskRewardRatio: Double = 1.4,
    val profitabilityScore: Int = 58,
    val riskLevel: String = "MEDIUM",
    val justification: String = "",
    val keyRisks: List<String> = emptyList()
)

/**
 * Uniwersalny klient obsługujący wszystkich 11 dostawców AI:
 * OpenAI, DeepSeek, Groq, Google (Gemini), Ollama, LM Studio,
 * Anthropic (Claude), Azure OpenAI, Azure AI, NVIDIA (klucze nvapi-), Mistral.
 */
class AiProviderClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun answerQuestion(
        config: AiProviderConfig,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String
    ): String = withContext(Dispatchers.IO) {
        sendPrompt(config, apiKey, systemPrompt, userPrompt)
    }

    fun normalizeBaseUrl(type: AiProviderType, rawEndpoint: String): String {
        var base = rawEndpoint.trim().trimEnd('/')
        base = base.replace(Regex("/chat/completions$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("/messages$", RegexOption.IGNORE_CASE), "")
        if (type.protocol != AiProtocol.AZURE_AI_INFERENCE) {
            base = base.replace(Regex("/models$", RegexOption.IGNORE_CASE), "")
        }
        base = base.trimEnd('/')
        when (type) {
            AiProviderType.GROQ -> {
                if (base.equals("https://api.groq.com", ignoreCase = true)) base += "/openai/v1"
                else if (base.equals("https://api.groq.com/openai", ignoreCase = true)) base += "/v1"
            }
            AiProviderType.GOOGLE_GEMINI -> {
                if (base.equals("https://generativelanguage.googleapis.com", ignoreCase = true)) base += "/v1beta/openai"
                else if (base.equals("https://generativelanguage.googleapis.com/v1beta", ignoreCase = true)) base += "/openai"
            }
            AiProviderType.OPENAI, AiProviderType.DEEPSEEK, AiProviderType.ANTHROPIC,
            AiProviderType.NVIDIA, AiProviderType.MISTRAL, AiProviderType.OLLAMA, AiProviderType.LM_STUDIO -> {
                if (base.isNotBlank() && !Regex("/v\\d+$", RegexOption.IGNORE_CASE).containsMatchIn(base) &&
                    !Regex("/openai$", RegexOption.IGNORE_CASE).containsMatchIn(base)
                ) {
                    base += "/v1"
                }
            }
            else -> Unit
        }
        return base
    }

    suspend fun fetchAvailableModels(config: AiProviderConfig, apiKey: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (config.type.requiresApiKey && apiKey.isBlank()) {
                    throw IllegalArgumentException("Najpierw wpisz klucz API dla ${config.type.displayName}.")
                }
                val base = normalizeBaseUrl(config.type, config.endpoint)
                if (base.isBlank()) throw IllegalArgumentException("Uzupełnij adres endpointu API.")

                fun execGet(url: String): String {
                    val rb = Request.Builder().url(url).get()
                    when (config.type.protocol) {
                        AiProtocol.ANTHROPIC_MESSAGES -> {
                            rb.header("x-api-key", apiKey).header("anthropic-version", "2023-06-01")
                        }
                        AiProtocol.AZURE_OPENAI, AiProtocol.AZURE_AI_INFERENCE -> {
                            rb.header("api-key", apiKey)
                        }
                        AiProtocol.OPENAI_COMPATIBLE -> {
                            if (apiKey.isNotBlank()) rb.header("Authorization", "Bearer $apiKey")
                        }
                    }
                    httpClient.newCall(rb.build()).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("HTTP ${resp.code}: ${SecretSanitizer.sanitize(body)}")
                        }
                        return body
                    }
                }

                val ver = config.model.ifBlank { "2024-10-21" }
                val rawBody = when (config.type.protocol) {
                    AiProtocol.AZURE_OPENAI -> runCatching {
                        execGet("$base/openai/deployments?api-version=$ver")
                    }.getOrElse {
                        execGet("$base/openai/models?api-version=$ver")
                    }
                    AiProtocol.AZURE_AI_INFERENCE -> execGet("$base/info")
                    else -> execGet("$base/models")
                }

                val root = json.parseToJsonElement(rawBody).jsonObject
                val ids = mutableSetOf<String>()
                root["data"]?.jsonArray?.forEach { el ->
                    val o = el.jsonObject
                    val id = o["id"]?.jsonPrimitive?.content
                        ?: o["model"]?.jsonPrimitive?.content
                        ?: o["name"]?.jsonPrimitive?.content
                    if (!id.isNullOrBlank()) ids.add(id)
                }
                root["models"]?.jsonArray?.forEach { el ->
                    val o = el.jsonObject
                    val id = o["id"]?.jsonPrimitive?.content ?: o["name"]?.jsonPrimitive?.content
                    if (!id.isNullOrBlank()) ids.add(id)
                }
                root["model_name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let { ids.add(it) }
                ids.sortedBy { it.lowercase() }
            }.recoverCatching { err ->
                throw IllegalStateException(SecretSanitizer.sanitize(err.message))
            }
        }

    suspend fun testConnection(config: AiProviderConfig, apiKey: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (config.type.requiresApiKey && apiKey.isBlank()) {
                    throw IllegalArgumentException("Brak klucza API dla ${config.type.displayName}.")
                }
                val reply = sendPrompt(
                    config = config,
                    apiKey = apiKey,
                    systemPrompt = "Odpowiedz wyłącznie jednym słowem: OK",
                    userPrompt = "Test połączenia."
                )
                "Połączenie działa (${config.type.displayName}): ${reply.take(40)}"
            }.recoverCatching { err ->
                throw IllegalStateException(SecretSanitizer.sanitize(err.message))
            }
        }

    suspend fun analyzeInstrument(
        instrument: MarketInstrument,
        relatedNews: List<NewsArticle>,
        config: AiProviderConfig,
        apiKey: String
    ): Result<InstrumentAnalysis> = withContext(Dispatchers.IO) {
        runCatching {
            val avgSentiment = if (relatedNews.isEmpty()) 0.0 else relatedNews.map { it.sentimentScore }.average()
            val sentimentType = when {
                avgSentiment >= 0.16 -> SentimentType.POSITIVE
                avgSentiment <= -0.16 -> SentimentType.NEGATIVE
                else -> SentimentType.NEUTRAL
            }

            if (config.type.requiresApiKey && apiKey.isBlank()) {
                throw IllegalStateException("Skonfiguruj klucz API dla ${config.type.displayName} w Ustawieniach.")
            }

            val newsContext = if (relatedNews.isEmpty()) {
                "Brak świeżych nagłówków dla symbolu."
            } else {
                relatedNews.take(5).joinToString("\n") {
                    "- [${it.sentiment.label}] ${it.title} (${it.source})"
                }
            }

            val systemPrompt = """
                Jesteś ostrożnym analitykiem rynków finansowych działającym w aplikacji informacyjnej (nie składasz zleceń i nie gwarantujesz zysku).
                Oceń instrument wyłącznie jako szacunek modelu w języku polskim.
                Zwróć WYŁĄCZNIE poprawny obiekt JSON bez markdownu, o dokładnie takich polach:
                {
                  "stance": "CONSIDER_BUY" | "WATCH" | "CAUTION",
                  "successChancePercent": liczba całkowita 15..82,
                  "riskRewardRatio": liczba zmiennoprzecinkowa 0.4..4.0,
                  "profitabilityScore": liczba całkowita 10..95,
                  "riskLevel": "LOW" | "MEDIUM" | "HIGH",
                  "justification": "zwięzłe uzasadnienie po polsku (2-3 zdania oparte na danych i sentymencie)",
                  "keyRisks": ["ryzyko 1", "ryzyko 2", "ryzyko 3"]
                }
            """.trimIndent()

            val userPrompt = """
                Instrument: ${instrument.name} (${instrument.xtbSymbol}, waluta: ${instrument.currency})
                Cena: ${instrument.lastPrice} | Zmiana dzienna: ${instrument.changePercent}% | Źródło: ${instrument.sourceBadge.label}
                Średni sentyment mediów: ${sentimentType.label} (${"%.2f".format(avgSentiment)})
                Wiadomości:
                $newsContext
            """.trimIndent()

            val rawText = sendPrompt(config, apiKey, systemPrompt, userPrompt)
            val parsed = parseAnalysisJson(rawText)

            InstrumentAnalysis(
                symbol = instrument.symbol,
                stanceName = parseStance(parsed.stance).name,
                successChancePercent = parsed.successChancePercent.coerceIn(15, 82),
                riskRewardRatio = parsed.riskRewardRatio.coerceIn(0.4, 4.0).let { (it * 100.0).roundToLong() / 100.0 },
                riskLevelName = parseRisk(parsed.riskLevel).name,
                profitabilityScore = parsed.profitabilityScore.coerceIn(10, 95),
                sentimentName = sentimentType.name,
                sentimentScore = avgSentiment,
                justification = parsed.justification.ifBlank {
                    "Szacunek modelu wygenerowany na podstawie bieżącej zmiany ceny i sentymentu mediów."
                },
                keyRisks = parsed.keyRisks.ifEmpty {
                    listOf("Zmienność rynkowa", "Ryzyko makroekonomiczne", "Brak gwarancji realizacji scenariusza")
                },
                providerUsed = "${config.type.displayName} (${config.model})",
                isModelEstimate = true,
                isLiveAiResult = true,
                generatedAtEpochMs = System.currentTimeMillis()
            )
        }.recoverCatching { err ->
            throw IllegalStateException(SecretSanitizer.sanitize(err.message))
        }
    }

    /**
     * Szybka lokalna heurystyka (zawsze oznaczona jako szacunek wstępny bez live AI),
     * wykorzystywana na starcie zanim użytkownik uruchomi zapytanie do dostawcy AI.
     */
    fun buildLocalBaselineEstimate(
        instrument: MarketInstrument,
        relatedNews: List<NewsArticle>
    ): InstrumentAnalysis {
        val avgSentiment = if (relatedNews.isEmpty()) {
            when {
                instrument.changePercent > 1.5 -> 0.25
                instrument.changePercent < -1.5 -> -0.25
                else -> 0.05
            }
        } else {
            relatedNews.map { it.sentimentScore }.average()
        }

        val sentiment = when {
            avgSentiment >= 0.16 -> SentimentType.POSITIVE
            avgSentiment <= -0.16 -> SentimentType.NEGATIVE
            else -> SentimentType.NEUTRAL
        }

        val volatilityRisk = abs(instrument.changePercent)
        val riskLevel = when {
            instrument.symbol == "CSPX.UK" || instrument.symbol == "GLD" -> RiskLevel.LOW
            volatilityRisk >= 2.8 || instrument.symbol == "TSLA" -> RiskLevel.HIGH
            else -> RiskLevel.MEDIUM
        }

        val baseChance = 50 + (avgSentiment * 18).roundToInt() +
            when (riskLevel) {
                RiskLevel.LOW -> 8
                RiskLevel.MEDIUM -> 2
                RiskLevel.HIGH -> -7
            } +
            (instrument.changePercent * 1.1).roundToInt().coerceIn(-6, 6)
        val chance = baseChance.coerceIn(28, 76)

        val rr = when (riskLevel) {
            RiskLevel.LOW -> 1.9 + (avgSentiment * 0.4)
            RiskLevel.MEDIUM -> 1.6 + (avgSentiment * 0.5)
            RiskLevel.HIGH -> 1.3 + (avgSentiment * 0.6)
        }.coerceIn(0.8, 3.1).let { (it * 100.0).roundToLong() / 100.0 }

        val profitability = (chance * 0.65 + rr * 14.0).roundToInt().coerceIn(22, 88)
        val stance = when {
            chance >= 60 && riskLevel != RiskLevel.HIGH -> RecommendationStance.CONSIDER_BUY
            chance <= 43 || riskLevel == RiskLevel.HIGH -> RecommendationStance.CAUTION
            else -> RecommendationStance.WATCH
        }

        val justification = buildString {
            append("Wstępny szacunek heurystyczny oparty na dziennej zmianie (${formatSigned(instrument.changePercent)}%) ")
            append("oraz sentymencie mediów: ${sentiment.label.lowercase()}. ")
            append("Kliknij „Analizuj AI”, aby wygenerować pogłębioną ocenę przez aktywnego dostawcę AI.")
        }

        val risks = when (riskLevel) {
            RiskLevel.LOW -> listOf(
                "Ryzyko walutowe (USD/PLN) dla inwestora z Polski",
                "Możliwa korekta szerokiego rynku przy zmianie stóp procentowych"
            )
            RiskLevel.MEDIUM -> listOf(
                "Wrażliwość wyceny na publikacje wyników kwartalnych",
                "Zmienność sektora i niepewność makroekonomiczna"
            )
            RiskLevel.HIGH -> listOf(
                "Podwyższona zmienność intraday (szersze wahania ceny)",
                "Ryzyko gwałtownej reakcji na negatywne wiadomości medialne",
                "Zwiększone ryzyko obsunięcia kapitału w krótkim horyzoncie"
            )
        }

        return InstrumentAnalysis(
            symbol = instrument.symbol,
            stanceName = stance.name,
            successChancePercent = chance,
            riskRewardRatio = rr,
            riskLevelName = riskLevel.name,
            profitabilityScore = profitability,
            sentimentName = sentiment.name,
            sentimentScore = avgSentiment,
            justification = justification,
            keyRisks = risks,
            providerUsed = "Szacunek lokalny (kliknij Analizuj AI)",
            isModelEstimate = true,
            isLiveAiResult = false
        )
    }

    private fun sendPrompt(
        config: AiProviderConfig,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String
    ): String {
        val base = normalizeBaseUrl(config.type, config.endpoint)
        val requestBuilder = Request.Builder()

        when (config.type.protocol) {
            AiProtocol.OPENAI_COMPATIBLE -> {
                if (config.model.isBlank()) {
                    throw IllegalArgumentException("Brak wybranego modelu dla ${config.type.displayName}. Kliknij „Pobierz modele” i wybierz 1 model.")
                }
                val url = "$base/chat/completions"
                val payload = json.encodeToString(
                    OpenAiChatRequest(
                        model = config.model,
                        messages = listOf(
                            ChatMessage("system", systemPrompt),
                            ChatMessage("user", userPrompt)
                        )
                    )
                )
                requestBuilder.url(url).post(payload.toRequestBody(jsonMediaType))
                if (apiKey.isNotBlank()) {
                    requestBuilder.header("Authorization", "Bearer $apiKey")
                }
            }

            AiProtocol.ANTHROPIC_MESSAGES -> {
                if (config.model.isBlank()) {
                    throw IllegalArgumentException("Brak wybranego modelu dla Anthropic. Kliknij „Pobierz modele” i wybierz 1 model.")
                }
                val url = "$base/messages"
                val payload = json.encodeToString(
                    AnthropicRequest(
                        model = config.model,
                        system = systemPrompt,
                        messages = listOf(ChatMessage("user", userPrompt))
                    )
                )
                requestBuilder.url(url)
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .post(payload.toRequestBody(jsonMediaType))
            }

            AiProtocol.AZURE_OPENAI -> {
                val deployment = config.deploymentName.ifBlank {
                    throw IllegalArgumentException("Uzupełnij lub wybierz wdrożenie (deployment) dla Azure OpenAI.")
                }
                val apiVersion = config.model.ifBlank { "2024-10-21" }
                val url = "$base/openai/deployments/$deployment/chat/completions?api-version=$apiVersion"
                val payload = json.encodeToString(
                    OpenAiChatRequest(
                        model = deployment,
                        messages = listOf(
                            ChatMessage("system", systemPrompt),
                            ChatMessage("user", userPrompt)
                        )
                    )
                )
                requestBuilder.url(url)
                    .header("api-key", apiKey)
                    .post(payload.toRequestBody(jsonMediaType))
            }

            AiProtocol.AZURE_AI_INFERENCE -> {
                if (config.model.isBlank()) {
                    throw IllegalArgumentException("Brak wybranego modelu dla Azure AI. Wpisz lub pobierz model.")
                }
                val url = "$base/chat/completions"
                val payload = json.encodeToString(
                    OpenAiChatRequest(
                        model = config.model,
                        messages = listOf(
                            ChatMessage("system", systemPrompt),
                            ChatMessage("user", userPrompt)
                        )
                    )
                )
                requestBuilder.url(url)
                    .header("api-key", apiKey)
                    .post(payload.toRequestBody(jsonMediaType))
            }
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val clean = SecretSanitizer.sanitize(rawBody)
                if (response.code == 404 || clean.contains("model_not_found", ignoreCase = true) || clean.contains("does not exist", ignoreCase = true)) {
                    throw IllegalStateException("Model „${config.model}” nie istnieje lub brak dostępu. Otwórz Ustawienia -> Ustaw -> Pobierz modele i wybierz dostępny model. ($clean)")
                }
                throw IllegalStateException("Błąd HTTP ${response.code} z ${config.type.displayName}: $clean")
            }
            val root = json.parseToJsonElement(rawBody).jsonObject
            return when (config.type.protocol) {
                AiProtocol.ANTHROPIC_MESSAGES -> {
                    root["content"]?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("text")?.jsonPrimitive?.content
                        ?: throw IllegalStateException("Brak treści odpowiedzi od Anthropic.")
                }
                else -> {
                    root["choices"]?.jsonArray?.firstOrNull()
                        ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
                        ?: throw IllegalStateException("Brak treści odpowiedzi od ${config.type.displayName}.")
                }
            }
        }
    }

    private fun parseAnalysisJson(raw: String): AiAnalysisJsonPayload {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        val cleaned = if (start >= 0 && end > start) raw.substring(start, end + 1) else raw
        return runCatching { json.decodeFromString<AiAnalysisJsonPayload>(cleaned) }
            .getOrElse {
                AiAnalysisJsonPayload(
                    justification = SecretSanitizer.sanitize(raw).take(260),
                    keyRisks = listOf("Model zwrócił odpowiedź w niestandardowym formacie — traktuj wynik orientacyjnie.")
                )
            }
    }

    private fun parseStance(raw: String): RecommendationStance = when (raw.uppercase()) {
        "CONSIDER_BUY", "BUY" -> RecommendationStance.CONSIDER_BUY
        "CAUTION", "AVOID", "SELL" -> RecommendationStance.CAUTION
        else -> RecommendationStance.WATCH
    }

    private fun parseRisk(raw: String): RiskLevel = when (raw.uppercase()) {
        "LOW" -> RiskLevel.LOW
        "HIGH" -> RiskLevel.HIGH
        else -> RiskLevel.MEDIUM
    }

    private fun formatSigned(value: Double): String =
        if (value >= 0) "+${"%.2f".format(value)}" else "%.2f".format(value)
}
