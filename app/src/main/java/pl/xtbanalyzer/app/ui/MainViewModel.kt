package pl.xtbanalyzer.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pl.xtbanalyzer.app.data.remote.AiProviderClient
import pl.xtbanalyzer.app.data.remote.EmailSender
import pl.xtbanalyzer.app.data.remote.MarketDataRepository
import pl.xtbanalyzer.app.data.remote.NewsRepository
import pl.xtbanalyzer.app.data.storage.SecureSettingsStore
import org.json.JSONArray
import org.json.JSONObject
import pl.xtbanalyzer.app.domain.model.AiProviderConfig
import pl.xtbanalyzer.app.domain.model.AiProviderType
import pl.xtbanalyzer.app.domain.model.AlertHistoryItem
import pl.xtbanalyzer.app.domain.analysis.Candle
import pl.xtbanalyzer.app.domain.analysis.MegaTradingEngine
import pl.xtbanalyzer.app.domain.analysis.TechnicalIndicators
import pl.xtbanalyzer.app.domain.model.AlertPreferences
import pl.xtbanalyzer.app.domain.model.EmailDeliveryMode
import pl.xtbanalyzer.app.domain.model.EmailSettings
import pl.xtbanalyzer.app.domain.model.InstrumentAnalysis
import pl.xtbanalyzer.app.domain.model.MarketCategory
import pl.xtbanalyzer.app.domain.model.MarketDataSettings
import pl.xtbanalyzer.app.domain.model.CompanyResearchData
import pl.xtbanalyzer.app.domain.model.MarketInstrument
import pl.xtbanalyzer.app.domain.model.MarketSessionState
import pl.xtbanalyzer.app.domain.model.NewsArticle
import pl.xtbanalyzer.app.domain.model.SentimentType
import pl.xtbanalyzer.app.notifications.MarketHoursCalculator
import pl.xtbanalyzer.app.notifications.NotificationHelper
import java.util.UUID

data class MainUiState(
    val instruments: List<MarketInstrument> = emptyList(),
    val analyses: Map<String, InstrumentAnalysis> = emptyMap(),
    val chartCandles: Map<String, List<Candle>> = emptyMap(),
    val chartSources: Map<String, String> = emptyMap(),
    val chartIntervals: Map<String, String> = emptyMap(),
    val chartTimeframes: Map<String, String> = emptyMap(),
    val companyResearch: Map<String, CompanyResearchData> = emptyMap(),
    val companyResearchLoading: Set<String> = emptySet(),
    val analyzingSymbols: Set<String> = emptySet(),
    val news: List<NewsArticle> = emptyList(),
    val newsSearchQuery: String = "",
    val newsSourcesStatus: String = "Gotowy do wyszukiwania",
    val newsRiskReport: pl.xtbanalyzer.app.data.remote.NewsRiskReport? = null,
    val selectedCategory: MarketCategory = MarketCategory.ALL,
    val selectedSentimentFilter: SentimentType? = null,
    val searchQuery: String = "",
    val gpwSession: MarketSessionState = MarketHoursCalculator.gpwSessionState(),
    val usSession: MarketSessionState = MarketHoursCalculator.usSessionState(),
    val providerConfigs: List<AiProviderConfig> = AiProviderType.entries.map {
        AiProviderConfig(type = it, isActive = it == AiProviderType.GROQ)
    },
    val marketDataSettings: MarketDataSettings = MarketDataSettings(),
    val emailSettings: EmailSettings = EmailSettings(),
    val alertPreferences: AlertPreferences = AlertPreferences(),
    val alertHistory: List<AlertHistoryItem> = emptyList(),
    val isRefreshingMarket: Boolean = false,
    val isRefreshingNews: Boolean = false,
    val isSendingEmail: Boolean = false,
    val isTestingProvider: Boolean = false,
    val isLoadingModels: Boolean = false,
    val availableModels: List<String> = emptyList(),
    val providerTestMessage: String? = null,
    val userBannerMessage: String? = null,
    val borysekMessages: List<BorysekChatMessage> = emptyList(),
    val isBorysekThinking: Boolean = false,
    val aiTrackRecords: List<AiTrackRecord> = emptyList()
)

data class BorysekChatMessage(val fromUser: Boolean, val text: String)

