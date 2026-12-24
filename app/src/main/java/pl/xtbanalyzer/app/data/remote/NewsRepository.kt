package pl.xtbanalyzer.app.data.remote

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import pl.xtbanalyzer.app.domain.model.NewsArticle
import pl.xtbanalyzer.app.domain.model.SentimentType
import java.io.StringReader
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@Serializable
private data class FinnhubNewsDto(
    val id: Long = 0L,
    val headline: String = "",
    val summary: String = "",
    val source: String = "",
    val url: String = "",
    val datetime: Long = 0L,
    val related: String = ""
)

/**
 * Pobiera legalne wiadomości finansowe z:
 * 1) Finnhub `/news?category=general` i `/company-news` (jeśli podano klucz API)
 * 2) Publicznego kanału Google News RSS (PL/EN, bez klucza API)
 * Ocenia wstępny sentyment leksykalnie (PL + EN) przed opcjonalną analizą AI.
 */
class NewsRepository(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {
    suspend fun fetchNews(
        watchedSymbols: Set<String>,
        finnhubKey: String,
        useGoogleRss: Boolean
    ): List<NewsArticle> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<NewsArticle>()

        if (finnhubKey.isNotBlank()) {
            runCatching { collected.addAll(fetchFinnhubMarketNews(finnhubKey)) }
            watchedSymbols.filter { !it.endsWith(".PL") && !it.endsWith(".UK") }.take(3).forEach { sym ->
                runCatching { collected.addAll(fetchFinnhubCompanyNews(sym, finnhubKey)) }
            }
        }

        if (useGoogleRss) {
            runCatching { collected.addAll(fetchGoogleNewsRss("giełda OR akcje OR GPW OR XTB OR Wall Street")) }
            val keyQuery = watchedSymbols.take(3).joinToString(" OR ") { it.substringBefore(".") }
            if (keyQuery.isNotBlank()) {
                runCatching { collected.addAll(fetchGoogleNewsRss("$keyQuery stock OR akcje")) }
            }
        }

        if (collected.isEmpty()) {
            demoNewsFallback()
        } else {
            collected
                .distinctBy { it.title.lowercase(Locale.ROOT).take(60) }
                .sortedByDescending { it.publishedAtEpochMs }
                .take(30)
        }
    }

    private fun fetchFinnhubMarketNews(apiKey: String): List<NewsArticle> {
        val url = "https://finnhub.io/api/v1/news?category=general&token=$apiKey"
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            val items = json.decodeFromString<List<FinnhubNewsDto>>(body)
            return items.take(12).map { dto -> mapFinnhubDto(dto, emptyList()) }
        }
    }

    private fun fetchFinnhubCompanyNews(symbol: String, apiKey: String): List<NewsArticle> {
        val to = LocalDate.now()
        val from = to.minusDays(5)
        val url = "https://finnhub.io/api/v1/company-news?symbol=${URLEncoder.encode(symbol, "UTF-8")}&from=$from&to=$to&token=$apiKey"
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string().orEmpty()
            val items = json.decodeFromString<List<FinnhubNewsDto>>(body)
            return items.take(4).map { dto -> mapFinnhubDto(dto, listOf(symbol)) }
        }
    }

    private fun mapFinnhubDto(dto: FinnhubNewsDto, fallbackSymbols: List<String>): NewsArticle {
        val text = "${dto.headline} ${dto.summary}"
        val (sentiment, score) = analyzeSentiment(text)
        val symbols = (dto.related.split(",").map { it.trim() }.filter { it.isNotBlank() } + fallbackSymbols).distinct()
        return NewsArticle(
            id = "fh_${dto.id}_${dto.headline.hashCode()}",
            title = dto.headline,
            summary = dto.summary.ifBlank { "Kliknij lub otwórz link źródłowy, aby przeczytać pełną depeszę." },
            source = dto.source.ifBlank { "Finnhub" },
            url = dto.url,
            publishedAtEpochMs = if (dto.datetime > 0L) dto.datetime * 1000L else System.currentTimeMillis(),
            relatedSymbols = symbols.ifEmpty { detectSymbols(text) },
            sentiment = sentiment,
            sentimentScore = score
        )
    }

    private fun fetchGoogleNewsRss(query: String): List<NewsArticle> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://news.google.com/rss/search?q=$encoded&hl=pl&gl=PL&ceid=PL:pl"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 XTBAnalizator/1.0")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val xml = resp.body?.string().orEmpty()
            return parseRss(xml).take(12)
        }
    }

    private fun parseRss(xmlContent: String): List<NewsArticle> {
        val articles = mutableListOf<NewsArticle>()
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xmlContent))
        var event = parser.eventType
        var insideItem = false
        var title = ""
        var link = ""
        var source = "Google News"
        var pubDate = ""
        var desc = ""

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "item" -> {
                        insideItem = true
                        title = ""; link = ""; source = "Google News"; pubDate = ""; desc = ""
                    }
                    "title" -> if (insideItem) title = parser.nextText().trim()
                    "link" -> if (insideItem) link = parser.nextText().trim()
                    "source" -> if (insideItem) source = parser.nextText().trim()
                    "pubDate" -> if (insideItem) pubDate = parser.nextText().trim()
                    "description" -> if (insideItem) desc = parser.nextText().replace(Regex("<[^>]+>"), "").trim()
                }
                XmlPullParser.END_TAG -> if (parser.name == "item" && insideItem) {
                    insideItem = false
                    if (title.isNotBlank()) {
                        val cleanedTitle = title.substringBeforeLast(" - ").ifBlank { title }
                        val (sentiment, score) = analyzeSentiment("$cleanedTitle $desc")
                        val epoch = runCatching {
                            ZonedDateTime.parse(pubDate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                        }.getOrDefault(System.currentTimeMillis())
                        articles.add(
                            NewsArticle(
                                id = "rss_${cleanedTitle.hashCode()}_$epoch",
                                title = cleanedTitle,
                                summary = desc.take(240).ifBlank { "Wiadomość pobrana z publicznego kanału RSS." },
                                source = source.ifBlank { "Media finansowe" },
                                url = link,
                                publishedAtEpochMs = epoch,
                                relatedSymbols = detectSymbols("$cleanedTitle $desc"),
                                sentiment = sentiment,
                                sentimentScore = score
                            )
                        )
                    }
                }
            }
            event = parser.next()
        }
        return articles
    }

    private fun detectSymbols(text: String): List<String> {
        val upper = text.uppercase(Locale.ROOT)
        val matches = mutableListOf<String>()
        if ("NVIDIA" in upper || "NVDA" in upper) matches.add("NVDA")
        if ("APPLE" in upper || "AAPL" in upper) matches.add("AAPL")
        if ("MICROSOFT" in upper || "MSFT" in upper) matches.add("MSFT")
        if ("TESLA" in upper || "TSLA" in upper) matches.add("TSLA")
        if ("CD PROJEKT" in upper || "CDR" in upper) matches.add("CDR.PL")
        if ("PKO" in upper) matches.add("PKO.PL")
        if ("ORLEN" in upper || "PKN" in upper) matches.add("PKN.PL")
        if ("S&P" in upper || "SP500" in upper) matches.add("CSPX.UK")
        if ("ZŁOTO" in upper || "GOLD" in upper) matches.add("GLD")
        return matches.distinct()
    }

    fun analyzeSentiment(text: String): Pair<SentimentType, Double> {
        val lower = text.lowercase(Locale.ROOT)
        val positiveWords = listOf(
            "wzrost", "zysk", "rekord", "przebija", "lepsze", "optymizm", "kupuj", "rekomendacja",
            "dywidenda", "awansu", "sukces", "rally", "surge", "beat", "growth", "profit",
            "upgrade", "bullish", "record", "gain", "strong", "boost"
        )
        val negativeWords = listOf(
            "spadek", "strata", "ryzyko", "kryzys", "kara", "pozew", "gorsze", "wyprzedaż",
            "obniża", "recesja", "wojna", "cła", "crash", "drop", "loss", "downgrade",
            "bearish", "miss", "warning", "lawsuit", "selloff", "weak", "cut"
        )
        val pos = positiveWords.count { it in lower }
        val neg = negativeWords.count { it in lower }
        val raw = (pos - neg).toDouble() / (pos + neg + 2.0)
        val clamped = raw.coerceIn(-1.0, 1.0)
        val type = when {
            clamped >= 0.16 -> SentimentType.POSITIVE
            clamped <= -0.16 -> SentimentType.NEGATIVE
            else -> SentimentType.NEUTRAL
        }
        return type to (if (abs(clamped) < 0.01) 0.0 else clamped)
    }

    fun demoNewsFallback(): List<NewsArticle> {
        val now = System.currentTimeMillis()
        return listOf(
            NewsArticle(
                id = "demo_1",
                title = "Silny popyt na układy AI utrzymuje wysoką dynamikę przychodów w sektorze półprzewodników",
                summary = "Dane branżowe wskazują na dalsze nakłady kapitałowe centrów danych, ale wysoka wycena zwiększa wrażliwość na realizację zysków.",
                source = "Podsumowanie demo",
                url = "",
                publishedAtEpochMs = now - 25 * 60_000L,
                relatedSymbols = listOf("NVDA", "MSFT"),
                sentiment = SentimentType.POSITIVE,
                sentimentScore = 0.42
            ),
            NewsArticle(
                id = "demo_2",
                title = "CD PROJEKT zwiększa tempo prac nad kolejnymi projektami — rynek wycenia ryzyko harmonogramu",
                summary = "Inwestorzy śledzą raporty kwartalne i koszty produkcji przed kolejnymi aktualizacjami wydawniczymi na GPW.",
                source = "Podsumowanie demo",
                url = "",
                publishedAtEpochMs = now - 95 * 60_000L,
                relatedSymbols = listOf("CDR.PL"),
                sentiment = SentimentType.NEUTRAL,
                sentimentScore = 0.08
            ),
            NewsArticle(
                id = "demo_3",
                title = "Wyższa zmienność na akcjach Tesli po słabszych prognozach marż w krótkim terminie",
                summary = "Analitycy zwracają uwagę na presję cenową na rynku EV oraz podwyższone ryzyko korekty.",
                source = "Podsumowanie demo",
                url = "",
                publishedAtEpochMs = now - 160 * 60_000L,
                relatedSymbols = listOf("TSLA"),
                sentiment = SentimentType.NEGATIVE,
                sentimentScore = -0.45
            ),
            NewsArticle(
                id = "demo_4",
                title = "Złoto utrzymuje trend wzrostowy w otoczeniu niepewności geopolitycznej i oczekiwanych decyzji banków centralnych",
                summary = "Fundusze ETF oparte o złoto notują stabilny napływ kapitału jako element dywersyfikacji ryzyka.",
                source = "Podsumowanie demo",
                url = "",
                publishedAtEpochMs = now - 240 * 60_000L,
                relatedSymbols = listOf("GLD"),
                sentiment = SentimentType.POSITIVE,
                sentimentScore = 0.35
            )
        )
    }
}
