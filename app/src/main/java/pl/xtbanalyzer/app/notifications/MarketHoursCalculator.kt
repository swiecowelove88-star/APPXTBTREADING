package pl.xtbanalyzer.app.notifications

import pl.xtbanalyzer.app.domain.model.MarketSessionState
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Oblicza stan sesji GPW oraz NYSE/NASDAQ z uwzględnieniem czasu letniego/zimowego (DST).
 */
object MarketHoursCalculator {
    private val warsawZone = ZoneId.of("Europe/Warsaw")
    private val newYorkZone = ZoneId.of("America/New_York")

    private val gpwOpen = LocalTime.of(9, 0)
    private val gpwClose = LocalTime.of(17, 0)

    private val usOpen = LocalTime.of(9, 30)
    private val usClose = LocalTime.of(16, 0)

    fun gpwSessionState(now: ZonedDateTime = ZonedDateTime.now(warsawZone)): MarketSessionState =
        buildState("GPW", now.withZoneSameInstant(warsawZone), gpwOpen, gpwClose, warsawZone)

    fun usSessionState(now: ZonedDateTime = ZonedDateTime.now(newYorkZone)): MarketSessionState =
        buildState("NYSE / NASDAQ", now.withZoneSameInstant(newYorkZone), usOpen, usClose, newYorkZone)

    private fun buildState(
        name: String,
        localNow: ZonedDateTime,
        openTime: LocalTime,
        closeTime: LocalTime,
        zone: ZoneId
    ): MarketSessionState {
        val isWeekend = localNow.dayOfWeek == DayOfWeek.SATURDAY || localNow.dayOfWeek == DayOfWeek.SUNDAY
        val t = localNow.toLocalTime()
        val isOpen = !isWeekend && !t.isBefore(openTime) && t.isBefore(closeTime)

        val nextEvent = if (isOpen) {
            val closeDt = localNow.toLocalDate().atTime(closeTime).atZone(zone)
            val dur = Duration.between(localNow, closeDt)
            "Zamknięcie za ${formatDuration(dur)}"
        } else {
            val nextOpen = nextBusinessTime(localNow, openTime, zone)
            val dur = Duration.between(localNow, nextOpen)
            "Otwarcie za ${formatDuration(dur)}"
        }

        return MarketSessionState(
            exchange = name,
            isOpen = isOpen,
            statusText = if (isOpen) "OTWARTE" else "ZAMKNIĘTE",
            nextEventText = nextEvent
        )
    }

    fun nextGpwOpen(): ZonedDateTime =
        nextBusinessTime(ZonedDateTime.now(warsawZone), gpwOpen, warsawZone)

    fun nextGpwClose(): ZonedDateTime =
        nextBusinessTime(ZonedDateTime.now(warsawZone), gpwClose, warsawZone)

    fun nextUsOpen(): ZonedDateTime =
        nextBusinessTime(ZonedDateTime.now(newYorkZone), usOpen, newYorkZone)

    fun nextUsClose(): ZonedDateTime =
        nextBusinessTime(ZonedDateTime.now(newYorkZone), usClose, newYorkZone)

    private fun nextBusinessTime(now: ZonedDateTime, target: LocalTime, zone: ZoneId): ZonedDateTime {
        var candidate = now.toLocalDate().atTime(target).atZone(zone)
        if (!candidate.isAfter(now)) {
            candidate = candidate.plusDays(1)
        }
        while (candidate.dayOfWeek == DayOfWeek.SATURDAY || candidate.dayOfWeek == DayOfWeek.SUNDAY) {
            candidate = candidate.plusDays(1)
        }
        return candidate
    }

    private fun formatDuration(duration: Duration): String {
        val totalMinutes = duration.toMinutes().coerceAtLeast(0)
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            else -> "${minutes}m"
        }
    }
}