data class AiTrackRecord(
    val symbol: String,
    val xtbSymbol: String,
    val verdict: String,
    val priceAtCall: Double,
    val chance: Int,
    val provider: String,
    val timestampEpochMs: Long
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SecureSettingsStore(application)
    private val marketRepo = MarketDataRepository()
    private val newsRepo = NewsRepository()
    private val aiClient = AiProviderClient()
    private val emailSender = EmailSender()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val customPrefs
        get() = getApplication<Application>().getSharedPreferences("xtb_custom_instruments", android.content.Context.MODE_PRIVATE)
    private val aiTrackPrefs
        get() = getApplication<Application>().getSharedPreferences("xtb_ai_track", android.content.Context.MODE_PRIVATE)

    init {
        _uiState.update { it.copy(aiTrackRecords = loadAiTrackRecords()) }
        observeSettings()
        bootstrapData()
    }

    private fun buildCatalog(watched: Set<String>): List<MarketInstrument> {
        val custom = loadCustomInstruments().map { it.copy(isWatched = it.symbol in watched) }
        return (marketRepo.baseCatalog(watched) + custom).distinctBy { it.symbol }
    }

    private fun loadCustomInstruments(): List<MarketInstrument> {
        val raw = customPrefs.getString("items", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                val symbol = o.optString("symbol").trim()
                if (symbol.isBlank()) return@mapNotNull null
                MarketInstrument(
                    symbol = symbol,
                    xtbSymbol = o.optString("xtbSymbol", symbol),
                    name = o.optString("name", symbol),
                    categoryName = o.optString("categoryName", MarketCategory.US.name),
                    currency = o.optString("currency", "USD"),
                    stooqCode = o.optString("stooqCode").takeIf { it.isNotBlank() },
                    yahooSymbol = o.optString("yahooSymbol").takeIf { it.isNotBlank() },
                    lastPrice = 0.0,
                    previousClose = 0.0,
                    changePercent = 0.0,
                    dataSource = pl.xtbanalyzer.app.domain.model.DataSourceBadge.DEMO.name
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun persistCustomInstruments(list: List<MarketInstrument>) {
        val arr = JSONArray()
        list.forEach { inst ->
            arr.put(JSONObject().apply {
                put("symbol", inst.symbol)
                put("xtbSymbol", inst.xtbSymbol)
                put("name", inst.name)
                put("categoryName", inst.categoryName)
                put("currency", inst.currency)
                put("stooqCode", inst.stooqCode ?: "")
                put("yahooSymbol", inst.yahooSymbol ?: "")
            })
        }
        customPrefs.edit().putString("items", arr.toString()).apply()
    }

    private fun loadAiTrackRecords(): List<AiTrackRecord> {
        val raw = aiTrackPrefs.getString("records", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val o = arr.optJSONObject(idx) ?: return@mapNotNull null
                val symbol = o.optString("symbol")
                if (symbol.isBlank()) return@mapNotNull null
                AiTrackRecord(
                    symbol = symbol,
                    xtbSymbol = o.optString("xtbSymbol", symbol),
                    verdict = o.optString("verdict", "NIE"),
                    priceAtCall = o.optDouble("priceAtCall", 0.0),
                    chance = o.optInt("chance", 50),
                    provider = o.optString("provider", ""),
                    timestampEpochMs = o.optLong("timestampEpochMs", 0L)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun persistAiTrackRecords(list: List<AiTrackRecord>) {
        val arr = JSONArray()
        list.forEach { rec ->
            arr.put(JSONObject().apply {
                put("symbol", rec.symbol)
                put("xtbSymbol", rec.xtbSymbol)
                put("verdict", rec.verdict)
                put("priceAtCall", rec.priceAtCall)
                put("chance", rec.chance)
                put("provider", rec.provider)
                put("timestampEpochMs", rec.timestampEpochMs)
            })
        }
        aiTrackPrefs.edit().putString("records", arr.toString()).apply()
    }

    fun addCustomInstrument(rawSymbol: String, rawName: String) {
        val sym = rawSymbol.trim().uppercase().replace(" ", "")
        if (sym.isBlank()) {
            _uiState.update { it.copy(userBannerMessage = "Wpisz symbol instrumentu (np. AMD, XTB.PL, BTC-USD).") }
            return
        }
        val existing = _uiState.value.instruments.any { it.symbol.equals(sym, ignoreCase = true) }
        if (existing) {
            _uiState.update { it.copy(userBannerMessage = "$sym jest już na liście instrumentów.") }
            return
        }
        val category: MarketCategory
        val yahoo: String
        val stooq: String?
        val currency: String
        when {
            sym.endsWith(".PL") -> {
                category = MarketCategory.GPW; yahoo = sym.removeSuffix(".PL") + ".WA"
                stooq = sym.removeSuffix(".PL").lowercase(); currency = "PLN"
            }
            sym.endsWith(".WA") -> {
                category = MarketCategory.GPW; yahoo = sym
                stooq = sym.removeSuffix(".WA").lowercase(); currency = "PLN"
            }
            sym.endsWith(".US") -> {
                category = MarketCategory.US; yahoo = sym.removeSuffix(".US")
                stooq = yahoo.lowercase() + ".us"; currency = "USD"
            }
            sym.endsWith(".DE") -> {
                category = MarketCategory.EUROPE; yahoo = sym
                stooq = sym.lowercase(); currency = "EUR"
            }
            sym.endsWith(".UK") -> {
                category = MarketCategory.EUROPE; yahoo = sym.removeSuffix(".UK") + ".L"
                stooq = sym.lowercase(); currency = "GBP"
            }
            sym.endsWith("=X") -> {
                category = MarketCategory.FOREX_CRYPTO; yahoo = sym
                stooq = sym.removeSuffix("=X").lowercase(); currency = if (sym.endsWith("PLN=X")) "PLN" else "USD"
            }
            sym.endsWith("-USD") -> {
                category = MarketCategory.FOREX_CRYPTO; yahoo = sym
                stooq = sym.removeSuffix("-USD").lowercase() + ".v"; currency = "USD"
            }
            else -> {
                category = MarketCategory.US; yahoo = sym; stooq = sym.lowercase() + ".us"; currency = "USD"
            }
        }
        val inst = MarketInstrument(
            symbol = sym,
            xtbSymbol = if (sym.endsWith(".PL") || sym.endsWith(".DE") || sym.endsWith(".UK")) sym else sym,
            name = rawName.trim().ifBlank { sym },
            categoryName = category.name,
            currency = currency,
            stooqCode = stooq,
            yahooSymbol = yahoo,
            lastPrice = 0.0,
            previousClose = 0.0,
            changePercent = 0.0,
            dataSource = pl.xtbanalyzer.app.domain.model.DataSourceBadge.DEMO.name,
            updatedAtEpochMs = System.currentTimeMillis()
        )
        val customList = loadCustomInstruments() + inst
        persistCustomInstruments(customList)
        _uiState.update {
            it.copy(
                instruments = it.instruments + inst,
                userBannerMessage = "Dodano $sym. Pobieram notowanie..."
            )
        }
        refreshMarket()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            combine(
                store.providerConfigsFlow,
                store.marketDataSettingsFlow,
                store.emailSettingsFlow,
                store.alertPreferencesFlow,
                store.watchedSymbolsFlow
            ) { providers, dataCfg, emailCfg, alertCfg, watched ->
                Tuple5(providers, dataCfg, emailCfg, alertCfg, watched)
            }.collect { (providers, dataCfg, emailCfg, alertCfg, watched) ->
                _uiState.update { state ->
                    val currentInstruments = if (state.instruments.isEmpty()) {
                        buildCatalog(watched)
                    } else {
                        val existingSymbols = state.instruments.map { it.symbol }.toSet()
                        state.instruments.map { it.copy(isWatched = it.symbol in watched) } +
                            loadCustomInstruments().filter { it.symbol !in existingSymbols }
                                .map { it.copy(isWatched = it.symbol in watched) }
                    }
                    state.copy(
                        instruments = currentInstruments,
                        providerConfigs = providers,
                        marketDataSettings = dataCfg,
                        emailSettings = emailCfg,
                        alertPreferences = alertCfg
                    )
                }
            }
        }
    }

    private fun bootstrapData() {
        viewModelScope.launch {
            val watched = store.watchedSymbolsFlow.first()
            val catalog = buildCatalog(watched)
            val baseline = catalog.filter { instrument ->
                instrument.lastPrice > 0.0 && instrument.sourceBadge != pl.xtbanalyzer.app.domain.model.DataSourceBadge.DEMO
            }.associate { inst ->
                inst.symbol to aiClient.buildLocalBaselineEstimate(inst, emptyList())
            }
            val now = System.currentTimeMillis()
            _uiState.update {
                it.copy(
                    instruments = catalog,
                    news = emptyList(),
                    newsSourcesStatus = "Pobieranie prawdziwych wiadomości ze źródeł...",
                    analyses = baseline,
                    alertHistory = listOf(
                        AlertHistoryItem(
                            id = UUID.randomUUID().toString(),
                            title = "Monitoring sesji aktywny",
                            message = "Harmonogram alertów GPW (09:00–17:00) i NYSE/NASDAQ (ET) został zaplanowany.",
                            timestampEpochMs = now,
                            typeLabel = "Sesja"
                        )
                    )
                )
            }
            refreshAll()
        }
    }

    fun refreshAll() {
        refreshMarket()
        refreshNews()
    }

    fun loadChart(symbol: String, interval: String = "6mo", timeframe: String? = null, force: Boolean = false) {
        val instrument = _uiState.value.instruments.firstOrNull { it.symbol == symbol } ?: return
        val selectedTimeframe = timeframe ?: _uiState.value.chartTimeframes[symbol]
        if (!force && _uiState.value.chartIntervals[symbol] == interval && _uiState.value.chartTimeframes[symbol] == selectedTimeframe && _uiState.value.chartCandles[symbol]?.isNotEmpty() == true) return
        _uiState.update {
            val changedRange = it.chartIntervals[symbol] != interval || it.chartTimeframes[symbol] != selectedTimeframe
            it.copy(
                chartIntervals = it.chartIntervals + (symbol to interval),
                chartTimeframes = selectedTimeframe?.let { tf -> it.chartTimeframes + (symbol to tf) } ?: it.chartTimeframes,
                chartCandles = if (force || changedRange) it.chartCandles - symbol else it.chartCandles,
                chartSources = if (force || changedRange) it.chartSources - symbol else it.chartSources
            )
        }
        viewModelScope.launch {
            val (candles, source) = marketRepo.fetchCandleHistory(
                yahooSymbol = instrument.yahooSymbol ?: instrument.xtbSymbol,
                stooqCode = instrument.stooqCode,
                interval = interval,
                limit = 400,
                preferredSource = "auto",
                timeframe = selectedTimeframe
            )
            _uiState.update { it.copy(chartCandles = it.chartCandles + (symbol to candles), chartSources = it.chartSources + (symbol to source), chartIntervals = it.chartIntervals + (symbol to interval), chartTimeframes = selectedTimeframe?.let { tf -> it.chartTimeframes + (symbol to tf) } ?: it.chartTimeframes) }
        }
    }

    fun askBorysek(question: String, screenContext: String) {
        val q = question.trim()
        if (q.isBlank() || _uiState.value.isBorysekThinking) return
        _uiState.update { it.copy(borysekMessages = it.borysekMessages + BorysekChatMessage(true, q), isBorysekThinking = true) }
        viewModelScope.launch {
            val config = _uiState.value.providerConfigs.firstOrNull { it.isActive }
            if (config == null) {
                _uiState.update { it.copy(borysekMessages = it.borysekMessages + BorysekChatMessage(false, "Nie widzę aktywnego AI. Wybierz dostawcę w Ustawieniach."), isBorysekThinking = false) }
                return@launch
            }
            val apiKey = store.getDecryptedAiApiKey(config.type)
            if (config.type.requiresApiKey && apiKey.isBlank()) {
                val answer = "Jesteśmy w: $screenContext. Mogę wyjaśnić ten ekran lokalnie, ale żeby odpowiadać na własne pytania, dodaj klucz i wybierz model AI w Ustawieniach. Na Rynku wybierasz instrument, rozwijasz kartę i sprawdzasz wykres, wskaźniki oraz ryzyko."
                _uiState.update { it.copy(borysekMessages = it.borysekMessages + BorysekChatMessage(false, answer), isBorysekThinking = false) }
                return@launch
            }
            val history = _uiState.value.borysekMessages.takeLast(8).joinToString("\n") { line ->
                "${if (line.fromUser) "Użytkownik" else "Borysek"}: ${line.text}"
            }
            val system = "Jesteś Boryskiem, pomocnikiem w aplikacji mobilnej XTB Analizator. Odpowiadaj po polsku prostym językiem dla początkującej osoby. Najpierw odpowiedz wprost, objaśnij skróty i podaj krótki przykład, jeśli pomaga. Używaj bieżącego kontekstu ekranu. Pozwól dopytywać i uwzględnij historię rozmowy. Nie obiecuj zysków. Zaznacz, że analiza i backtest nie gwarantują przyszłego wyniku ani nie są poradą inwestycyjną. Odpowiedź zwykle 2–5 krótkich zdań."
            val prompt = "Kontekst ekranu: $screenContext\n\nPoprzednia rozmowa:\n$history\n\nPytanie: $q"
            val answer = runCatching { aiClient.answerQuestion(config, apiKey, system, prompt) }.getOrElse { err ->
                "Nie udało mi się uzyskać odpowiedzi od ${config.type.displayName}: ${err.message ?: "sprawdź ustawienia AI"}"
            }
            _uiState.update { it.copy(borysekMessages = it.borysekMessages + BorysekChatMessage(false, answer), isBorysekThinking = false) }
        }
    }

    fun clearBorysekChat() {
        _uiState.update { it.copy(borysekMessages = emptyList()) }
    }

    fun refreshMarket() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshingMarket = true,
                    gpwSession = MarketHoursCalculator.gpwSessionState(),
                    usSession = MarketHoursCalculator.usSessionState()
                )
            }
            val settings = store.marketDataSettingsFlow.first()
            val finnhubKey = store.getDecryptedFinnhubKey()
            val twelveKey = store.getDecryptedTwelveDataKey()
            val watched = store.watchedSymbolsFlow.first()
            val base = _uiState.value.instruments.ifEmpty { buildCatalog(watched) }

            val (updated, warning) = marketRepo.refreshInstruments(
                current = base,
                finnhubKey = finnhubKey,
                twelveDataKey = twelveKey,
                useStooqForGpw = settings.useStooqForGpw
            )

            val currentAnalyses = _uiState.value.analyses.toMutableMap()
            val currentNews = _uiState.value.news
            updated.forEach { inst ->
                val hasUsableQuote = inst.lastPrice > 0.0 && inst.sourceBadge != pl.xtbanalyzer.app.domain.model.DataSourceBadge.DEMO
                if (!hasUsableQuote) {
                    currentAnalyses.remove(inst.symbol)
                    return@forEach
                }
                val existing = currentAnalyses[inst.symbol]
                if (existing == null || !existing.isLiveAiResult) {
                    val rel = currentNews.filter { inst.symbol in it.relatedSymbols }
                    currentAnalyses[inst.symbol] = aiClient.buildLocalBaselineEstimate(inst, rel)
                }
            }

            _uiState.update {
                it.copy(
                    instruments = updated,
                    analyses = currentAnalyses,
                    isRefreshingMarket = false,
                    userBannerMessage = warning ?: it.userBannerMessage
                )
            }
        }
    }

    fun refreshNews(customQuery: String? = null) {
        viewModelScope.launch {
            val queryToUse = customQuery ?: _uiState.value.newsSearchQuery
            _uiState.update { it.copy(isRefreshingNews = true, newsSearchQuery = queryToUse, newsSourcesStatus = "Przeszukiwanie źródeł...") }
            val settings = store.marketDataSettingsFlow.first()
            val finnhubKey = store.getDecryptedFinnhubKey()
            val watched = store.watchedSymbolsFlow.first()
            val result = newsRepo.searchNews(
                query = queryToUse,
                watchedSymbols = watched,
                finnhubKey = finnhubKey,
                useGoogleRss = settings.useGoogleNewsRss
            )
            val statusText = buildString {
                if (result.sourcesUsed.isNotEmpty()) {
                    append("Źródła: ${result.sourcesUsed.joinToString(", ")} (${result.articles.size})")
                } else {
                    append("Brak nowych artykułów z dostępnych źródeł")
                }
                if (result.errors.isNotEmpty()) {
                    append(" · ⚠ ${result.errors.first()}")
                }
            }
            val freshAnalyses = _uiState.value.analyses.toMutableMap()
            _uiState.value.instruments.forEach { instrument ->
                val hasUsableQuote = instrument.lastPrice > 0.0 && instrument.sourceBadge != pl.xtbanalyzer.app.domain.model.DataSourceBadge.DEMO
                if (hasUsableQuote && freshAnalyses[instrument.symbol]?.isLiveAiResult != true) {
                    val related = result.articles.filter { instrument.symbol in it.relatedSymbols }
                    freshAnalyses[instrument.symbol] = aiClient.buildLocalBaselineEstimate(instrument, related)
                }
            }
            _uiState.update {
                it.copy(
                    news = result.articles,
                    isRefreshingNews = false,
                    newsSourcesStatus = statusText,
                    newsRiskReport = result.riskReport,
                    analyses = freshAnalyses
                )
            }
        }
    }

    fun setNewsSearchQuery(query: String) {
        _uiState.update { it.copy(newsSearchQuery = query) }
    }

    fun analyzeWithActiveAi(symbol: String) {
        viewModelScope.launch {
            val instrument = _uiState.value.instruments.find { it.symbol == symbol } ?: return@launch
            val availableCandles = _uiState.value.chartCandles[symbol].orEmpty()
            val hasMarketPrice = instrument.lastPrice > 0.0 && instrument.sourceBadge != pl.xtbanalyzer.app.domain.model.DataSourceBadge.DEMO
            if (!hasMarketPrice && availableCandles.size < 20) {
                _uiState.update { it.copy(userBannerMessage = "Brak prawdziwych notowań i świec dla ${instrument.xtbSymbol}. Nie tworzę oceny TAK/NIE z danych przykładowych.") }
                return@launch
            }
            val activeConfig = _uiState.value.providerConfigs.firstOrNull { it.isActive }
                ?: _uiState.value.providerConfigs.firstOrNull { it.type == AiProviderType.GROQ }
                ?: return@launch

            _uiState.update { it.copy(analyzingSymbols = it.analyzingSymbols + symbol) }
            val apiKey = store.getDecryptedAiApiKey(activeConfig.type)
            val relatedNews = _uiState.value.news.filter {
                symbol in it.relatedSymbols || it.title.contains(instrument.name.substringBefore(" "), ignoreCase = true)
            }
            val candles = _uiState.value.chartCandles[symbol].orEmpty()
            val chartSummary = if (candles.size >= 20) {
                val snap = TechnicalIndicators.calculate(candles)
                val pa = MegaTradingEngine.analyzeChartPatterns(candles)
                buildString {
                    if (snap != null) {
                        append("trend ${snap.trendLabel}, konfluencja ${snap.confluenceScore}/100")
                        snap.rsi14?.let { append(", RSI14 ${"%.1f".format(it)}") }
                        snap.macd?.let { append(", MACD ${"%.3f".format(it)} / sygnał ${"%.3f".format(snap.macdSignal ?: 0.0)}") }
                        snap.sma20?.let { append(", SMA20 ${"%.2f".format(it)}") }
                        snap.sma50?.let { append(", SMA50 ${"%.2f".format(it)}") }
                        append(", ATR% ${"%.2f".format(snap.atrPercent)}")
                        append(", wsparcie ${"%.2f".format(snap.support20)}, opór ${"%.2f".format(snap.resistance20)}")
                    } else {
                        append("trend: brak wystarczających danych")
                    }
                    if (pa != null) {
                        pa.fib382?.let { append(", Fib38.2 ${"%.2f".format(it)}") }
                        pa.fib618?.let { append(", Fib61.8 ${"%.2f".format(it)}") }
                        val patterns = pa.chartPatterns.take(2)
                        if (patterns.isNotEmpty()) append(", formacje: ${patterns.joinToString(", ") { it.name }}")
                    }
                }
            } else null

            val result = aiClient.analyzeInstrument(instrument, relatedNews, activeConfig, apiKey, chartSummary)
            result.onSuccess { analysis ->
                val priceAtCall = instrument.lastPrice
                if (analysis.isLiveAiResult && priceAtCall > 0.0) {
                    val rec = AiTrackRecord(
                        symbol = symbol,
                        xtbSymbol = instrument.xtbSymbol,
                        verdict = analysis.verdictLabel,
                        priceAtCall = priceAtCall,
                        chance = analysis.successChancePercent,
                        provider = analysis.providerUsed,
                        timestampEpochMs = analysis.generatedAtEpochMs
                    )
                    val records = (listOf(rec) + _uiState.value.aiTrackRecords).take(80)
                    persistAiTrackRecords(records)
                    _uiState.update { it.copy(aiTrackRecords = records) }
                }
                _uiState.update { state ->
                    state.copy(
                        analyses = state.analyses + (symbol to analysis),
                        analyzingSymbols = state.analyzingSymbols - symbol,
                        userBannerMessage = "Zaktualizowano analizę AI dla ${instrument.xtbSymbol}: ${analysis.verdictLabel} (${activeConfig.type.displayName})."
                    )
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        analyzingSymbols = state.analyzingSymbols - symbol,
                        userBannerMessage = err.message ?: "Nie udało się uruchomić analizy AI."
                    )
                }
            }
        }
    }

    fun setCategory(category: MarketCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setSentimentFilter(sentiment: SentimentType?) {
        _uiState.update { it.copy(selectedSentimentFilter = sentiment) }
    }

    fun toggleWatched(symbol: String) {
        viewModelScope.launch { store.toggleWatchedSymbol(symbol) }
    }

    fun saveAiProvider(
        type: AiProviderType,
        newApiKey: String?,
        endpoint: String,
        model: String,
        deployment: String,
        setAsActive: Boolean
    ) {
        viewModelScope.launch {
            val normalizedBase = aiClient.normalizeBaseUrl(type, endpoint.ifBlank { type.defaultEndpoint })
            store.saveAiProviderConfig(type, newApiKey, normalizedBase, model.trim(), deployment.trim(), setAsActive)
            _uiState.update {
                it.copy(
                    providerTestMessage = null,
                    availableModels = emptyList(),
                    userBannerMessage = if (setAsActive)
                        "Zapisano i aktywowano: ${type.displayName}"
                    else
                        "Zapisano konfigurację: ${type.displayName}"
                )
            }
        }
    }

    fun fetchModelsForProvider(
        type: AiProviderType,
        newApiKey: String?,
        endpoint: String,
        model: String
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingModels = true, providerTestMessage = null) }
            val effectiveKey = newApiKey ?: store.getDecryptedAiApiKey(type)
            val normBase = aiClient.normalizeBaseUrl(type, endpoint.trim().ifBlank { type.defaultEndpoint })
            val tempConfig = AiProviderConfig(
                type = type,
                hasApiKey = effectiveKey.isNotBlank(),
                endpoint = normBase,
                model = model.trim()
            )
            val res = aiClient.fetchAvailableModels(tempConfig, effectiveKey)
            _uiState.update { state ->
                res.fold(
                    onSuccess = { list ->
                        state.copy(
                            isLoadingModels = false,
                            availableModels = list,
                            providerTestMessage = if (list.isNotEmpty())
                                "Połączenie działa: pobrano ${list.size} modeli. Wybierz 1 z listy."
                            else
                                "API nie zwróciło listy modeli — wpisz nazwę ręcznie."
                        )
                    },
                    onFailure = { e ->
                        state.copy(
                            isLoadingModels = false,
                            availableModels = emptyList(),
                            providerTestMessage = e.message ?: "Błąd pobierania modeli."
                        )
                    }
                )
            }
        }
    }

    fun testAiProvider(
        type: AiProviderType,
        newApiKey: String?,
        endpoint: String,
        model: String,
        deployment: String
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingProvider = true, providerTestMessage = null) }
            val effectiveKey = newApiKey ?: store.getDecryptedAiApiKey(type)
            val normBase = aiClient.normalizeBaseUrl(type, endpoint.trim().ifBlank { type.defaultEndpoint })
            val tempConfig = AiProviderConfig(
                type = type,
                hasApiKey = effectiveKey.isNotBlank(),
                endpoint = normBase,
                model = model.trim(),
                deploymentName = deployment.trim()
            )
            val res = aiClient.testConnection(tempConfig, effectiveKey)
            _uiState.update {
                it.copy(
                    isTestingProvider = false,
                    providerTestMessage = res.getOrElse { e -> e.message ?: "Błąd testu połączenia." }
                )
            }
        }
    }

    fun clearProviderKey(type: AiProviderType) {
        viewModelScope.launch {
            store.clearAiApiKey(type)
            _uiState.update { it.copy(userBannerMessage = "Usunięto klucz API dla ${type.displayName}.") }
        }
    }

    fun clearProviderTestMessage() {
        _uiState.update { it.copy(providerTestMessage = null, availableModels = emptyList()) }
    }

    fun saveMarketDataSettings(
        newFinnhubKey: String?,
        newTwelveDataKey: String?,
        newAlphaVantageKey: String?,
        useStooqForGpw: Boolean,
        useGoogleNewsRss: Boolean
    ) {
        viewModelScope.launch {
            store.saveMarketDataSettings(newFinnhubKey, newTwelveDataKey, newAlphaVantageKey, useStooqForGpw, useGoogleNewsRss)
            _uiState.update { it.copy(userBannerMessage = "Zapisano ustawienia źródeł danych.") }
            refreshAll()
        }
    }

    fun loadCompanyResearch(instrument: MarketInstrument) {
        val symbol = instrument.symbol
        if (symbol in _uiState.value.companyResearch || symbol in _uiState.value.companyResearchLoading) return
        _uiState.update { it.copy(companyResearchLoading = it.companyResearchLoading + symbol) }
        viewModelScope.launch {
            val result = runCatching {
                val alphaKey = store.getDecryptedAlphaVantageKey()
                val finnhubKey = store.getDecryptedFinnhubKey()
                marketRepo.fetchCompanyResearch(instrument, alphaKey, finnhubKey)
            }.getOrElse { CompanyResearchData(errors = listOf(it.message ?: "Nie udało się pobrać danych.")) }
            _uiState.update { it.copy(companyResearch = it.companyResearch + (symbol to result), companyResearchLoading = it.companyResearchLoading - symbol) }
        }
    }

    fun saveEmailSettings(
        defaultRecipient: String,
        mode: EmailDeliveryMode,
        webhookUrl: String,
        fromAddress: String,
        newApiKey: String?
    ) {
        viewModelScope.launch {
            store.saveEmailSettings(defaultRecipient, mode, webhookUrl, fromAddress, newApiKey)
            _uiState.update { it.copy(userBannerMessage = "Zapisano ustawienia wysyłki e-mail.") }
        }
    }

    fun updateAlertPreferences(prefs: AlertPreferences) {
        viewModelScope.launch {
            store.saveAlertPreferences(prefs)
            NotificationHelper.scheduleMarketSessionAlarms(getApplication(), prefs)
        }
    }

    fun sendTestNotification() {
        val ctx = getApplication<Application>()
        NotificationHelper.showNotification(
            context = ctx,
            channelId = NotificationHelper.CHANNEL_SIGNALS,
            notificationId = 9001,
            title = "Test alertów XTB Analizator",
            body = "To test działania powiadomień. Aplikacja może informować o otwarciu i zamknięciu GPW oraz giełd w USA, dużej zmianie kursu obserwowanego instrumentu i ważnej wiadomości rynkowej. Szczegóły oraz progi zmienisz w zakładce Alerty."
        )
        _uiState.update {
            it.copy(
                alertHistory = listOf(
                    AlertHistoryItem(
                        id = UUID.randomUUID().toString(),
                        title = "Testowe powiadomienie wysłane",
                        message = "Sprawdź pasek powiadomień Androida (wymagane uprawnienie POST_NOTIFICATIONS).",
                        timestampEpochMs = System.currentTimeMillis(),
                        typeLabel = "Test"
                    )
                ) + it.alertHistory
            )
        }
    }

    fun buildEmailPreview(
        targetSymbols: List<String>?,
        includeRecs: Boolean,
        includeRisk: Boolean,
        includeNews: Boolean
    ): String {
        val state = _uiState.value
        val selected = if (targetSymbols.isNullOrEmpty()) {
            state.instruments.filter { it.isWatched }.ifEmpty { state.instruments.take(4) }
        } else {
            state.instruments.filter { it.symbol in targetSymbols }
        }
        val selectedNews = if (targetSymbols.isNullOrEmpty()) {
            state.news
        } else {
            state.news.filter { art -> art.relatedSymbols.any { it in targetSymbols } }.ifEmpty { state.news.take(3) }
        }
        return emailSender.buildReportBody(
            instruments = selected,
            analyses = state.analyses,
            news = selectedNews,
            includeRecommendations = includeRecs,
            includeRiskDetails = includeRisk,
            includeNews = includeNews
        )
    }

    fun sendEmailReport(
        recipient: String,
        subject: String,
        targetSymbols: List<String>?,
        includeRecs: Boolean,
        includeRisk: Boolean,
        includeNews: Boolean,
        onComplete: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSendingEmail = true) }
            val body = buildEmailPreview(targetSymbols, includeRecs, includeRisk, includeNews)
            val settings = store.emailSettingsFlow.first()
            val result = if (settings.mode == EmailDeliveryMode.WEBHOOK_API) {
                val apiKey = store.getDecryptedEmailApiKey()
                emailSender.sendViaWebhookApi(settings, apiKey, recipient, subject, body)
            } else {
                emailSender.openEmailIntent(getApplication(), recipient, subject, body)
            }
            _uiState.update {
                it.copy(
                    isSendingEmail = false,
                    userBannerMessage = result.getOrElse { e -> e.message ?: "Błąd wysyłki e-mail." }
                )
            }
            if (result.isSuccess) onComplete()
        }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(userBannerMessage = null) }
    }

    private data class Tuple5<A, B, C, D, E>(
        val a: A, val b: B, val c: C, val d: D, val e: E
    )
}
