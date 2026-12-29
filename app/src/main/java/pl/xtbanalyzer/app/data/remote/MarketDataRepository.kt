package pl.xtbanalyzer.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.xtbanalyzer.app.domain.analysis.Candle
import pl.xtbanalyzer.app.domain.model.DataSourceBadge
import pl.xtbanalyzer.app.domain.model.MarketCategory
import pl.xtbanalyzer.app.domain.model.MarketInstrument
import pl.xtbanalyzer.app.domain.model.CompanyResearchData
import pl.xtbanalyzer.app.domain.model.CompanyFinancialReport
import pl.xtbanalyzer.app.domain.model.CompanyDividendRecord
import pl.xtbanalyzer.app.security.SecretSanitizer
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

@Serializable
private data class FinnhubQuoteDto(
    val c: Double = 0.0,  // current price
    val pc: Double = 0.0, // previous close
    val dp: Double? = null // percent change
)

@Serializable
private data class TwelveDataQuoteDto(
    val close: String? = null,
    val previous_close: String? = null,
    val percent_change: String? = null,
    val status: String? = null
)

/**
 * Pobiera legalne notowania rynkowe.
 * XTB zamknęło publiczne retailowe xAPI 14 marca 2025 r., więc korzystamy z:
 * 1) Finnhub API (USA, 60 zapytań/min w planie darmowym — wymaga klucza)
 * 2) Twelve Data API (opcjonalnie jako alternatywa)
 * 3) Stooq CSV (wybrane spółki GPW i indeksy bez klucza)
 * 4) Jasno oznaczony zestaw poglądowy (DEMO), gdy brak klucza lub sieci.
 */
