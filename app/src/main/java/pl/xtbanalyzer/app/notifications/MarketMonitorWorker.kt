package pl.xtbanalyzer.app.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import pl.xtbanalyzer.app.data.remote.MarketDataRepository
import pl.xtbanalyzer.app.data.remote.NewsRepository
import pl.xtbanalyzer.app.data.storage.SecureSettingsStore
import pl.xtbanalyzer.app.domain.model.MarketInstrument
import pl.xtbanalyzer.app.domain.model.SentimentType
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Cykliczny worker (WorkManager, co 30 min) sprawdzający istotne ruchy cenowe
 * oraz wiadomości o silnym sentymencie dla obserwowanych instrumentów.
 */
class MarketMonitorWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = SecureSettingsStore(applicationContext)
        val alertPrefs = store.alertPreferencesFlow.first()
        if (!alertPrefs.priceSignalAlertsEnabled && !alertPrefs.newsAlertsEnabled) {
            return Result.success()
        }

        val watched = store.watchedSymbolsFlow.first()
        val dataSettings = store.marketDataSettingsFlow.first()
        val finnhubKey = store.getDecryptedFinnhubKey()
        val twelveKey = store.getDecryptedTwelveDataKey()
        val watchedCatalog = MarketDataRepository().baseCatalog(watched).filter { it.isWatched }

        if (alertPrefs.priceSignalAlertsEnabled) {
            val repo = MarketDataRepository()
            val (refreshed, _) = repo.refreshInstruments(
                current = watchedCatalog,
                finnhubKey = finnhubKey,
                twelveDataKey = twelveKey,
                useStooqForGpw = dataSettings.useStooqForGpw
            )
            val bigMove = refreshed.firstOrNull {
                it.dataSource != "DEMO" && abs(it.changePercent) >= alertPrefs.minPriceChangePercentAlert
            }
            if (bigMove != null) {
                val sign = if (bigMove.changePercent >= 0) "+" else ""
                val direction = if (bigMove.changePercent >= 0) "wzrost" else "spadek"
                val change = String.format(Locale.forLanguageTag("pl-PL"), "%.2f", bigMove.changePercent)
                val price = String.format(Locale.forLanguageTag("pl-PL"), "%.2f", bigMove.lastPrice)
                val previousClose = String.format(Locale.forLanguageTag("pl-PL"), "%.2f", bigMove.previousClose)
                val threshold = String.format(Locale.forLanguageTag("pl-PL"), "%.1f", alertPrefs.minPriceChangePercentAlert)
                NotificationHelper.showNotification(
                    context = applicationContext,
                    channelId = NotificationHelper.CHANNEL_SIGNALS,
                    notificationId = 3000 + bigMove.symbol.hashCode().and(0xFF),
                    title = "$direction ${bigMove.xtbSymbol}: $sign$change%",
                    body = "Kurs wynosi $price ${bigMove.currency}, poprzednie zamknięcie: $previousClose ${bigMove.currency}. Dzienna zmiana przekroczyła Twój próg $threshold%. Źródło: ${bigMove.sourceBadge.label}. To alert o zmienności, nie sygnał kupna ani gwarancja dalszego ruchu. Otwórz Rynek, aby sprawdzić wykres i ryzyko."
                )
            }
        }

        if (alertPrefs.newsAlertsEnabled && (finnhubKey.isNotBlank() || dataSettings.useGoogleNewsRss)) {
            val newsRepo = NewsRepository()
            val articles = newsRepo.fetchNews(
                watchedSymbols = watched,
                finnhubKey = finnhubKey,
                useGoogleRss = dataSettings.useGoogleNewsRss
            )
            val important = articles.firstOrNull { art ->
                art.id.startsWith("demo_").not() &&
                    art.sentiment != SentimentType.NEUTRAL &&
                    art.relatedSymbols.any { it in watched }
            }
            if (important != null) {
                val relatedNames = important.relatedSymbols.mapNotNull { symbol ->
                    refreshedNameFor(symbol, watched, watchedCatalog)
                }.distinct().take(3)
                val relatedLabel = relatedNames.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "obserwowany instrument"
                val summary = important.summary.trim().take(220)
                NotificationHelper.showNotification(
                    context = applicationContext,
                    channelId = NotificationHelper.CHANNEL_NEWS,
                    notificationId = 4000 + important.id.hashCode().and(0xFF),
                    title = "Wiadomość o $relatedLabel · ${important.sentiment.label}",
                    body = "${important.title}\n\n${summary.takeIf { it.isNotBlank() } ?: "Źródło: ${important.source}."}\n\nWydźwięk nagłówka: ${important.sentiment.label.lowercase(Locale.forLanguageTag("pl-PL"))}. To automatyczna ocena tekstu, nie pełna analiza wiadomości. Otwórz artykuł i sprawdź jego kontekst. Źródło: ${important.source}."
                )
            }
        }

        return Result.success()
    }

    companion object {
        private const val UNIQUE_NAME = "xtb_market_monitor_periodic"

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<MarketMonitorWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }

    private fun refreshedNameFor(symbol: String, watched: Set<String>, catalog: List<MarketInstrument>): String? {
        if (symbol !in watched) return null
        return catalog.firstOrNull { it.symbol == symbol }?.xtbSymbol
    }
}
