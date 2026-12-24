package pl.xtbanalyzer.app.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import pl.xtbanalyzer.app.MainActivity
import pl.xtbanalyzer.app.R
import pl.xtbanalyzer.app.domain.model.AlertPreferences

object NotificationHelper {
    const val CHANNEL_MARKET_HOURS = "market_hours_channel"
    const val CHANNEL_SIGNALS = "signals_channel"
    const val CHANNEL_NEWS = "news_channel"

    const val ACTION_GPW_OPEN = "pl.xtbanalyzer.app.GPW_OPEN"
    const val ACTION_GPW_CLOSE = "pl.xtbanalyzer.app.GPW_CLOSE"
    const val ACTION_US_OPEN = "pl.xtbanalyzer.app.US_OPEN"
    const val ACTION_US_CLOSE = "pl.xtbanalyzer.app.US_CLOSE"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val channels = listOf(
            NotificationChannel(
                CHANNEL_MARKET_HOURS,
                context.getString(R.string.channel_market_hours_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_market_hours_desc)
            },
            NotificationChannel(
                CHANNEL_SIGNALS,
                context.getString(R.string.channel_signals_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_signals_desc)
            },
            NotificationChannel(
                CHANNEL_NEWS,
                context.getString(R.string.channel_news_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_news_desc)
            }
        )
        manager.createNotificationChannels(channels)
    }

    fun showNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setColor(0xFFE11D2E.toInt())
            .setPriority(
                if (channelId == CHANNEL_MARKET_HOURS) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun scheduleMarketSessionAlarms(context: Context, prefs: AlertPreferences) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        scheduleOrCancel(
            context, alarmManager, 1001, ACTION_GPW_OPEN,
            MarketHoursCalculator.nextGpwOpen().toInstant().toEpochMilli(),
            prefs.gpwOpenCloseEnabled
        )
        scheduleOrCancel(
            context, alarmManager, 1002, ACTION_GPW_CLOSE,
            MarketHoursCalculator.nextGpwClose().toInstant().toEpochMilli(),
            prefs.gpwOpenCloseEnabled
        )
        scheduleOrCancel(
            context, alarmManager, 1003, ACTION_US_OPEN,
            MarketHoursCalculator.nextUsOpen().toInstant().toEpochMilli(),
            prefs.usOpenCloseEnabled
        )
        scheduleOrCancel(
            context, alarmManager, 1004, ACTION_US_CLOSE,
            MarketHoursCalculator.nextUsClose().toInstant().toEpochMilli(),
            prefs.usOpenCloseEnabled
        )
    }

    private fun scheduleOrCancel(
        context: Context,
        alarmManager: AlarmManager,
        requestCode: Int,
        action: String,
        triggerAtMillis: Long,
        enabled: Boolean
    ) {
        val intent = Intent(context, MarketAlarmReceiver::class.java).apply {
            this.action = action
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (enabled) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        } else {
            alarmManager.cancel(pi)
        }
    }
}