class MarketDataRepository(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {
    suspend fun fetchCompanyResearch(instrument: MarketInstrument, alphaKey: String, finnhubKey: String): CompanyResearchData = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()
        val sources = mutableSetOf<String>()
        val alphaDocs = mutableMapOf<String, kotlinx.serialization.json.JsonObject>()
        val alphaSymbol = instrument.yahooSymbol?.takeIf { it.isNotBlank() } ?: instrument.symbol
        if (alphaKey.isNotBlank()) {
            // Four on-demand calls: statements and dividend history. No sample values are used.
            listOf("income" to "INCOME_STATEMENT", "balance" to "BALANCE_SHEET", "cashflow" to "CASH_FLOW", "dividends" to "DIVIDENDS").forEach { (name, fn) ->
                runCatching {
                    val url = "https://www.alphavantage.co/query?function=$fn&symbol=${URLEncoder.encode(alphaSymbol, "UTF-8")}&apikey=${URLEncoder.encode(alphaKey, "UTF-8")}&datatype=json"
                    httpClient.newCall(Request.Builder().url(url).header("User-Agent", "XTBAnalizatorAndroid/3.2").get().build()).execute().use { response ->
                        if (!response.isSuccessful) error("HTTP ${response.code}")
                        val obj = json.parseToJsonElement(response.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject ?: error("Nieprawidłowa odpowiedź dostawcy")
                        val message = obj["Note"]?.toString() ?: obj["Information"]?.toString() ?: obj["Error Message"]?.toString()
                        if (message != null) errors += "Alpha Vantage ($name): ${message.trim('"')}" else { alphaDocs[name] = obj; sources += "Alpha Vantage" }
                    }
                }.onFailure { errors += "Alpha Vantage ($name): ${it.message ?: "błąd pobierania"}" }
            }
        } else errors += "Sprawozdania i dywidendy: dodaj klucz Alpha Vantage w Ustawieniach."

        var profile = emptyMap<String, String>()
        var metrics = emptyMap<String, String>()
        var recommendations = emptyMap<String, String>()
        val finnhubSymbol = if (instrument.category == MarketCategory.US) alphaSymbol.substringBefore(".") else ""
        if (finnhubKey.isNotBlank() && finnhubSymbol.isNotBlank() && !finnhubSymbol.contains("=")) {
            fun fetchFinnhub(path: String): kotlinx.serialization.json.JsonElement? = runCatching {
                val url = "https://finnhub.io/api/v1/$path?symbol=${URLEncoder.encode(finnhubSymbol, "UTF-8")}&token=${URLEncoder.encode(finnhubKey, "UTF-8")}" + if (path == "stock/metric") "&metric=all" else ""
                httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    json.parseToJsonElement(response.body?.string().orEmpty())
                }
            }.onFailure { errors += "Finnhub ($path): ${it.message ?: "błąd pobierania"}" }.getOrNull()
            val p = fetchFinnhub("stock/profile2") as? kotlinx.serialization.json.JsonObject
            profile = p?.entries?.associate { it.key to it.value.toString().trim('"') }.orEmpty()
            val m = fetchFinnhub("stock/metric") as? kotlinx.serialization.json.JsonObject
            metrics = ((m?.get("metric") as? kotlinx.serialization.json.JsonObject)?.entries?.associate { it.key to it.value.toString().trim('"') }).orEmpty()
            val rec = fetchFinnhub("stock/recommendation") as? kotlinx.serialization.json.JsonArray
            recommendations = rec?.firstOrNull()?.let { e -> (e as? kotlinx.serialization.json.JsonObject)?.entries?.associate { it.key to it.value.toString().trim('"') } }.orEmpty()
            if (profile.isNotEmpty() || metrics.isNotEmpty() || recommendations.isNotEmpty()) sources += "Finnhub"
        } else errors += if (finnhubKey.isBlank()) "Profil i rekomendacje: dodaj klucz Finnhub w Ustawieniach." else "Finnhub nie udostępnia tu profilu dla tego typu instrumentu."

        fun reports(document: String, key: String): List<CompanyFinancialReport> {
            val rows = alphaDocs[document]?.get(key) as? kotlinx.serialization.json.JsonArray ?: return emptyList()
            return rows.take(8).mapNotNull { item ->
                val row = item as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                val period = row["fiscalDateEnding"]?.toString()?.trim('"') ?: return@mapNotNull null
                CompanyFinancialReport(period, row.entries.associate { it.key to it.value.toString().trim('"') })
            }
        }
        val divs = ((alphaDocs["dividends"]?.get("data") as? kotlinx.serialization.json.JsonArray).orEmpty()).take(16).mapNotNull { item ->
            val row = item as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            val date = row["ex_dividend_date"]?.toString()?.trim('"') ?: row["payment_date"]?.toString()?.trim('"') ?: return@mapNotNull null
            CompanyDividendRecord(date, row["amount"]?.toString()?.trim('"').orEmpty(), row["currency"]?.toString()?.trim('"').orEmpty())
        }
        CompanyResearchData(
            description = profile["name"].orEmpty(), profile = profile, metrics = metrics,
            incomeAnnual = reports("income", "annualReports"), incomeQuarterly = reports("income", "quarterlyReports"),
            balanceAnnual = reports("balance", "annualReports"), balanceQuarterly = reports("balance", "quarterlyReports"),
            cashflowAnnual = reports("cashflow", "annualReports"), cashflowQuarterly = reports("cashflow", "quarterlyReports"),
            dividends = divs, recommendations = recommendations, sources = sources.toList(), errors = errors
        )
    }

    fun baseCatalog(watchedSymbols: Set<String>): List<MarketInstrument> = listOf(
        MarketInstrument(
            symbol = "XTB.PL", xtbSymbol = "XTB.PL", name = "XTB S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "xtb", yahooSymbol = "XTB.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XTB.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CDR.PL", xtbSymbol = "CDR.PL", name = "CD PROJEKT S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "cdr", yahooSymbol = "CDR.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CDR.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PKO.PL", xtbSymbol = "PKO.PL", name = "PKO Bank Polski",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "pko", yahooSymbol = "PKO.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PKO.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PKN.PL", xtbSymbol = "PKN.PL", name = "ORLEN S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "pkn", yahooSymbol = "PKN.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PKN.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "DNP.PL", xtbSymbol = "DNP.PL", name = "Dino Polska S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "dnp", yahooSymbol = "DNP.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "DNP.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "KGH.PL", xtbSymbol = "KGH.PL", name = "KGHM Polska Miedź",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "kgh", yahooSymbol = "KGH.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "KGH.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PZU.PL", xtbSymbol = "PZU.PL", name = "PZU S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "pzu", yahooSymbol = "PZU.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PZU.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PEO.PL", xtbSymbol = "PEO.PL", name = "Bank Pekao S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "peo", yahooSymbol = "PEO.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PEO.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ALR.PL", xtbSymbol = "ALR.PL", name = "Alior Bank S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "alr", yahooSymbol = "ALR.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ALR.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ACP.PL", xtbSymbol = "ACP.PL", name = "Asseco Poland S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "acp", yahooSymbol = "ACP.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ACP.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "LPP.PL", xtbSymbol = "LPP.PL", name = "LPP S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "lpp", yahooSymbol = "LPP.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "LPP.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ALE.PL", xtbSymbol = "ALE.PL", name = "Allegro.eu S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "ale", yahooSymbol = "ALE.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ALE.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PGE.PL", xtbSymbol = "PGE.PL", name = "PGE Polska Grupa Energetyczna",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "pge", yahooSymbol = "PGE.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PGE.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TPE.PL", xtbSymbol = "TPE.PL", name = "TAURON Polska Energia",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "tpe", yahooSymbol = "TPE.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "TPE.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MBK.PL", xtbSymbol = "MBK.PL", name = "mBank S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "mbk", yahooSymbol = "MBK.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MBK.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BDX.PL", xtbSymbol = "BDX.PL", name = "Budimex S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "bdx", yahooSymbol = "BDX.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BDX.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "JSW.PL", xtbSymbol = "JSW.PL", name = "JSW S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "jsw", yahooSymbol = "JSW.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "JSW.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CPS.PL", xtbSymbol = "CPS.PL", name = "Cyfrowy Polsat S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "cps", yahooSymbol = "CPS.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CPS.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EUR.PL", xtbSymbol = "EUR.PL", name = "Eurocash S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "eur", yahooSymbol = "EUR.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EUR.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ATT.PL", xtbSymbol = "ATT.PL", name = "Grupa Azoty S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "att", yahooSymbol = "ATT.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ATT.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NVDA", xtbSymbol = "NVDA.US", name = "NVIDIA Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "nvda.us", yahooSymbol = "NVDA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NVDA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AAPL", xtbSymbol = "AAPL.US", name = "Apple Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "aapl.us", yahooSymbol = "AAPL",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AAPL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MSFT", xtbSymbol = "MSFT.US", name = "Microsoft Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "msft.us", yahooSymbol = "MSFT",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MSFT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TSLA", xtbSymbol = "TSLA.US", name = "Tesla Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "tsla.us", yahooSymbol = "TSLA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "TSLA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "META", xtbSymbol = "META.US", name = "Meta Platforms Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "meta.us", yahooSymbol = "META",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "META" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AMD", xtbSymbol = "AMD.US", name = "Advanced Micro Devices",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "amd.us", yahooSymbol = "AMD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AMD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PLTR", xtbSymbol = "PLTR.US", name = "Palantir Technologies",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "pltr.us", yahooSymbol = "PLTR",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PLTR" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AMZN", xtbSymbol = "AMZN.US", name = "Amazon.com Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "amzn.us", yahooSymbol = "AMZN",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AMZN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "GOOGL", xtbSymbol = "GOOGL.US", name = "Alphabet Inc. (Class A)",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "googl.us", yahooSymbol = "GOOGL",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "GOOGL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NFLX", xtbSymbol = "NFLX.US", name = "Netflix Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "nflx.us", yahooSymbol = "NFLX",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NFLX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AVGO", xtbSymbol = "AVGO.US", name = "Broadcom Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "avgo.us", yahooSymbol = "AVGO",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AVGO" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ORCL", xtbSymbol = "ORCL.US", name = "Oracle Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "orcl.us", yahooSymbol = "ORCL",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ORCL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CRM", xtbSymbol = "CRM.US", name = "Salesforce Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "crm.us", yahooSymbol = "CRM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CRM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ADBE", xtbSymbol = "ADBE.US", name = "Adobe Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "adbe.us", yahooSymbol = "ADBE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ADBE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "INTC", xtbSymbol = "INTC.US", name = "Intel Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "intc.us", yahooSymbol = "INTC",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "INTC" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "QCOM", xtbSymbol = "QCOM.US", name = "Qualcomm Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "qcom.us", yahooSymbol = "QCOM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "QCOM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TXN", xtbSymbol = "TXN.US", name = "Texas Instruments Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "txn.us", yahooSymbol = "TXN",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "TXN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MU", xtbSymbol = "MU.US", name = "Micron Technology Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "mu.us", yahooSymbol = "MU",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MU" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "JPM", xtbSymbol = "JPM.US", name = "JPMorgan Chase & Co.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "jpm.us", yahooSymbol = "JPM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "JPM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BAC", xtbSymbol = "BAC.US", name = "Bank of America Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "bac.us", yahooSymbol = "BAC",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BAC" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "GS", xtbSymbol = "GS.US", name = "Goldman Sachs Group Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "gs.us", yahooSymbol = "GS",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "GS" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "V", xtbSymbol = "V.US", name = "Visa Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "v.us", yahooSymbol = "V",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "V" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MA", xtbSymbol = "MA.US", name = "Mastercard Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "ma.us", yahooSymbol = "MA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "JNJ", xtbSymbol = "JNJ.US", name = "Johnson & Johnson",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "jnj.us", yahooSymbol = "JNJ",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "JNJ" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PFE", xtbSymbol = "PFE.US", name = "Pfizer Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "pfe.us", yahooSymbol = "PFE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PFE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "LLY", xtbSymbol = "LLY.US", name = "Eli Lilly and Co.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "lly.us", yahooSymbol = "LLY",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "LLY" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "UNH", xtbSymbol = "UNH.US", name = "UnitedHealth Group Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "unh.us", yahooSymbol = "UNH",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "UNH" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "WMT", xtbSymbol = "WMT.US", name = "Walmart Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "wmt.us", yahooSymbol = "WMT",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "WMT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "COST", xtbSymbol = "COST.US", name = "Costco Wholesale Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "cost.us", yahooSymbol = "COST",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "COST" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "KO", xtbSymbol = "KO.US", name = "Coca-Cola Co.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "ko.us", yahooSymbol = "KO",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "KO" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PEP", xtbSymbol = "PEP.US", name = "PepsiCo Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "pep.us", yahooSymbol = "PEP",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PEP" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "DIS", xtbSymbol = "DIS.US", name = "Walt Disney Co.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "dis.us", yahooSymbol = "DIS",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "DIS" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BA", xtbSymbol = "BA.US", name = "Boeing Co.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "ba.us", yahooSymbol = "BA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CAT", xtbSymbol = "CAT.US", name = "Caterpillar Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "cat.us", yahooSymbol = "CAT",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CAT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XOM", xtbSymbol = "XOM.US", name = "Exxon Mobil Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "xom.us", yahooSymbol = "XOM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XOM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CVX", xtbSymbol = "CVX.US", name = "Chevron Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "cvx.us", yahooSymbol = "CVX",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CVX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NKE", xtbSymbol = "NKE.US", name = "Nike Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "nke.us", yahooSymbol = "NKE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NKE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MCD", xtbSymbol = "MCD.US", name = "McDonald's Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "mcd.us", yahooSymbol = "MCD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MCD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SBUX", xtbSymbol = "SBUX.US", name = "Starbucks Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "sbux.us", yahooSymbol = "SBUX",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SBUX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "UBER", xtbSymbol = "UBER.US", name = "Uber Technologies Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "uber.us", yahooSymbol = "UBER",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "UBER" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "COIN", xtbSymbol = "COIN.US", name = "Coinbase Global Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "coin.us", yahooSymbol = "COIN",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "COIN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MSTR", xtbSymbol = "MSTR.US", name = "MicroStrategy Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "mstr.us", yahooSymbol = "MSTR",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MSTR" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SMCI", xtbSymbol = "SMCI.US", name = "Super Micro Computer Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "smci.us", yahooSymbol = "SMCI",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SMCI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ARM", xtbSymbol = "ARM.US", name = "Arm Holdings plc (ADR)",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "arm.us", yahooSymbol = "ARM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ARM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TSM", xtbSymbol = "TSM.US", name = "Taiwan Semiconductor (ADR)",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "tsm.us", yahooSymbol = "TSM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "TSM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BABA", xtbSymbol = "BABA.US", name = "Alibaba Group (ADR)",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "baba.us", yahooSymbol = "BABA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BABA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SHOP", xtbSymbol = "SHOP.US", name = "Shopify Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "shop.us", yahooSymbol = "SHOP",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SHOP" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PYPL", xtbSymbol = "PYPL.US", name = "PayPal Holdings Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "pypl.us", yahooSymbol = "PYPL",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PYPL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CSCO", xtbSymbol = "CSCO.US", name = "Cisco Systems Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "csco.us", yahooSymbol = "CSCO",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CSCO" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "IBM", xtbSymbol = "IBM.US", name = "International Business Machines",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "ibm.us", yahooSymbol = "IBM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "IBM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BRK-B", xtbSymbol = "BRKB.US", name = "Berkshire Hathaway Inc. (Class B)",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "brk-b.us", yahooSymbol = "BRK-B",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BRK-B" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^GSPC", xtbSymbol = "US500", name = "S&P 500 (Indeks USA)",
            categoryName = MarketCategory.EUROPE.name, currency = "USD", stooqCode = "^spx", yahooSymbol = "^GSPC",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^GSPC" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^NDX", xtbSymbol = "US100", name = "NASDAQ 100 (Indeks USA)",
            categoryName = MarketCategory.EUROPE.name, currency = "USD", stooqCode = "^ndq", yahooSymbol = "^NDX",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^NDX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^DJI", xtbSymbol = "US30", name = "Dow Jones Industrial Average (Indeks USA)",
            categoryName = MarketCategory.EUROPE.name, currency = "USD", stooqCode = "^dji", yahooSymbol = "^DJI",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^DJI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^RUT", xtbSymbol = "US2000", name = "Russell 2000 (Indeks USA)",
            categoryName = MarketCategory.EUROPE.name, currency = "USD", stooqCode = "^rut", yahooSymbol = "^RUT",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^RUT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^VIX", xtbSymbol = "VIX", name = "VIX (Indeks zmienności)",
            categoryName = MarketCategory.EUROPE.name, currency = "USD", stooqCode = "^vix", yahooSymbol = "^VIX",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^VIX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^GDAXI", xtbSymbol = "DE40", name = "DAX 40 (Indeks Niemcy)",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "^dax", yahooSymbol = "^GDAXI",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^GDAXI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^FTSE", xtbSymbol = "UK100", name = "FTSE 100 (Indeks Wielka Brytania)",
            categoryName = MarketCategory.EUROPE.name, currency = "GBP", stooqCode = "^ukx", yahooSymbol = "^FTSE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^FTSE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^FCHI", xtbSymbol = "FR40", name = "CAC 40 (Indeks Francja)",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "^cac", yahooSymbol = "^FCHI",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^FCHI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^STOXX50E", xtbSymbol = "EU50", name = "Euro Stoxx 50 (Indeks Europa)",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "^sx5e", yahooSymbol = "^STOXX50E",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^STOXX50E" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^N225", xtbSymbol = "JAP225", name = "Nikkei 225 (Indeks Japonia)",
            categoryName = MarketCategory.EUROPE.name, currency = "JPY", stooqCode = "^nkx", yahooSymbol = "^N225",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^N225" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^HSI", xtbSymbol = "HK50", name = "Hang Seng (Indeks Hongkong)",
            categoryName = MarketCategory.EUROPE.name, currency = "HKD", stooqCode = "^hsi", yahooSymbol = "^HSI",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^HSI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^AXJO", xtbSymbol = "AUS200", name = "S&P/ASX 200 (Indeks Australia)",
            categoryName = MarketCategory.EUROPE.name, currency = "AUD", stooqCode = "^asx", yahooSymbol = "^AXJO",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^AXJO" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^IBEX", xtbSymbol = "ES35", name = "IBEX 35 (Indeks Hiszpania)",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "^ibex", yahooSymbol = "^IBEX",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^IBEX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "^SSMI", xtbSymbol = "SMI20", name = "SMI (Indeks Szwajcaria)",
            categoryName = MarketCategory.EUROPE.name, currency = "CHF", stooqCode = "^smi", yahooSymbol = "^SSMI",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "^SSMI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SAP.DE", xtbSymbol = "SAP.DE", name = "SAP SE",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "sap.de", yahooSymbol = "SAP.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SAP.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SIE.DE", xtbSymbol = "SIE.DE", name = "Siemens AG",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "sie.de", yahooSymbol = "SIE.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SIE.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ALV.DE", xtbSymbol = "ALV.DE", name = "Allianz SE",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "alv.de", yahooSymbol = "ALV.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ALV.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BAS.DE", xtbSymbol = "BAS.DE", name = "BASF SE",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "bas.de", yahooSymbol = "BAS.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BAS.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BAYN.DE", xtbSymbol = "BAYN.DE", name = "Bayer AG",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "bayn.de", yahooSymbol = "BAYN.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BAYN.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BMW.DE", xtbSymbol = "BMW.DE", name = "BMW AG",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "bmw.de", yahooSymbol = "BMW.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BMW.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MBG.DE", xtbSymbol = "MBG.DE", name = "Mercedes-Benz Group AG",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "mbg.de", yahooSymbol = "MBG.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MBG.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AIR.DE", xtbSymbol = "AIR.DE", name = "Airbus SE",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "air.de", yahooSymbol = "AIR.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AIR.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MC.PA", xtbSymbol = "MC.FR", name = "LVMH Moët Hennessy",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "mc.fr", yahooSymbol = "MC.PA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "MC.PA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "OR.PA", xtbSymbol = "OR.FR", name = "L'Oréal S.A.",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "or.fr", yahooSymbol = "OR.PA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "OR.PA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SAN.PA", xtbSymbol = "SAN.FR", name = "Sanofi S.A.",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "san.fr", yahooSymbol = "SAN.PA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SAN.PA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TTE.PA", xtbSymbol = "TTE.FR", name = "TotalEnergies SE",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "tte.fr", yahooSymbol = "TTE.PA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "TTE.PA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BNP.PA", xtbSymbol = "BNP.FR", name = "BNP Paribas S.A.",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "bnp.fr", yahooSymbol = "BNP.PA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BNP.PA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ASML.AS", xtbSymbol = "ASML.NL", name = "ASML Holding N.V.",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = "asml.nl", yahooSymbol = "ASML.AS",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ASML.AS" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ADYEN.AS", xtbSymbol = "ADYEN.NL", name = "Adyen N.V.",
            categoryName = MarketCategory.EUROPE.name, currency = "EUR", stooqCode = null, yahooSymbol = "ADYEN.AS",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ADYEN.AS" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SHEL.L", xtbSymbol = "SHEL.UK", name = "Shell plc",
            categoryName = MarketCategory.EUROPE.name, currency = "GBP", stooqCode = null, yahooSymbol = "SHEL.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SHEL.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "HSBA.L", xtbSymbol = "HSBA.UK", name = "HSBC Holdings plc",
            categoryName = MarketCategory.EUROPE.name, currency = "GBP", stooqCode = "hsba.uk", yahooSymbol = "HSBA.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "HSBA.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AZN.L", xtbSymbol = "AZN.UK", name = "AstraZeneca plc",
            categoryName = MarketCategory.EUROPE.name, currency = "GBP", stooqCode = "azn.uk", yahooSymbol = "AZN.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AZN.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ULVR.L", xtbSymbol = "ULVR.UK", name = "Unilever plc",
            categoryName = MarketCategory.EUROPE.name, currency = "GBP", stooqCode = "ulvr.uk", yahooSymbol = "ULVR.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ULVR.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NESN.SW", xtbSymbol = "NESN.CH", name = "Nestlé S.A.",
            categoryName = MarketCategory.EUROPE.name, currency = "CHF", stooqCode = null, yahooSymbol = "NESN.SW",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NESN.SW" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NOVN.SW", xtbSymbol = "NOVN.CH", name = "Novartis AG",
            categoryName = MarketCategory.EUROPE.name, currency = "CHF", stooqCode = null, yahooSymbol = "NOVN.SW",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NOVN.SW" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NOVO-B.CO", xtbSymbol = "NOVOB.DK", name = "Novo Nordisk A/S (B)",
            categoryName = MarketCategory.EUROPE.name, currency = "DKK", stooqCode = null, yahooSymbol = "NOVO-B.CO",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NOVO-B.CO" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CSPX.UK", xtbSymbol = "CSPX.UK", name = "iShares Core S&P 500 UCITS ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "cspx.uk", yahooSymbol = "CSPX.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CSPX.UK" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "VUAA.DE", xtbSymbol = "VUAA.DE", name = "Vanguard S&P 500 UCITS ETF (Acc)",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "vuaa.de", yahooSymbol = "VUAA.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "VUAA.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SXR8.DE", xtbSymbol = "SXR8.DE", name = "iShares Core S&P 500 UCITS ETF (EUR)",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "sxr8.de", yahooSymbol = "SXR8.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SXR8.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EUNL.DE", xtbSymbol = "EUNL.DE", name = "iShares Core MSCI World UCITS ETF",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "eunl.de", yahooSymbol = "EUNL.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EUNL.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "VWCE.DE", xtbSymbol = "VWCE.DE", name = "Vanguard FTSE All-World UCITS ETF",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "vwce.de", yahooSymbol = "VWCE.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "VWCE.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SXRV.DE", xtbSymbol = "SXRV.DE", name = "iShares Nasdaq 100 UCITS ETF",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "sxrv.de", yahooSymbol = "SXRV.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SXRV.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "IS3N.DE", xtbSymbol = "IS3N.DE", name = "iShares Core MSCI EM IMI UCITS ETF",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "is3n.de", yahooSymbol = "IS3N.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "IS3N.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EXSA.DE", xtbSymbol = "EXSA.DE", name = "iShares STOXX Europe 600 UCITS ETF",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "exsa.de", yahooSymbol = "EXSA.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EXSA.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "4GLD.DE", xtbSymbol = "4GLD.DE", name = "Xetra-Gold ETC (Złoto fizyczne)",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = "4gld.de", yahooSymbol = "4GLD.DE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "4GLD.DE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ETFBW20TR.PL", xtbSymbol = "ETFBW20TR.PL", name = "Beta ETF WIG20TR (GPW)",
            categoryName = MarketCategory.ETF.name, currency = "PLN", stooqCode = "etfbw20tr", yahooSymbol = "ETFBW20TR.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ETFBW20TR.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ETFBM40TR.PL", xtbSymbol = "ETFBM40TR.PL", name = "Beta ETF mWIG40TR (GPW)",
            categoryName = MarketCategory.ETF.name, currency = "PLN", stooqCode = "etfbm40tr", yahooSymbol = "ETFBM40TR.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ETFBM40TR.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ETFBSPXPL.PL", xtbSymbol = "ETFBSPXPL.PL", name = "Beta ETF S&P 500 PLN-Hedged (GPW)",
            categoryName = MarketCategory.ETF.name, currency = "PLN", stooqCode = "etfbspxpl", yahooSymbol = "ETFBSPXPL.WA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ETFBSPXPL.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SPY", xtbSymbol = "SPY.US", name = "SPDR S&P 500 ETF Trust",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "spy.us", yahooSymbol = "SPY",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SPY" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "QQQ", xtbSymbol = "QQQ.US", name = "Invesco QQQ Trust (Nasdaq 100)",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "qqq.us", yahooSymbol = "QQQ",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "QQQ" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "VOO", xtbSymbol = "VOO.US", name = "Vanguard S&P 500 ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "voo.us", yahooSymbol = "VOO",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "VOO" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "VTI", xtbSymbol = "VTI.US", name = "Vanguard Total Stock Market ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "vti.us", yahooSymbol = "VTI",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "VTI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "IWM", xtbSymbol = "IWM.US", name = "iShares Russell 2000 ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "iwm.us", yahooSymbol = "IWM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "IWM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "DIA", xtbSymbol = "DIA.US", name = "SPDR Dow Jones Industrial Average ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "dia.us", yahooSymbol = "DIA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "DIA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ARKK", xtbSymbol = "ARKK.US", name = "ARK Innovation ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "arkk.us", yahooSymbol = "ARKK",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ARKK" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XLK", xtbSymbol = "XLK.US", name = "Technology Select Sector SPDR",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "xlk.us", yahooSymbol = "XLK",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XLK" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XLF", xtbSymbol = "XLF.US", name = "Financial Select Sector SPDR",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "xlf.us", yahooSymbol = "XLF",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XLF" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XLE", xtbSymbol = "XLE.US", name = "Energy Select Sector SPDR",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "xle.us", yahooSymbol = "XLE",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XLE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XLV", xtbSymbol = "XLV.US", name = "Health Care Select Sector SPDR",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "xlv.us", yahooSymbol = "XLV",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XLV" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TLT", xtbSymbol = "TLT.US", name = "iShares 20+ Year Treasury Bond ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "tlt.us", yahooSymbol = "TLT",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "TLT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EEM", xtbSymbol = "EEM.US", name = "iShares MSCI Emerging Markets ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "eem.us", yahooSymbol = "EEM",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EEM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "INDA", xtbSymbol = "INDA.US", name = "iShares MSCI India ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = "inda.us", yahooSymbol = "INDA",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "INDA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "IWDA.AS", xtbSymbol = "IWDA.NL", name = "iShares Core MSCI World UCITS ETF (Acc)",
            categoryName = MarketCategory.ETF.name, currency = "EUR", stooqCode = null, yahooSymbol = "IWDA.AS",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "IWDA.AS" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "VUSA.L", xtbSymbol = "VUSA.UK", name = "Vanguard S&P 500 UCITS ETF (Dist)",
            categoryName = MarketCategory.ETF.name, currency = "GBP", stooqCode = "vusa.uk", yahooSymbol = "VUSA.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "VUSA.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "VUAA.L", xtbSymbol = "VUAA.UK", name = "Vanguard S&P 500 UCITS ETF (Acc)",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = null, yahooSymbol = "VUAA.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "VUAA.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "VWRA.L", xtbSymbol = "VWRA.UK", name = "Vanguard FTSE All-World UCITS ETF (Acc)",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = null, yahooSymbol = "VWRA.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "VWRA.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EIMI.L", xtbSymbol = "EIMI.UK", name = "iShares Core MSCI EM IMI UCITS ETF",
            categoryName = MarketCategory.ETF.name, currency = "USD", stooqCode = null, yahooSymbol = "EIMI.L",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EIMI.L" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "GLD", xtbSymbol = "GOLD", name = "Złoto (Futures / XAUUSD)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "xauusd", yahooSymbol = "GC=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "GLD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SLV", xtbSymbol = "SILVER", name = "Srebro (Futures / XAGUSD)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "xagusd", yahooSymbol = "SI=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SLV" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "OIL", xtbSymbol = "OIL.WTI", name = "Ropa WTI (Crude Oil)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "cl.f", yahooSymbol = "CL=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "OIL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BRENT", xtbSymbol = "OIL.BRENT", name = "Ropa Brent",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "cb.f", yahooSymbol = "BZ=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BRENT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NATGAS", xtbSymbol = "NATGAS", name = "Gaz ziemny (Henry Hub)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "ng.f", yahooSymbol = "NG=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NATGAS" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "COPPER", xtbSymbol = "COPPER", name = "Miedź (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "hg.f", yahooSymbol = "HG=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "COPPER" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PLATINUM", xtbSymbol = "PLATINUM", name = "Platyna (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "pl.f", yahooSymbol = "PL=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PLATINUM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PALLADIUM", xtbSymbol = "PALLADIUM", name = "Pallad (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "pa.f", yahooSymbol = "PA=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "PALLADIUM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CORN", xtbSymbol = "CORN", name = "Kukurydza (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "zc.f", yahooSymbol = "ZC=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CORN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "WHEAT", xtbSymbol = "WHEAT", name = "Pszenica (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "zw.f", yahooSymbol = "ZW=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "WHEAT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "COFFEE", xtbSymbol = "COFFEE", name = "Kawa (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "kc.f", yahooSymbol = "KC=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "COFFEE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SUGAR", xtbSymbol = "SUGAR", name = "Cukier (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "sb.f", yahooSymbol = "SB=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SUGAR" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "COCOA", xtbSymbol = "COCOA", name = "Kakao (Futures)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "cc.f", yahooSymbol = "CC=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "COCOA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CATTLE", xtbSymbol = "CATTLE", name = "Bydło (Live Cattle)",
            categoryName = MarketCategory.COMMODITIES.name, currency = "USD", stooqCode = "le.f", yahooSymbol = "LE=F",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CATTLE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EURPLN", xtbSymbol = "EURPLN", name = "EUR / PLN (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "PLN", stooqCode = "eurpln", yahooSymbol = "EURPLN=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EURPLN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "USDPLN", xtbSymbol = "USDPLN", name = "USD / PLN (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "PLN", stooqCode = "usdpln", yahooSymbol = "USDPLN=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "USDPLN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "GBPPLN", xtbSymbol = "GBPPLN", name = "GBP / PLN (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "PLN", stooqCode = "gbppln", yahooSymbol = "GBPPLN=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "GBPPLN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CHFPLN", xtbSymbol = "CHFPLN", name = "CHF / PLN (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "PLN", stooqCode = "chfpln", yahooSymbol = "CHFPLN=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "CHFPLN" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EURUSD", xtbSymbol = "EURUSD", name = "EUR / USD (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "eurusd", yahooSymbol = "EURUSD=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EURUSD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "GBPUSD", xtbSymbol = "GBPUSD", name = "GBP / USD (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "gbpusd", yahooSymbol = "GBPUSD=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "GBPUSD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "USDJPY", xtbSymbol = "USDJPY", name = "USD / JPY (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "JPY", stooqCode = "usdjpy", yahooSymbol = "USDJPY=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "USDJPY" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "USDCHF", xtbSymbol = "USDCHF", name = "USD / CHF (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "CHF", stooqCode = "usdchf", yahooSymbol = "USDCHF=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "USDCHF" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AUDUSD", xtbSymbol = "AUDUSD", name = "AUD / USD (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "audusd", yahooSymbol = "AUDUSD=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AUDUSD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "USDCAD", xtbSymbol = "USDCAD", name = "USD / CAD (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "CAD", stooqCode = "usdcad", yahooSymbol = "USDCAD=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "USDCAD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NZDUSD", xtbSymbol = "NZDUSD", name = "NZD / USD (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "nzdusd", yahooSymbol = "NZDUSD=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NZDUSD" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EURGBP", xtbSymbol = "EURGBP", name = "EUR / GBP (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "GBP", stooqCode = "eurgbp", yahooSymbol = "EURGBP=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EURGBP" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EURJPY", xtbSymbol = "EURJPY", name = "EUR / JPY (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "JPY", stooqCode = "eurjpy", yahooSymbol = "EURJPY=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EURJPY" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "GBPJPY", xtbSymbol = "GBPJPY", name = "GBP / JPY (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "JPY", stooqCode = "gbpjpy", yahooSymbol = "GBPJPY=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "GBPJPY" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "EURCHF", xtbSymbol = "EURCHF", name = "EUR / CHF (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "CHF", stooqCode = "eurchf", yahooSymbol = "EURCHF=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "EURCHF" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AUDJPY", xtbSymbol = "AUDJPY", name = "AUD / JPY (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "JPY", stooqCode = "audjpy", yahooSymbol = "AUDJPY=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AUDJPY" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "USDTRY", xtbSymbol = "USDTRY", name = "USD / TRY (Forex)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "TRY", stooqCode = "usdtry", yahooSymbol = "USDTRY=X",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "USDTRY" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BTC", xtbSymbol = "BITCOIN", name = "Bitcoin (BTC / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "btc.v", yahooSymbol = "BTC-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BTC" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ETH", xtbSymbol = "ETHEREUM", name = "Ethereum (ETH / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "eth.v", yahooSymbol = "ETH-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ETH" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "SOL", xtbSymbol = "SOLANA", name = "Solana (SOL / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "sol.v", yahooSymbol = "SOL-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "SOL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XRP", xtbSymbol = "XRP", name = "XRP (XRP / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "xrp.v", yahooSymbol = "XRP-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XRP" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ADA", xtbSymbol = "CARDANO", name = "Cardano (ADA / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "ada.v", yahooSymbol = "ADA-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ADA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "DOGE", xtbSymbol = "DOGECOIN", name = "Dogecoin (DOGE / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "doge.v", yahooSymbol = "DOGE-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "DOGE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BNB", xtbSymbol = "BNB", name = "BNB (BNB / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "bnb.v", yahooSymbol = "BNB-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BNB" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "DOT", xtbSymbol = "POLKADOT", name = "Polkadot (DOT / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "dot.v", yahooSymbol = "DOT-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "DOT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AVAX", xtbSymbol = "AVALANCHE", name = "Avalanche (AVAX / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "avax.v", yahooSymbol = "AVAX-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AVAX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "LINK", xtbSymbol = "CHAINLINK", name = "Chainlink (LINK / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "link.v", yahooSymbol = "LINK-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "LINK" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "LTC", xtbSymbol = "LITECOIN", name = "Litecoin (LTC / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "ltc.v", yahooSymbol = "LTC-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "LTC" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "BCH", xtbSymbol = "BITCOIN.CASH", name = "Bitcoin Cash (BCH / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "bch.v", yahooSymbol = "BCH-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "BCH" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TRX", xtbSymbol = "TRON", name = "TRON (TRX / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "trx.v", yahooSymbol = "TRX-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "TRX" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ATOM", xtbSymbol = "COSMOS", name = "Cosmos (ATOM / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "atom.v", yahooSymbol = "ATOM-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ATOM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XLM", xtbSymbol = "STELLAR", name = "Stellar (XLM / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "xlm.v", yahooSymbol = "XLM-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XLM" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "NEAR", xtbSymbol = "NEAR", name = "NEAR Protocol (NEAR / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "near.v", yahooSymbol = "NEAR-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "NEAR" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "UNI", xtbSymbol = "UNISWAP", name = "Uniswap (UNI / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "uni.v", yahooSymbol = "UNI7083-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "UNI" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ETC", xtbSymbol = "ETHEREUM.CLASSIC", name = "Ethereum Classic (ETC / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "etc.v", yahooSymbol = "ETC-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ETC" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "XMR", xtbSymbol = "MONERO", name = "Monero (XMR / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "xmr.v", yahooSymbol = "XMR-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "XMR" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AAVE", xtbSymbol = "AAVE", name = "Aave (AAVE / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "aave.v", yahooSymbol = "AAVE-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "AAVE" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "OP", xtbSymbol = "OPTIMISM", name = "Optimism (OP / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "op.v", yahooSymbol = "OP-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "OP" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "INJ", xtbSymbol = "INJECTIVE", name = "Injective (INJ / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "inj.v", yahooSymbol = "INJ-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "INJ" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "FIL", xtbSymbol = "FILECOIN", name = "Filecoin (FIL / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "fil.v", yahooSymbol = "FIL-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "FIL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "ICP", xtbSymbol = "INTERNET.COMPUTER", name = "Internet Computer (ICP / USD)",
            categoryName = MarketCategory.FOREX_CRYPTO.name, currency = "USD", stooqCode = "icp.v", yahooSymbol = "ICP-USD",
            lastPrice = 0.0, previousClose = 0.0, changePercent = 0.0,
            isWatched = "ICP" in watchedSymbols
        )
    )

    suspend fun refreshInstruments(
        current: List<MarketInstrument>,
        finnhubKey: String,
        twelveDataKey: String,
        useStooqForGpw: Boolean
    ): Pair<List<MarketInstrument>, String?> = withContext(Dispatchers.IO) {
        val warningRef = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val semaphore = Semaphore(10)
        val updated = coroutineScope {
            current.map { instrument ->
                async {
                    semaphore.withPermit {
                        val fetched = runCatching {
                            when {
                                finnhubKey.isNotBlank() && instrument.category == MarketCategory.US ->
                                    fetchFinnhubQuote(instrument, finnhubKey) ?: fetchYahooQuote(instrument)
                                twelveDataKey.isNotBlank() && instrument.category == MarketCategory.US ->
                                    fetchTwelveDataQuote(instrument, twelveDataKey) ?: fetchYahooQuote(instrument)
                                // Yahoo jest szybszy i stabilniejszy niz Stooq — Stooq zostaje jako awaryjne zrodlo.
                                !instrument.yahooSymbol.isNullOrBlank() ->
                                    fetchYahooQuote(instrument) ?: if (useStooqForGpw && instrument.stooqCode != null) fetchStooqQuote(instrument) else null
                                useStooqForGpw && instrument.stooqCode != null ->
                                    fetchStooqQuote(instrument)
                                else -> null
                            }
                        }.onFailure { err ->
                            warningRef.compareAndSet(
                                null,
                                "Niektóre notowania nie zostały odświeżone: ${SecretSanitizer.sanitize(err.message)}"
                            )
                        }.getOrNull()
                        fetched ?: instrument
                    }
                }
            }.awaitAll()
        }
        updated to warningRef.get()
    }

    private fun fetchYahooQuote(instrument: MarketInstrument): MarketInstrument? {
        val ySym = instrument.yahooSymbol?.takeIf { it.isNotBlank() } ?: return null
        val enc = URLEncoder.encode(ySym, "UTF-8")
        val req = Request.Builder()
            .url("https://query1.finance.yahoo.com/v8/finance/chart/$enc?range=5d&interval=1d")
            .header("User-Agent", "Mozilla/5.0 XTBAnalizatorAndroid/3.1")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val root = json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject ?: return null
            val chart = root["chart"] as? kotlinx.serialization.json.JsonObject ?: return null
            val resArr = chart["result"] as? kotlinx.serialization.json.JsonArray ?: return null
            val r0 = resArr.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
            val meta = r0["meta"] as? kotlinx.serialization.json.JsonObject ?: return null
            val price = (meta["regularMarketPrice"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return null
            val closesRaw = (((r0["indicators"] as? kotlinx.serialization.json.JsonObject)
                ?.get("quote") as? kotlinx.serialization.json.JsonArray)
                ?.firstOrNull() as? kotlinx.serialization.json.JsonObject)
                ?.get("close") as? kotlinx.serialization.json.JsonArray
            val validCloses = closesRaw?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() }.orEmpty()
            var prev = (meta["previousClose"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
            if (prev == null && validCloses.size >= 2) {
                val lastC = validCloses.last()
                prev = if (kotlin.math.abs(price - lastC) / maxOf(lastC, 1e-9) < 0.0005) validCloses[validCloses.size - 2] else lastC
            }
            if (prev == null) {
                prev = (meta["chartPreviousClose"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: price
            }
            val pct = if (prev > 0.0) ((price - prev) / prev) * 100.0 else 0.0
            return instrument.copy(
                lastPrice = price.round2(),
                previousClose = prev.round2(),
                changePercent = pct.round2(),
                dataSource = DataSourceBadge.YAHOO_LIVE.name,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    private fun fetchFinnhubQuote(instrument: MarketInstrument, apiKey: String): MarketInstrument? {
        val encoded = URLEncoder.encode(instrument.symbol, "UTF-8")
        val url = "https://finnhub.io/api/v1/quote?symbol=$encoded&token=$apiKey"
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 401 || response.code == 403) {
                    throw IllegalStateException("Finnhub odrzucił klucz API (HTTP ${response.code}).")
                }
                if (response.code == 429) {
                    throw IllegalStateException("Przekroczono limit zapytań Finnhub (HTTP 429).")
                }
                return null
            }
            val body = response.body?.string().orEmpty()
            val dto = json.decodeFromString<FinnhubQuoteDto>(body)
            if (dto.c <= 0.0) return null
            val pct = dto.dp ?: if (dto.pc > 0.0) ((dto.c - dto.pc) / dto.pc) * 100.0 else 0.0
            return instrument.copy(
                lastPrice = dto.c.round2(),
                previousClose = if (dto.pc > 0.0) dto.pc.round2() else instrument.previousClose,
                changePercent = pct.round2(),
                dataSource = DataSourceBadge.FINNHUB_LIVE.name,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    private fun fetchTwelveDataQuote(instrument: MarketInstrument, apiKey: String): MarketInstrument? {
        val encoded = URLEncoder.encode(instrument.symbol, "UTF-8")
        val url = "https://api.twelvedata.com/quote?symbol=$encoded&apikey=$apiKey"
        val request = Request.Builder().url(url).get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string().orEmpty()
            val dto = json.decodeFromString<TwelveDataQuoteDto>(body)
            if (dto.status == "error") return null
            val close = dto.close?.toDoubleOrNull() ?: return null
            val prev = dto.previous_close?.toDoubleOrNull() ?: instrument.previousClose
            val pct = dto.percent_change?.toDoubleOrNull()
                ?: if (prev > 0.0) ((close - prev) / prev) * 100.0 else 0.0
            return instrument.copy(
                lastPrice = close.round2(),
                previousClose = prev.round2(),
                changePercent = pct.round2(),
                dataSource = DataSourceBadge.FINNHUB_LIVE.name,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    /**
     * Format CSV Stooq: Symbol,Data,Czas,Otwarcie,Najwyzszy,Najnizszy,Zamkniecie,Wolumen
     */
    private fun fetchStooqQuote(instrument: MarketInstrument): MarketInstrument? {
        val code = instrument.stooqCode ?: return null
        val url = "https://stooq.pl/q/l/?s=$code&f=sd2t2ohlcv&h&e=csv"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "XTBAnalizatorAndroid/1.0")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val lines = response.body?.string().orEmpty().lines().filter { it.isNotBlank() }
            if (lines.size < 2) return null
            val cols = lines[1].split(",")
            if (cols.size < 7) return null
            val open = cols[3].toDoubleOrNull()
            val close = cols[6].toDoubleOrNull() ?: return null
            if (close <= 0.0) return null
            val base = if (open != null && open > 0.0) open else instrument.previousClose
            val pct = if (base > 0.0) ((close - base) / base) * 100.0 else 0.0
            return instrument.copy(
                lastPrice = close.round2(),
                previousClose = base.round2(),
                changePercent = pct.round2(),
                dataSource = DataSourceBadge.STOOQ_EOD.name,
                updatedAtEpochMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun fetchCandleHistory(
        yahooSymbol: String,
        stooqCode: String? = null,
        interval: String = "6mo",
        limit: Int = 180,
        preferredSource: String = "auto",
        timeframe: String? = null
    ): Pair<List<Candle>, String> = withContext(Dispatchers.IO) {
        val pref = preferredSource.lowercase()
        val ys = yahooSymbol.uppercase()
        val cryptoBase = when {
            ys.endsWith("-USD") -> ys.removeSuffix("-USD")
            ys in setOf("BTC", "ETH", "SOL", "XRP", "ADA", "DOGE") -> ys
            stooqCode?.lowercase()?.endsWith(".v") == true -> stooqCode.dropLast(2).uppercase()
            else -> null
        }
        val fxPair = when {
            ys.endsWith("=X") && ys.length == 8 -> ys.substring(0, 3) to ys.substring(3, 6)
            stooqCode?.length == 6 && stooqCode.uppercase() in setOf("EURPLN", "USDPLN", "GBPPLN", "CHFPLN", "EURUSD", "GBPUSD", "USDJPY") ->
                stooqCode.substring(0, 3).uppercase() to stooqCode.substring(3, 6).uppercase()
            else -> null
        }

        fun fromBinance(coin: String): List<Candle> = runCatching {
            val pair = "${coin}USDT"
            val (bInt, isIntra, barSec) = when (interval.lowercase()) {
                "1d" -> Triple("5m", true, 300L); "5d" -> Triple("15m", true, 900L); "1mo" -> Triple("1h", true, 3600L)
                "2y", "w" -> Triple("1w", false, 604800L); "5y", "m", "max" -> Triple("1M", false, 2592000L)
                else -> Triple("1d", false, 86400L)
            }
            val spanDays = when (interval.lowercase()) {
                "1d" -> 1L; "5d" -> 5L; "1mo" -> 30L; "3mo" -> 90L; "1y" -> 365L; "2y", "w" -> 730L; "5y", "m" -> 1825L; "max" -> 3650L; else -> 180L
            }
            val expected = ((spanDays * 86400L) / barSec).toInt().coerceIn(10, 480)
            val lim = minOf(limit.coerceIn(20, 480), expected)
            val startMs = java.time.Instant.now().minusSeconds(spanDays * 86400L).toEpochMilli()
            val url = "https://api.binance.com/api/v3/klines?symbol=$pair&interval=$bInt&startTime=$startMs&limit=$lim"
            httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { el ->
                    val r = el as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                    if (r.size < 5) return@mapNotNull null
                    val tsMs = (r[0] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: return@mapNotNull null
                    val zdt = java.time.Instant.ofEpochMilli(tsMs).atZone(java.time.ZoneOffset.UTC)
                    val dStr = if (isIntra) zdt.toLocalDateTime().toString().replace('T', ' ').take(16) else zdt.toLocalDate().toString()
                    Candle(
                        dStr,
                        (r[1] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[2] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[3] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[4] as kotlinx.serialization.json.JsonPrimitive).content.toDouble()
                    )
                }.takeLast(limit.coerceIn(20, 400))
            }
        }.getOrDefault(emptyList())

        fun fromKraken(coin: String): List<Candle> = runCatching {
            val kCoin = if (coin == "BTC") "XBT" else coin
            val pair = "${kCoin}USD"
            val (kInt, isIntra) = when (interval.lowercase()) {
                "1d" -> 5 to true; "5d" -> 15 to true; "1mo" -> 60 to true
                "2y", "w" -> 10080 to false; "5y", "m", "max" -> 21600 to false
                else -> 1440 to false
            }
            val url = "https://api.kraken.com/0/public/OHLC?pair=$pair&interval=$kInt"
            httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val res = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject)
                    ?.get("result") as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                val k = res.keys.firstOrNull { it != "last" } ?: return@runCatching emptyList()
                val arr = res[k] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { el ->
                    val r = el as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                    if (r.size < 5) return@mapNotNull null
                    val ts = (r[0] as kotlinx.serialization.json.JsonPrimitive).content.toLong()
                    val zdt = java.time.Instant.ofEpochSecond(ts).atZone(java.time.ZoneOffset.UTC)
                    val dStr = if (isIntra) zdt.toLocalDateTime().toString().replace('T', ' ').take(16) else zdt.toLocalDate().toString()
                    Candle(
                        dStr,
                        (r[1] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[2] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[3] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[4] as kotlinx.serialization.json.JsonPrimitive).content.toDouble()
                    )
                }.takeLast(limit.coerceIn(20, 400))
            }
        }.getOrDefault(emptyList())

        fun fromCoinbase(coin: String): List<Candle> = runCatching {
            val product = "${coin}-USD"
            val (gran, maxBuckets, isIntra) = when (interval.lowercase()) {
                "1d" -> Triple(300, 288, true); "5d" -> Triple(900, 280, true); "1mo" -> Triple(3600, 280, true)
                "3mo" -> Triple(86400, 90, false)
                else -> Triple(86400, 180, false)
            }
            val end = java.time.Instant.now().epochSecond
            val sIso = java.time.Instant.ofEpochSecond(end - gran.toLong() * maxBuckets).toString()
            val eIso = java.time.Instant.ofEpochSecond(end).toString()
            val url = "https://api.exchange.coinbase.com/products/$product/candles?granularity=$gran&start=${URLEncoder.encode(sIso, "UTF-8")}&end=${URLEncoder.encode(eIso, "UTF-8")}"
            httpClient.newCall(Request.Builder().url(url).header("User-Agent", "XTBAnalizatorAndroid/3.1").get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { el ->
                    val r = el as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                    if (r.size < 5) return@mapNotNull null
                    val ts = (r[0] as kotlinx.serialization.json.JsonPrimitive).content.toLong()
                    val zdt = java.time.Instant.ofEpochSecond(ts).atZone(java.time.ZoneOffset.UTC)
                    val dStr = if (isIntra) zdt.toLocalDateTime().toString().replace('T', ' ').take(16) else zdt.toLocalDate().toString()
                    Candle(
                        dStr,
                        (r[3] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[2] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[1] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[4] as kotlinx.serialization.json.JsonPrimitive).content.toDouble()
                    )
                }.sortedBy { it.date }.takeLast(minOf(limit, maxBuckets))
            }
        }.getOrDefault(emptyList())

        fun fromCoinGecko(coin: String): List<Candle> = runCatching {
            val cid = when (coin) {
                "BTC" -> "bitcoin"; "ETH" -> "ethereum"; "SOL" -> "solana"; "XRP" -> "ripple"; else -> coin.lowercase()
            }
            val days = when (interval.lowercase()) { "1d" -> "1"; "5d" -> "7"; "1mo" -> "30"; "3mo" -> "90"; "1y" -> "365"; else -> "180" }
            val url = "https://api.coingecko.com/api/v3/coins/$cid/ohlc?vs_currency=usd&days=$days"
            httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { el ->
                    val r = el as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                    if (r.size < 5) return@mapNotNull null
                    val tsMs = (r[0] as kotlinx.serialization.json.JsonPrimitive).content.toDouble().toLong()
                    val dStr = java.time.Instant.ofEpochMilli(tsMs).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                    Candle(
                        dStr,
                        (r[1] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[2] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[3] as kotlinx.serialization.json.JsonPrimitive).content.toDouble(),
                        (r[4] as kotlinx.serialization.json.JsonPrimitive).content.toDouble()
                    )
                }.takeLast(limit.coerceIn(20, 400))
            }
        }.getOrDefault(emptyList())

        fun fromFrankfurter(base: String, quote: String): List<Candle> = runCatching {
            val days = when (interval.lowercase()) { "1d", "5d" -> 14L; "1mo" -> 35L; "3mo" -> 95L; "1y" -> 370L; "5y", "max" -> 1825L; else -> 185L }
            val endD = java.time.LocalDate.now()
            val startD = endD.minusDays(days)
            val url = "https://api.frankfurter.dev/v1/$startD..$endD?base=$base&symbols=$quote"
            httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val rates = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject)
                    ?.get("rates") as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                var prev: Double? = null
                rates.keys.sorted().mapNotNull { d ->
                    val v = ((rates[d] as? kotlinx.serialization.json.JsonObject)?.get(quote) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val o = prev ?: v
                    prev = v
                    Candle(d, o, maxOf(o, v), minOf(o, v), v)
                }.takeLast(limit.coerceIn(20, 400))
            }
        }.getOrDefault(emptyList())

        fun fromYahoo(): List<Candle> = runCatching {
            val tf = timeframe?.uppercase()
            val range = interval.lowercase().let { if (it == "1m") "1mo" else it }
            val (rng, yInt, isIntraday) = if (tf != null) {
                when (tf) {
                    "M1" -> (if (range in setOf("1d", "5d")) range else "5d") to Triple("1m", true, false)
                    "M5", "M15", "M30" -> (if (range in setOf("1d", "5d", "1mo")) range else "1mo") to Triple(mapOf("M5" to "5m", "M15" to "15m", "M30" to "30m").getValue(tf), true, false)
                    "H1", "H4" -> (if (range in setOf("1d", "5d", "1mo", "3mo", "6mo", "1y", "2y")) range else "2y") to Triple("1h", true, false)
                    "D1" -> range to Triple("1d", false, false)
                    "W1" -> (if (range in setOf("1mo", "3mo", "6mo", "1y", "2y", "5y", "max")) range else "1y") to Triple("1wk", false, false)
                    "MN1" -> (if (range in setOf("3mo", "6mo", "1y", "2y", "5y", "max")) range else "5y") to Triple("1mo", false, false)
                    else -> return@runCatching emptyList<Candle>()
                }.let { (requestedRange, bars) -> Triple(requestedRange, bars.first, bars.second) }
            } else when (interval.lowercase()) {
                "1d" -> Triple("1d", "5m", true)
                "5d" -> Triple("5d", "15m", true)
                "1mo" -> Triple("1mo", "1h", true)
                "3mo" -> Triple("3mo", "1d", false)
                "1y" -> Triple("1y", "1d", false)
                "2yd" -> Triple("2y", "1d", false)
                "2y", "w" -> Triple("2y", "1wk", false)
                "5y", "m" -> Triple("5y", "1mo", false)
                "max" -> Triple("max", "1mo", false)
                else -> Triple("6mo", "1d", false)
            }
            val enc = URLEncoder.encode(yahooSymbol, "UTF-8")
            val req = Request.Builder()
                .url("https://query1.finance.yahoo.com/v8/finance/chart/$enc?range=$rng&interval=$yInt")
                .header("User-Agent", "Mozilla/5.0 XTBAnalizatorAndroid/3.1")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty())
                val obj = (root as? kotlinx.serialization.json.JsonObject)?.get("chart") as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                val resArr = obj["result"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                val r0 = resArr.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                val tsArr = r0["timestamp"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                val ind = r0["indicators"] as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                val qArr = ind["quote"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                val q0 = qArr.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                val oArr = q0["open"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                val hArr = q0["high"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                val lArr = q0["low"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                val cArr = q0["close"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                val out = mutableListOf<Candle>()
                val timed = mutableListOf<Pair<Long, Candle>>()
                for (i in tsArr.indices) {
                    val o = (oArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val h = (hArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val l = (lArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val c = (cArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val ts = (tsArr[i] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                    val zdt = java.time.Instant.ofEpochSecond(ts).atZone(java.time.ZoneOffset.UTC)
                    val dStr = if (isIntraday) zdt.toLocalDateTime().toString().replace('T', ' ').take(16) else zdt.toLocalDate().toString()
                    val volume = (q0["volume"] as? kotlinx.serialization.json.JsonArray)?.getOrNull(i)?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() } ?: 0L
                    val candle = Candle(dStr, o, h, l, c, volume)
                    out.add(candle)
                    timed.add(ts to candle)
                }
                val resolved = if (tf == "H4") {
                    timed.groupBy { it.first / 14_400L }.values.mapNotNull { group ->
                        val bars = group.map { it.second }.sortedBy { it.date }
                        if (bars.isEmpty()) null else Candle(bars.first().date, bars.first().open, bars.maxOf { it.high }, bars.minOf { it.low }, bars.last().close, bars.sumOf { it.volume })
                    }
                } else out
                resolved.takeLast(limit.coerceIn(20, 520))
            }
        }.getOrDefault(emptyList())

        fun fromBitstamp(coin: String): List<Candle> = runCatching {
            val pair = "${coin.lowercase()}usd"
            val (stepSec, isIntra) = when (interval.lowercase()) {
                "1d" -> 300L to true
                "5d" -> 900L to true
                "1mo" -> 3600L to true
                "2y", "w" -> 259200L to false
                "5y", "m", "max" -> 259200L to false
                else -> 86400L to false
            }
            val spanDays = when (interval.lowercase()) {
                "1d" -> 1L; "5d" -> 5L; "1mo" -> 30L; "3mo" -> 90L; "1y" -> 365L; "2y", "w" -> 730L; "5y", "m" -> 1825L; "max" -> 3650L; else -> 180L
            }
            val startSec = java.time.Instant.now().minusSeconds(spanDays * 86400L).epochSecond
            val lim = minOf(limit.coerceIn(20, 1000), 1000)
            val url = "https://www.bitstamp.net/api/v2/ohlc/$pair/?step=$stepSec&limit=$lim&start=$startSec"
            httpClient.newCall(Request.Builder().url(url).header("User-Agent", "XTBAnalizatorAndroid/3.2").get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val data = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject)
                    ?.get("data") as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                val arr = data["ohlc"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { el ->
                    val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                    val ts = (o["timestamp"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
                    val op = (o["open"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val hi = (o["high"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val lo = (o["low"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val cl = (o["close"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val vol = (o["volume"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()?.toLong() ?: 0L
                    val zdt = java.time.Instant.ofEpochSecond(ts).atZone(java.time.ZoneOffset.UTC)
                    val dStr = if (isIntra) zdt.toLocalDateTime().toString().replace('T', ' ').take(16) else zdt.toLocalDate().toString()
                    Candle(dStr, op, hi, lo, cl, vol)
                }.sortedBy { it.date }.takeLast(limit.coerceIn(20, 520))
            }
        }.getOrDefault(emptyList())

        fun fromOkx(coin: String): List<Candle> = runCatching {
            val instId = "${coin.uppercase()}-USDT"
            val bar = when (interval.lowercase()) {
                "1d" -> "5m"; "5d" -> "15m"; "1mo" -> "1H"
                "2y", "w" -> "1W"; "5y", "m", "max" -> "1M"
                else -> "1D"
            }
            val isIntra = bar.endsWith("m") || bar.endsWith("H")
            val lim = when {
                isIntra -> 300
                else -> limit.coerceIn(20, 300)
            }
            val url = "https://www.okx.com/api/v5/market/candles?instId=$instId&bar=$bar&limit=$lim"
            httpClient.newCall(Request.Builder().url(url).header("User-Agent", "XTBAnalizatorAndroid/3.2").get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject ?: return@runCatching emptyList()
                val arr = root["data"] as? kotlinx.serialization.json.JsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { el ->
                    val r = el as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                    if (r.size < 5) return@mapNotNull null
                    val tsMs = (r[0] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: return@mapNotNull null
                    val op = (r[1] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val hi = (r[2] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val lo = (r[3] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val cl = (r[4] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: return@mapNotNull null
                    val zdt = java.time.Instant.ofEpochMilli(tsMs).atZone(java.time.ZoneOffset.UTC)
                    val dStr = if (isIntra) zdt.toLocalDateTime().toString().replace('T', ' ').take(16) else zdt.toLocalDate().toString()
                    Candle(dStr, op, hi, lo, cl)
                }.sortedBy { it.date }.takeLast(lim)
            }
        }.getOrDefault(emptyList())

        fun fromStooq(): List<Candle> {
            val sc = stooqCode?.takeIf { it.isNotBlank() } ?: return emptyList()
            val sInt = if (interval in setOf("d", "w", "m")) interval else "d"
            return runCatching {
                val req = Request.Builder()
                    .url("https://stooq.pl/q/d/l/?s=${URLEncoder.encode(sc, "UTF-8")}&i=$sInt")
                    .header("User-Agent", "XTBAnalizatorAndroid/3.1")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<Candle>()
                    resp.body?.string().orEmpty().lines().filter { it.isNotBlank() }.drop(1).mapNotNull { ln ->
                        val cols = ln.split(",")
                        if (cols.size < 5) return@mapNotNull null
                        val o = cols[1].toDoubleOrNull() ?: return@mapNotNull null
                        val h = cols[2].toDoubleOrNull() ?: return@mapNotNull null
                        val l = cols[3].toDoubleOrNull() ?: return@mapNotNull null
                        val c = cols[4].toDoubleOrNull() ?: return@mapNotNull null
                        Candle(cols[0], o, h, l, c)
                    }.takeLast(limit.coerceIn(20, 480))
                }
            }.getOrDefault(emptyList())
        }

        val autoOrder = when {
            cryptoBase != null -> listOf("binance", "kraken", "coinbase", "bitstamp", "okx", "yahoo", "coingecko", "stooq")
            fxPair != null -> listOf("yahoo", "frankfurter", "stooq")
            else -> listOf("yahoo", "stooq")
        }
        // Jawne zrodlo, ktore zawiedzie, automatycznie schodzi do listy awaryjnej (jak na PC).
        val order = if (timeframe != null) listOf("yahoo") else if (pref == "auto") autoOrder else (listOf(pref) + autoOrder).distinct()

        for (src in order) {
            val data = when (src) {
                "binance" -> cryptoBase?.let { fromBinance(it) }.orEmpty()
                "kraken" -> cryptoBase?.let { fromKraken(it) }.orEmpty()
                "coinbase" -> cryptoBase?.let { fromCoinbase(it) }.orEmpty()
                "bitstamp" -> cryptoBase?.let { fromBitstamp(it) }.orEmpty()
                "okx" -> cryptoBase?.let { fromOkx(it) }.orEmpty()
                "coingecko" -> cryptoBase?.let { fromCoinGecko(it) }.orEmpty()
                "frankfurter" -> fxPair?.let { (b, q) -> fromFrankfurter(b, q) }.orEmpty()
                "yahoo" -> fromYahoo()
                "stooq" -> fromStooq()
                else -> emptyList()
            }
            if (data.size >= 5) {
                val label = when (src) {
                    "binance" -> "Binance"
                    "kraken" -> "Kraken"
                    "coinbase" -> "Coinbase"
                    "bitstamp" -> "Bitstamp"
                    "okx" -> "OKX"
                    "coingecko" -> "CoinGecko"
                    "frankfurter" -> "Frankfurter (ECB)"
                    "yahoo" -> "Yahoo Finance"
                    "stooq" -> "Stooq"
                    else -> src
                }
                return@withContext data to label
            }
        }
        emptyList<Candle>() to "Brak danych ($pref)"
    }

    suspend fun fetchNbpRate(currency: String, isoDate: String? = null): Double? = withContext(Dispatchers.IO) {
        val c = currency.uppercase().trim()
        if (c == "PLN") return@withContext 1.0
        val urls = mutableListOf<String>()
        if (!isoDate.isNullOrBlank() && Regex("""^\d{4}-\d{2}-\d{2}$""").matches(isoDate)) {
            runCatching {
                val target = java.time.LocalDate.parse(isoDate).minusDays(1)
                val start = target.minusDays(7)
                urls.add("https://api.nbp.pl/api/exchangerates/rates/a/${c.lowercase()}/$start/$target/?format=json")
            }
        }
        urls.add("https://api.nbp.pl/api/exchangerates/rates/a/${c.lowercase()}/last/1/?format=json")
        for (u in urls) {
            val found = runCatching {
                val req = Request.Builder().url(u).header("User-Agent", "XTBAnalizatorAndroid/3.1").get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val rates = (json.parseToJsonElement(resp.body?.string().orEmpty()) as? kotlinx.serialization.json.JsonObject)
                        ?.get("rates") as? kotlinx.serialization.json.JsonArray ?: return@runCatching null
                    val last = rates.lastOrNull() as? kotlinx.serialization.json.JsonObject ?: return@runCatching null
                    (last["mid"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
                }
            }.getOrNull()
            if (found != null && found > 0.0) return@withContext found
        }
        null
    }

    private fun Double.round2(): Double = (this * 100.0).roundToLong() / 100.0
}
