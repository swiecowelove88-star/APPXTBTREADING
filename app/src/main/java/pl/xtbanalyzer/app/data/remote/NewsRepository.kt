package pl.xtbanalyzer.app.data.remote

import android.util.Xml
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import pl.xtbanalyzer.app.domain.model.NewsArticle
import pl.xtbanalyzer.app.domain.model.SentimentType
import pl.xtbanalyzer.app.security.SecretSanitizer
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

data class NewsRiskCategory(
    val name: String,
    val hits: Int,
    val example: String
)

data class NewsRiskReport(
    val query: String,
    val score: Int,
    val level: String,
    val avgSentiment: Double,
    val sourcesCount: Int,
    val catalystsCount: Int,
    val categories: List<NewsRiskCategory>,
    val summary: String
)

data class NewsSearchResult(
    val articles: List<NewsArticle>,
    val sourcesUsed: List<String>,
    val errors: List<String>,
    val riskReport: NewsRiskReport? = null
)

/**
 * Ulepszona wyszukiwarka informacji finansowych (Multi-Source):
 * 1) Finnhub `/news?category=general` i `/company-news` (gdy podano klucz)
 * 2) Google News RSS PL (`hl=pl&gl=PL`) — dla zapytań użytkownika i obserwowanych symboli
 * 3) Google News RSS EN (`hl=en-US&gl=US`) — wiadomości globalne USA/FX/AI
 * 4) Yahoo Finance RSS — nagłówki spółkowe dla symboli US
 * Nie ukrywa błędów: zwraca listę działających źródeł i ewentualne komunikaty diagnostyczne.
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
    ): List<NewsArticle> = searchNews(
        query = "",
        watchedSymbols = watchedSymbols,
        finnhubKey = finnhubKey,
        useGoogleRss = useGoogleRss
    ).articles

    suspend fun searchNews(
        query: String,
        watchedSymbols: Set<String>,
        finnhubKey: String,
        useGoogleRss: Boolean
    ): NewsSearchResult = withContext(Dispatchers.IO) {
        val collected = mutableListOf<NewsArticle>()
        val sourcesUsed = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val cleanQuery = query.trim()

        if (finnhubKey.isNotBlank()) {
            runCatching {
                val general = fetchFinnhubMarketNews(finnhubKey)
                val filtered = if (cleanQuery.isBlank()) general else general.filter {
                    val needle = cleanQuery.lowercase(Locale.ROOT).substringBefore(" ")
                    it.title.lowercase(Locale.ROOT).contains(needle) ||
                        it.summary.lowercase(Locale.ROOT).contains(needle)
                }
                collected.addAll(filtered)
                if (filtered.isNotEmpty()) sourcesUsed.add("Finnhub")
            }.onFailure { errors.add("Finnhub: ${SecretSanitizer.sanitize(it.message)}") }

            if (cleanQuery.isBlank()) {
                watchedSymbols.filter { !it.endsWith(".PL") && !it.endsWith(".UK") }.take(3).forEach { sym ->
                    runCatching { collected.addAll(fetchFinnhubCompanyNews(sym, finnhubKey)) }
                }
            }
        }

        if (useGoogleRss) {
            val plQuery = cleanQuery.ifBlank { "giełda OR akcje OR GPW OR XTB OR Wall Street" }
            runCatching {
                val plItems = fetchGoogleNewsRss(plQuery, isPolish = true)
                collected.addAll(plItems)
                if (plItems.isNotEmpty()) sourcesUsed.add("Google News PL")
            }.onFailure { errors.add("Google News PL: ${SecretSanitizer.sanitize(it.message)}") }

            runCatching {
                val bingPl = fetchBingNewsRss(plQuery, isPolish = true)
                collected.addAll(bingPl)
                if (bingPl.isNotEmpty()) sourcesUsed.add("Bing News PL")
            }.onFailure { errors.add("Bing News PL: ${SecretSanitizer.sanitize(it.message)}") }

            val enQuery = if (cleanQuery.isBlank()) {
                val watchQ = watchedSymbols.take(3).joinToString(" OR ") { it.substringBefore(".") }
                if (watchQ.isNotBlank()) "$watchQ stock market" else "stock market NVIDIA Apple"
            } else {
                "$cleanQuery stock OR earnings"
            }
            runCatching {
                val enItems = fetchGoogleNewsRss(enQuery, isPolish = false)
                collected.addAll(enItems)
                if (enItems.isNotEmpty()) sourcesUsed.add("Google News EN")
            }.onFailure { errors.add("Google News EN: ${SecretSanitizer.sanitize(it.message)}") }

            runCatching {
                val bingEn = fetchBingNewsRss(enQuery, isPolish = false)
                collected.addAll(bingEn)
                if (bingEn.isNotEmpty()) sourcesUsed.add("Bing News EN")
            }.onFailure { errors.add("Bing News EN: ${SecretSanitizer.sanitize(it.message)}") }

            runCatching {
                val ySearch = fetchYahooNewsSearch(cleanQuery.ifBlank { "stock market" }.substringBefore(" OR "))
                collected.addAll(ySearch)
                if (ySearch.isNotEmpty()) sourcesUsed.add("Yahoo News Search")
            }.onFailure { errors.add("Yahoo News Search: ${SecretSanitizer.sanitize(it.message)}") }

            val yahooSym = if (cleanQuery.isNotBlank() && cleanQuery.matches(Regex("^[A-Za-z]{1,6}$"))) {
                cleanQuery.uppercase(Locale.ROOT)
            } else {
                watchedSymbols.firstOrNull { !it.endsWith(".PL") && !it.endsWith(".UK") }
            }
            if (!yahooSym.isNullOrBlank()) {
                runCatching {
                    val yItems = fetchYahooFinanceRss(yahooSym)
                    collected.addAll(yItems)
                    if (yItems.isNotEmpty()) sourcesUsed.add("Yahoo Finance RSS")
                }.onFailure { errors.add("Yahoo Finance RSS: ${SecretSanitizer.sanitize(it.message)}") }
            }
        }

        val deduped = collected
            .distinctBy { it.title.lowercase(Locale.ROOT).replace(Regex("\\W+"), "").take(52) }
            .sortedByDescending { it.publishedAtEpochMs }
            .take(45)

        val finalArticles = if (deduped.isEmpty()) demoNewsFallback() else deduped
        val uniqSources = sourcesUsed.distinct()
        val riskReport = assessCompanyRisk(cleanQuery.ifBlank { "Rynek" }, finalArticles, uniqSources)
        NewsSearchResult(
            articles = finalArticles,
            sourcesUsed = uniqSources,
            errors = errors,
            riskReport = riskReport
        )
    }

    private fun fetchBingNewsRss(query: String, isPolish: Boolean): List<NewsArticle> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val mkt = if (isPolish) "pl-PL" else "en-US"
        val url = "https://www.bing.com/news/search?q=$encoded&format=rss&mkt=$mkt"
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 XTBAnalizator/3.1").get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return parseRss(resp.body?.string().orEmpty(), if (isPolish) "Bing News PL" else "Bing News EN").take(10)
        }
    }

    private fun fetchYahooNewsSearch(query: String): List<NewsArticle> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://query1.finance.yahoo.com/v1/finance/search?q=$encoded&quotesCount=0&newsCount=10"
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 XTBAnalizator/3.1").get().build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val obj = json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject ?: return emptyList()
            val arr = obj["news"] as? kotlinx.serialization.json.JsonArray ?: return emptyList()
            return arr.mapNotNull { el ->
                val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                val title = cleanHtmlText((o["title"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty())
                if (title.isBlank()) return@mapNotNull null
                val pub = cleanHtmlText((o["publisher"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()).ifBlank { "Yahoo News" }
                val link = (o["link"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                val ts = (o["providerPublishTime"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                val (sent, score) = analyzeSentiment(title)
                NewsArticle(
                    id = "yn_${title.hashCode()}",
                    title = title,
                    summary = "Źródło: $pub (Yahoo News Search).",
                    source = pub,
                    url = link,
                    publishedAtEpochMs = if (ts > 0L) ts * 1000L else System.currentTimeMillis(),
                    relatedSymbols = detectSymbols(title),
                    sentiment = sent,
                    sentimentScore = score
                )
            }
        }
    }

    private fun assessCompanyRisk(query: String, articles: List<NewsArticle>, sources: List<String>): NewsRiskReport {
        val riskMap = linkedMapOf(
            "Prawne / regulacyjne" to listOf("pozew", "kara", "uokik", "knf", "sec", "lawsuit", "fine", "antitrust", "investigation", "fraud"),
            "Wyniki / finanse" to listOf("strata", "dług", "obniża", "bankructw", "loss", "debt", "downgrade", "miss", "default", "layoff"),
            "Makro / geopolityka" to listOf("wojna", "cła", "inflacj", "stopy", "recesj", "tariff", "sanction", "war", "inflation", "recession"),
            "Zmienność / rynek" to listOf("wyprzedaż", "krach", "załamanie", "crash", "plunge", "selloff", "volatility", "slump", "drop", "spadek")
        )
        val catalystsWords = listOf("zysk", "rekord", "dywidend", "wzrost", "przejęci", "upgrade", "beat", "buyback", "record", "growth", "profit", "surge")
        val pos = articles.count { it.sentiment == SentimentType.POSITIVE }
        val neg = articles.count { it.sentiment == SentimentType.NEGATIVE }
        val neu = articles.size - pos - neg
        val avgS = if (articles.isNotEmpty()) articles.map { it.sentimentScore }.average() else 0.0
        var totalHits = 0
        val cats = riskMap.mapNotNull { (name, kws) ->
            val matched = articles.filter { a ->
                val txt = "${a.title} ${a.summary}".lowercase(Locale.ROOT)
                kws.any { kw ->
                    val pat = if (kw.length <= 4) "\\b${Regex.escape(kw)}\\b" else "\\b${Regex.escape(kw)}"
                    Regex(pat).containsMatchIn(txt)
                }
            }
            if (matched.isEmpty()) null else {
                totalHits += matched.size
                NewsRiskCategory(name, matched.size, matched.first().title.take(80))
            }
        }.sortedByDescending { it.hits }
        val catalysts = articles.count { a ->
            val txt = "${a.title} ${a.summary}".lowercase(Locale.ROOT)
            catalystsWords.any { kw ->
                val pat = if (kw.length <= 4) "\\b${Regex.escape(kw)}\\b" else "\\b${Regex.escape(kw)}"
                Regex(pat).containsMatchIn(txt)
            }
        }
        val n = articles.size.coerceAtLeast(1).toDouble()
        val rawScore = 45.0 + ((neg - pos) / n) * 35.0 + minOf(26.0, totalHits * 3.5) - minOf(14.0, catalysts * 1.5)
        val score = rawScore.toInt().coerceIn(10, 95)
        val level = when {
            score >= 72 -> "Wysokie"
            score >= 58 -> "Podwyższone"
            score >= 38 -> "Średnie"
            else -> "Niskie"
        }
        val topCat = cats.firstOrNull()?.let { " Główny wątek: ${it.name} (${it.hits} wzm.)." } ?: ""
        val summary = "Przeanalizowano ${articles.size} art. z ${sources.size} źródeł ($pos poz., $neu neutr., $neg neg., sent. ${String.format(Locale.US, "%+.2f", avgS)}).$topCat Katalizatory: $catalysts. Szacunek heurystyczny — nie porada inwestycyjna."
        return NewsRiskReport(query, score, level, avgS, sources.size, catalysts, cats, summary)
    }

    private fun fetchFinnhubMarketNews(apiKey: String): List<NewsArticle> {
        val url = "https://finnhub.io/api/v1/news?category=general&token=$apiKey"
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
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
        val title = cleanHtmlText(dto.headline)
        val summary = cleanHtmlText(dto.summary)
        val text = "$title $summary"
        val (sentiment, score) = analyzeSentiment(text)
        val symbols = (dto.related.split(",").map { it.trim() }.filter { it.isNotBlank() } + fallbackSymbols).distinct()
        return NewsArticle(
            id = "fh_${dto.id}_${title.hashCode()}",
            title = title,
            summary = summary.ifBlank { "Kliknij źródło, aby przeczytać pełną depeszę." },
            source = dto.source.ifBlank { "Finnhub" },
            url = dto.url,
            publishedAtEpochMs = if (dto.datetime > 0L) dto.datetime * 1000L else System.currentTimeMillis(),
            relatedSymbols = symbols.ifEmpty { detectSymbols(text) },
            sentiment = sentiment,
            sentimentScore = score
        )
    }

    private fun fetchGoogleNewsRss(query: String, isPolish: Boolean): List<NewsArticle> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val localeParams = if (isPolish) "hl=pl&gl=PL&ceid=PL:pl" else "hl=en-US&gl=US&ceid=US:en"
        val url = "https://news.google.com/rss/search?q=$encoded&$localeParams"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 XTBAnalizator/2.0")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val xml = resp.body?.string().orEmpty()
            return parseRss(xml, if (isPolish) "Google News PL" else "Google News EN").take(14)
        }
    }

    private fun fetchYahooFinanceRss(symbol: String): List<NewsArticle> {
        val encoded = URLEncoder.encode(symbol, "UTF-8")
        val url = "https://feeds.finance.yahoo.com/rss/2.0/headline?s=$encoded&region=US&lang=en-US"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 XTBAnalizator/2.0")
            .get()
            .build()
        httpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            val xml = resp.body?.string().orEmpty()
            return parseRss(xml, "Yahoo Finance").take(10)
        }
    }

    private fun parseRss(xmlContent: String, defaultSource: String): List<NewsArticle> {
        val articles = mutableListOf<NewsArticle>()
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xmlContent))
        var event = parser.eventType
        var insideItem = false
        var title = ""
        var link = ""
        var source = defaultSource
        var pubDate = ""
        var desc = ""

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "item" -> {
                        insideItem = true
                        title = ""; link = ""; source = defaultSource; pubDate = ""; desc = ""
                    }
                    "title" -> if (insideItem) title = cleanHtmlText(parser.nextText())
                    "link" -> if (insideItem) link = parser.nextText().trim()
                    "source" -> if (insideItem) source = cleanHtmlText(parser.nextText()).ifBlank { defaultSource }
                    "pubDate" -> if (insideItem) pubDate = parser.nextText().trim()
                    "description" -> if (insideItem) desc = cleanHtmlText(parser.nextText())
                }
                XmlPullParser.END_TAG -> if (parser.name == "item" && insideItem) {
                    insideItem = false
                    if (title.isNotBlank()) {
                        val cleanedTitle = if (defaultSource.startsWith("Google")) {
                            title.substringBeforeLast(" - ").ifBlank { title }
                        } else {
                            title
                        }
                        val cleanedDesc = if (desc.lowercase(Locale.ROOT).startsWith(cleanedTitle.lowercase(Locale.ROOT).take(26))) {
                            ""
                        } else {
                            desc.take(260)
                        }
                        val (sentiment, score) = analyzeSentiment("$cleanedTitle $cleanedDesc")
                        val epoch = runCatching {
                            ZonedDateTime.parse(pubDate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                        }.getOrDefault(System.currentTimeMillis())
                        articles.add(
                            NewsArticle(
                                id = "rss_${cleanedTitle.hashCode()}_$epoch",
                                title = cleanedTitle,
                                summary = cleanedDesc.ifBlank { "Nagłówek z $source. Kliknij „Źródło”, aby przeczytać całość." },
                                source = source,
                                url = link,
                                publishedAtEpochMs = epoch,
                                relatedSymbols = detectSymbols("$cleanedTitle $cleanedDesc"),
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

    private fun cleanHtmlText(raw: String): String {
        if (raw.isBlank()) return ""
        return HtmlCompat.fromHtml(raw, HtmlCompat.FROM_HTML_MODE_LEGACY)
            .toString()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun detectSymbols(text: String): List<String> {
        val upper = text.uppercase(Locale.ROOT)
        val matches = mutableListOf<String>()
        if ("XTB" in upper) matches.add("XTB.PL")
        if ("NVIDIA" in upper || "NVDA" in upper) matches.add("NVDA")
        if ("APPLE" in upper || "AAPL" in upper) matches.add("AAPL")
        if ("MICROSOFT" in upper || "MSFT" in upper) matches.add("MSFT")
        if ("TESLA" in upper || "TSLA" in upper) matches.add("TSLA")
        if ("CD PROJEKT" in upper || "CDR" in upper) matches.add("CDR.PL")
        if ("PKO" in upper) matches.add("PKO.PL")
        if ("ORLEN" in upper || "PKN" in upper) matches.add("PKN.PL")
        if ("S&P" in upper || "SP500" in upper) matches.add("CSPX.UK")
        if ("ZŁOTO" in upper || "GOLD" in upper || "XAU" in upper) matches.add("GLD")
        return matches.distinct()
    }

    fun analyzeSentiment(text: String): Pair<SentimentType, Double> {
        val lower = text.lowercase(Locale.ROOT)
        val positiveWords = listOf(
            "wzrost", "zysk", "rekord", "przebija", "lepsze", "optymizm", "kupuj", "rekomendacja",
            "dywidenda", "sukces", "hossa", "odbicie", "rally", "surge", "beat", "growth", "profit",
            "upgrade", "bullish", "record", "gain", "strong", "boost", "soars", "outperform"
        )
        val negativeWords = listOf(
            "spadek", "strata", "ryzyko", "kryzys", "kara", "pozew", "gorsze", "wyprzedaż",
            "obniża", "recesja", "wojna", "cła", "bessa", "crash", "drop", "loss", "downgrade",
            "bearish", "miss", "warning", "lawsuit", "selloff", "weak", "cut", "plunge", "tariff"
        )
        val pos = positiveWords.count { w -> Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(lower) }
        val neg = negativeWords.count { w -> Regex("\\b${Regex.escape(w)}\\b").containsMatchIn(lower) }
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
                title = "Złoto utrzymuje trend wzrostowy w otoczeniu niepewności geopolitycznej",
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
