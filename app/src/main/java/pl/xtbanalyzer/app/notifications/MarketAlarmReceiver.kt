package pl.xtbanalyzer.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import pl.xtbanalyzer.app.data.storage.SecureSettingsStore

class MarketAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val (id, title, body) = when (intent.action) {
            NotificationHelper.ACTION_GPW_OPEN -> Triple(
                2001,
                "GPW otwarta (09:00)",
                "Rozpoczęła się sesja ciągła na GPW. Sprawdź sygnały i wiadomości dla obserwowanych spółek."
            )
            NotificationHelper.ACTION_GPW_CLOSE -> Triple(
                2002,
                "GPW zamknięta (17:00)",
                "Sesja na warszawskiej giełdzie dobiegła końca. Możesz wysłać podsumowanie dnia na e-mail."
            )
            NotificationHelper.ACTION_US_OPEN -> Triple(
                2003,
                "NYSE / NASDAQ otwarte",
                "Rynek amerykański rozpoczął notowania (09:30 ET). Obserwuj zmienność na otwarciu."
            )
            NotificationHelper.ACTION_US_CLOSE -> Triple(
                2004,
                "NYSE / NASDAQ zamknięte",
                "Sesja w USA została zakończona (16:00 ET). Sprawdź sentyment po sesji."
            )
            else -> return
        }

        NotificationHelper.showNotification(
            context = context,
            channelId = NotificationHelper.CHANNEL_MARKET_HOURS,
            notificationId = id,
            title = title,
            body = body
        )

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                val store = SecureSettingsStore(context.applicationContext)
                val prefs = store.alertPreferencesFlow.first()
                NotificationHelper.scheduleMarketSessionAlarms(context.applicationContext, prefs)
            }
            pendingResult.finish()
        }
    }
}
