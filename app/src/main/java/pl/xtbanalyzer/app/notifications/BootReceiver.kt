package pl.xtbanalyzer.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pl.xtbanalyzer.app.data.storage.SecureSettingsStore

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val store = SecureSettingsStore(context.applicationContext)
                val prefs = store.alertPreferencesFlow.first()
                NotificationHelper.scheduleMarketSessionAlarms(context.applicationContext, prefs)
                MarketMonitorWorker.enqueue(context.applicationContext)
            }
            pendingResult.finish()
        }
    }
}
