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
import pl.xtbanalyzer.app.domain.model.AiProviderConfig
import pl.xtbanalyzer.app.domain.model.AiProviderType
import pl.xtbanalyzer.app.domain.model.AlertHistoryItem
import pl.xtbanalyzer.app.domain.analysis.Candle
import pl.xtbanalyzer.app.domain.model.AlertPreferences
import pl.xtbanalyzer.app.domain.model.EmailDeliveryMode
import pl.xtbanalyzer.app.domain.model.EmailSettings
import pl.xtbanalyzer.app.domain.model.InstrumentAnalysis
import pl.xtbanalyzer.app.domain.model.MarketCategory
import pl.xtbanalyzer.app.domain.model.MarketDataSettings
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
    val isBorysekThinking: Boolean = false
)

data class BorysekChatMessage(val fromUser: Boolean, val text: String)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val store = SecureSettingsStore(application)
    private val marketRepo = MarketDataRepository()
    private val newsRepo = NewsRepository()
    private val aiClient = AiProviderClient()
    private val emailSender = EmailSender()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        observeSettings()
        bootstrapData()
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
                        marketRepo.baseCatalog(watched)
                    } else {
                        state.instruments.map { it.copy(isWatched = it.symbol in watched) }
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
            val catalog = marketRepo.baseCatalog(watched)
            val demoNews = newsRepo.demoNewsFallback()
            val baseline = catalog.associate { inst ->
                val rel = demoNews.filter { inst.symbol in it.relatedSymbols }
                inst.symbol to aiClient.buildLocalBaselineEstimate(inst, rel)
            }
            val now = System.currentTimeMillis()
            _uiState.update {
                it.copy(
                    instruments = catalog,
                    news = demoNews,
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

    fun loadChart(symbol: String, interval: String = "6mo", force: Boolean = false) {
        val instrument = _uiState.value.instruments.firstOrNull { it.symbol == symbol } ?: return
        if (!force && _uiState.value.chartIntervals[symbol] == interval && _uiState.value.chartCandles[symbol]?.isNotEmpty() == true) return
        _uiState.update {
            val changedRange = it.chartIntervals[symbol] != interval
            it.copy(
                chartIntervals = it.chartIntervals + (symbol to interval),
                chartCandles = if (force || changedRange) it.chartCandles - symbol else it.chartCandles,
                chartSources = if (force || changedRange) it.chartSources - symbol else it.chartSources
            )
        }
        viewModelScope.launch {
            val (candles, source) = marketRepo.fetchCandleHistory(
                yahooSymbol = instrument.yahooSymbol ?: instrument.xtbSymbol,
                stooqCode = instrument.stooqCode,
                interval = interval,
                limit = 120,
                preferredSource = "auto"
            )
            _uiState.update { it.copy(chartCandles = it.chartCandles + (symbol to candles), chartSources = it.chartSources + (symbol to source), chartIntervals = it.chartIntervals + (symbol to interval)) }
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
            val answer = aiClient.answerQuestion(config, apiKey, system, prompt).getOrElse { err ->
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
            val base = _uiState.value.instruments.ifEmpty { marketRepo.baseCatalog(watched) }

            val (updated, warning) = marketRepo.refreshInstruments(
                current = base,
                finnhubKey = finnhubKey,
                twelveDataKey = twelveKey,
                useStooqForGpw = settings.useStooqForGpw
            )

            val currentAnalyses = _uiState.value.analyses.toMutableMap()
            val currentNews = _uiState.value.news
            updated.forEach { inst ->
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
                    append("Brak źródeł online (tryb poglądowy)")
                }
                if (result.errors.isNotEmpty()) {
                    append(" · ⚠ ${result.errors.first()}")
                }
            }
            _uiState.update {
                it.copy(
                    news = result.articles,
                    isRefreshingNews = false,
                    newsSourcesStatus = statusText,
                    newsRiskReport = result.riskReport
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
            val activeConfig = _uiState.value.providerConfigs.firstOrNull { it.isActive }
                ?: _uiState.value.providerConfigs.firstOrNull { it.type == AiProviderType.GROQ }
                ?: return@launch

            _uiState.update { it.copy(analyzingSymbols = it.analyzingSymbols + symbol) }
            val apiKey = store.getDecryptedAiApiKey(activeConfig.type)
            val relatedNews = _uiState.value.news.filter {
                symbol in it.relatedSymbols || it.title.contains(instrument.name.substringBefore(" "), ignoreCase = true)
            }

            val result = aiClient.analyzeInstrument(instrument, relatedNews, activeConfig, apiKey)
            result.onSuccess { analysis ->
                _uiState.update { state ->
                    state.copy(
                        analyses = state.analyses + (symbol to analysis),
                        analyzingSymbols = state.analyzingSymbols - symbol,
                        userBannerMessage = "Zaktualizowano analizę AI dla ${instrument.xtbSymbol} (${activeConfig.type.displayName})."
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
        useStooqForGpw: Boolean,
        useGoogleNewsRss: Boolean
    ) {
        viewModelScope.launch {
            store.saveMarketDataSettings(newFinnhubKey, newTwelveDataKey, useStooqForGpw, useGoogleNewsRss)
            _uiState.update { it.copy(userBannerMessage = "Zapisano ustawienia źródeł danych.") }
            refreshAll()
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
            body = "Powiadomienia o otwarciu/zamknięciu sesji oraz sygnałach rynkowych działają poprawnie."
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
