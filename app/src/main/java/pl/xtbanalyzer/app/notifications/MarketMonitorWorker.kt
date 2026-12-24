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
import pl.xtbanalyzer.app.domain.model.SentimentType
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

        if (alertPrefs.priceSignalAlertsEnabled) {
            val repo = MarketDataRepository()
            val base = repo.baseCatalog(watched).filter { it.isWatched }
            val (refreshed, _) = repo.refreshInstruments(
                current = base,
                finnhubKey = finnhubKey,
                twelveDataKey = twelveKey,
                useStooqForGpw = dataSettings.useStooqForGpw
            )
            val bigMove = refreshed.firstOrNull {
                it.dataSource != "DEMO" && abs(it.changePercent) >= alertPrefs.minPriceChangePercentAlert
            }
            if (bigMove != null) {
                val sign = if (bigMove.changePercent >= 0) "+" else ""
                NotificationHelper.showNotification(
                    context = applicationContext,
                    channelId = NotificationHelper.CHANNEL_SIGNALS,
                    notificationId = 3000 + bigMove.symbol.hashCode().and(0xFF),
                    title = "Sygnał zmienności: ${bigMove.xtbSymbol} ($sign${"%.2f".format(bigMove.changePercent)}%)",
                    body = "Zmiana przekroczyła próg alertu. Zweryfikuj ryzyko i sentyment w aplikacji (szacunek modelu)."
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
                NotificationHelper.showNotification(
                    context = applicationContext,
                    channelId = NotificationHelper.CHANNEL_NEWS,
                    notificationId = 4000 + important.id.hashCode().and(0xFF),
                    title = "Istotna wiadomość [${important.sentiment.label}]",
                    body = "${important.title} (${important.source})"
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
}
