package pl.xtbanalyzer.app.data.remote

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import pl.xtbanalyzer.app.domain.model.EmailSettings
import pl.xtbanalyzer.app.domain.model.InstrumentAnalysis
import pl.xtbanalyzer.app.domain.model.LegalConstants
import pl.xtbanalyzer.app.domain.model.MarketInstrument
import pl.xtbanalyzer.app.domain.model.NewsArticle
import pl.xtbanalyzer.app.security.SecretSanitizer
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

@Serializable
private data class ResendEmailPayload(
    val from: String,
    val to: List<String>,
    val subject: String,
    val text: String
)

/**
 * Wysyłka raportów e-mail w dwóch trybach:
 * 1) Intent systemowy (działa od razu bez kluczy API — otwiera aplikację pocztową użytkownika)
 * 2) Bezpośredni HTTPS API / Webhook (np. Resend https://api.resend.com/emails lub własny backend)
 */
class EmailSender(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    fun buildReportBody(
        instruments: List<MarketInstrument>,
        analyses: Map<String, InstrumentAnalysis>,
        news: List<NewsArticle>,
        includeRecommendations: Boolean,
        includeRiskDetails: Boolean,
        includeNews: Boolean
    ): String = buildString {
        val timestamp = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
        appendLine("RAPORT XTB ANALIZATOR ($timestamp)")
        appendLine("======================================")
        appendLine()

        if (instruments.isNotEmpty() && (includeRecommendations || includeRiskDetails)) {
            appendLine("ANALIZA INSTRUMENTÓW (SZACUNKI MODELU):")
            appendLine()
            instruments.forEach { inst ->
                val a = analyses[inst.symbol]
                val sign = if (inst.changePercent >= 0) "+" else ""
                appendLine("• ${inst.name} (${inst.xtbSymbol})")
                appendLine("  Cena: ${inst.lastPrice} ${inst.currency} ($sign${"%.2f".format(inst.changePercent)}%) | Źródło: ${inst.sourceBadge.label}")
                if (a != null) {
                    if (includeRecommendations) {
                        appendLine("  DECYZJA AI: ${a.verdictLabel} — ${if (a.isYes) "inwestować (ostrożnie)" else "nie inwestować teraz"} | ${a.effectiveConfidenceLabel}")
                        appendLine("  ILE: ${a.effectiveAmountLabel}")
                        appendLine("  Ocena: ${a.stance.label} | Szansa powodzenia (szacunek): ${a.successChancePercent}% | Ryzyko: ${a.effectiveRiskPercent}%")
                        appendLine("  Opłacalność (Zysk/Ryzyko): 1:${"%.2f".format(a.riskRewardRatio)} (indeks ${a.profitabilityScore}/100)")
                        appendLine("  Dlaczego TAK: ${a.whyYes.ifBlank { a.justification }}")
                        appendLine("  Dlaczego NIE / na co uważać: ${a.whyNot.ifBlank { a.justification }}")
                        appendLine("  Po co: ${a.purpose}")
                        appendLine("  Co zrobić: ${a.whatToDo}")
                        appendLine("  Jak: ${a.howToDo}")
                    }
                    if (includeRiskDetails) {
                        appendLine("  Ryzyko: ${a.riskLevel.label} | Sentyment mediów: ${a.sentiment.label}")
                        appendLine("  Uzasadnienie: ${a.justification}")
                        a.keyRisks.forEach { r -> appendLine("  • $r") }
                    }
                    appendLine("  Źródło oceny: ${a.providerUsed}")
                }
                appendLine()
            }
        }

        if (includeNews && news.isNotEmpty()) {
            appendLine("WYBRANE WIADOMOŚCI I SENTYMENT:")
            appendLine()
            news.take(5).forEach { n ->
                appendLine("• [${n.sentiment.label}] ${n.title} (${n.source})")
                if (n.url.isNotBlank()) appendLine("  ${n.url}")
            }
            appendLine()
        }

        appendLine("--------------------------------------")
        appendLine(LegalConstants.FULL_DISCLAIMER)
    }

    fun openEmailIntent(
        context: Context,
        recipient: String,
        subject: String,
        body: String
    ): Result<String> = runCatching {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient.trim()))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Wybierz aplikację pocztową").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        "Otwarto aplikację pocztową z gotowym raportem."
    }.recoverCatching {
        throw IllegalStateException("Nie znaleziono aplikacji pocztowej na urządzeniu.")
    }

    suspend fun sendViaWebhookApi(
        settings: EmailSettings,
        apiKey: String,
        recipient: String,
        subject: String,
        body: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = settings.webhookUrl.trim()
            if (!url.startsWith("https://")) {
                throw IllegalArgumentException("Adres API/Webhook musi zaczynać się od https://")
            }
            if (apiKey.isBlank()) {
                throw IllegalArgumentException("Brak klucza API e-mail. Skonfiguruj go w Ustawieniach lub wybierz tryb Intent.")
            }

            val payload = json.encodeToString(
                ResendEmailPayload(
                    from = settings.fromAddress,
                    to = listOf(recipient.trim()),
                    subject = subject,
                    text = body
                )
            )
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val errText = SecretSanitizer.sanitize(resp.body?.string())
                    throw IllegalStateException("Wysyłka nie powiodła się (HTTP ${resp.code}): $errText")
                }
                "Raport wysłany na adres ${recipient.trim()}."
            }
        }.recoverCatching { err ->
            throw IllegalStateException(SecretSanitizer.sanitize(err.message))
        }
    }
}
