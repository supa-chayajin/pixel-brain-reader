package cloud.wafflecommons.pixelbrainreader.ui.games

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A day as the Games pages say it (13.4): "today", "yesterday", else its [dateLabel]. [today] comes from
 * the screen's state (AppClock's day), never read here: a page left open overnight says "yesterday"
 * once its state moves to the new day (the audit's day-labels-stale-overnight).
 */
fun dayLabel(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "today"
    today.minusDays(1) -> "yesterday"
    else -> dateLabel(date, today)
}

/** "25 Nov", with its year when it isn't [today]'s: "25 Feb 2022" (15.1: what the platforms date goes years back). */
fun dateLabel(date: LocalDate, today: LocalDate): String = date.format(if (date.year == today.year) DAY_MONTH else DAY_MONTH_YEAR)

private val DAY_MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val DAY_MONTH_YEAR: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
