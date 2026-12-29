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
                "Rozpoczęła się sesja giełdy w Warszawie. Możesz sprawdzić bieżące kursy, wykresy i wiadomości dla obserwowanych instrumentów. Kurs na otwarciu może różnić się od poprzedniego zamknięcia."
            )
            NotificationHelper.ACTION_GPW_CLOSE -> Triple(
                2002,
                "GPW zamknięta (17:00)",
                "Zakończyła się dzisiejsza sesja na GPW. Notowania akcji z tej giełdy mogą już nie być aktualizowane do kolejnego dnia sesyjnego. Sprawdź podsumowanie dnia lub wyślij raport e-mailem."
            )
            NotificationHelper.ACTION_US_OPEN -> Triple(
                2003,
                "NYSE / NASDAQ otwarte",
                "Rozpoczęła się sesja giełd w USA (09:30 czasu Nowego Jorku). Na otwarciu ceny mogą poruszać się gwałtowniej; sprawdź kurs, spread i ryzyko przed podjęciem decyzji."
            )
            NotificationHelper.ACTION_US_CLOSE -> Triple(
                2004,
                "NYSE / NASDAQ zamknięte",
                "Zakończyła się sesja giełd w USA (16:00 czasu Nowego Jorku). Sprawdź końcowe notowania i wiadomości. W handlu poza sesją dostępność oraz spread mogą się różnić."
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
