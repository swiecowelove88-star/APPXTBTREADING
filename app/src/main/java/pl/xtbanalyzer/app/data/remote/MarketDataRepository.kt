package pl.xtbanalyzer.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import pl.xtbanalyzer.app.domain.analysis.Candle
import pl.xtbanalyzer.app.domain.model.DataSourceBadge
import pl.xtbanalyzer.app.domain.model.MarketCategory
import pl.xtbanalyzer.app.domain.model.MarketInstrument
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
    fun baseCatalog(watchedSymbols: Set<String>): List<MarketInstrument> = listOf(
        MarketInstrument(
            symbol = "NVDA", xtbSymbol = "NVDA.US", name = "NVIDIA Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "nvda.us",
            lastPrice = 138.40, previousClose = 134.90, changePercent = 2.59,
            isWatched = "NVDA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "AAPL", xtbSymbol = "AAPL.US", name = "Apple Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "aapl.us",
            lastPrice = 248.15, previousClose = 246.40, changePercent = 0.71,
            isWatched = "AAPL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "MSFT", xtbSymbol = "MSFT.US", name = "Microsoft Corp.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "msft.us",
            lastPrice = 442.80, previousClose = 439.10, changePercent = 0.84,
            isWatched = "MSFT" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "TSLA", xtbSymbol = "TSLA.US", name = "Tesla Inc.",
            categoryName = MarketCategory.US.name, currency = "USD", stooqCode = "tsla.us",
            lastPrice = 398.20, previousClose = 411.50, changePercent = -3.23,
            isWatched = "TSLA" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CDR.PL", xtbSymbol = "CDR.PL", name = "CD PROJEKT S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "cdr",
            lastPrice = 189.60, previousClose = 184.20, changePercent = 2.93,
            isWatched = "CDR.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PKO.PL", xtbSymbol = "PKO.PL", name = "PKO Bank Polski",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "pko",
            lastPrice = 64.18, previousClose = 63.70, changePercent = 0.75,
            isWatched = "PKO.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "PKN.PL", xtbSymbol = "PKN.PL", name = "ORLEN S.A.",
            categoryName = MarketCategory.GPW.name, currency = "PLN", stooqCode = "pkn",
            lastPrice = 51.45, previousClose = 52.30, changePercent = -1.63,
            isWatched = "PKN.PL" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "CSPX.UK", xtbSymbol = "CSPX.UK", name = "iShares Core S&P 500 UCITS ETF",
            categoryName = MarketCategory.ETF_COMMODITIES.name, currency = "USD", stooqCode = "cspx.uk",
            lastPrice = 612.30, previousClose = 609.40, changePercent = 0.48,
            isWatched = "CSPX.UK" in watchedSymbols
        ),
        MarketInstrument(
            symbol = "GLD", xtbSymbol = "GOLD", name = "Złoto (SPDR Gold Trust ETF)",
            categoryName = MarketCategory.ETF_COMMODITIES.name, currency = "USD", stooqCode = "gld.us",
            lastPrice = 247.90, previousClose = 245.55, changePercent = 0.96,
            isWatched = "GLD" in watchedSymbols
        )
    )

    suspend fun refreshInstruments(
        current: List<MarketInstrument>,
        finnhubKey: String,
        twelveDataKey: String,
        useStooqForGpw: Boolean
    ): Pair<List<MarketInstrument>, String?> = withContext(Dispatchers.IO) {
        var warning: String? = null
        val updated = current.map { instrument ->
            val fetched = runCatching {
                when {
                    instrument.category == MarketCategory.GPW && useStooqForGpw && instrument.stooqCode != null ->
                        fetchStooqQuote(instrument)
                    finnhubKey.isNotBlank() && instrument.category != MarketCategory.GPW && !instrument.symbol.endsWith(".UK") ->
                        fetchFinnhubQuote(instrument, finnhubKey)
                    twelveDataKey.isNotBlank() && instrument.category != MarketCategory.GPW ->
                        fetchTwelveDataQuote(instrument, twelveDataKey)
                    useStooqForGpw && instrument.stooqCode != null ->
                        fetchStooqQuote(instrument)
                    else -> null
                }
            }.onFailure { err ->
                warning = "Niektóre notowania nie zostały odświeżone: ${SecretSanitizer.sanitize(err.message)}"
            }.getOrNull()

            fetched ?: instrument
        }
        updated to warning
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
        preferredSource: String = "auto"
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
            val (rng, yInt, isIntraday) = when (interval.lowercase()) {
                "1d" -> Triple("1d", "5m", true)
                "5d" -> Triple("5d", "15m", true)
                "1mo" -> Triple("1mo", "1h", true)
                "3mo" -> Triple("3mo", "1d", false)
                "1y" -> Triple("1y", "1d", false)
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
                for (i in tsArr.indices) {
                    val o = (oArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val h = (hArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val l = (lArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val c = (cArr.getOrNull(i) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() ?: continue
                    val ts = (tsArr[i] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                    val zdt = java.time.Instant.ofEpochSecond(ts).atZone(java.time.ZoneOffset.UTC)
                    val dStr = if (isIntraday) zdt.toLocalDateTime().toString().replace('T', ' ').take(16) else zdt.toLocalDate().toString()
                    out.add(Candle(dStr, o, h, l, c))
                }
                out.takeLast(limit.coerceIn(20, 480))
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

        val order = when (pref) {
            "auto" -> when {
                cryptoBase != null -> listOf("binance", "kraken", "coinbase", "yahoo", "coingecko", "stooq")
                fxPair != null -> listOf("yahoo", "frankfurter", "stooq")
                else -> listOf("yahoo", "stooq")
            }
            else -> listOf(pref)
        }

        for (src in order) {
            val data = when (src) {
                "binance" -> cryptoBase?.let { fromBinance(it) }.orEmpty()
                "kraken" -> cryptoBase?.let { fromKraken(it) }.orEmpty()
                "coinbase" -> cryptoBase?.let { fromCoinbase(it) }.orEmpty()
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
