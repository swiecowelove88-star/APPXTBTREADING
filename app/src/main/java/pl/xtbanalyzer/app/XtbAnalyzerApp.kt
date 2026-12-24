package pl.xtbanalyzer.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pl.xtbanalyzer.app.data.storage.SecureSettingsStore
import pl.xtbanalyzer.app.notifications.MarketMonitorWorker
import pl.xtbanalyzer.app.notifications.NotificationHelper

class XtbAnalyzerApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        MarketMonitorWorker.enqueue(this)

        appScope.launch {
            runCatching {
                val store = SecureSettingsStore(applicationContext)
                val prefs = store.alertPreferencesFlow.first()
                NotificationHelper.scheduleMarketSessionAlarms(applicationContext, prefs)
            }
        }
    }
}
