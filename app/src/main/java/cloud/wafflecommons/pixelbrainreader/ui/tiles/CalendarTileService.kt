package cloud.wafflecommons.pixelbrainreader.ui.tiles

import android.content.Intent
import cloud.wafflecommons.pixelbrainreader.data.calendar.CalendarWords
import cloud.wafflecommons.pixelbrainreader.data.calendar.PhoneCalendar
import cloud.wafflecommons.pixelbrainreader.data.modes.ModesRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.ZonedDateTime
import javax.inject.Inject

/**
 * The Calendar tile (15.1's QT): the next event of the phone's own calendar and the time left
 * ([CalendarWords.tile]), read again each minute while the shade is open, and at once when Screen-share safe
 * changes. Lit while an event runs or is about to start. A tap opens [CalendarPanelActivity], which asks for
 * the calendar when it isn't allowed.
 */
@AndroidEntryPoint
class CalendarTileService : LookTileService() {

    @Inject lateinit var calendar: PhoneCalendar

    @Inject lateinit var modes: ModesRepository

    override val tile = ShadeTile.CALENDAR

    override fun looks(): Flow<TileLook> =
        combine(minutes(), modes.visibility.map { it.screenShareSafe }.distinctUntilChanged()) { _, _ -> look() }

    private fun minutes(): Flow<Unit> = flow {
        while (true) {
            emit(Unit)
            delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
        }
    }

    private suspend fun look(): TileLook {
        if (!calendar.allowed()) return TileLook(name, "Tap to allow")
        val now = ZonedDateTime.now()
        val events = calendar.events(now.toInstant(), now.plusDays(CalendarWords.DAYS_AHEAD).toInstant())
            ?: return TileLook(name, "Can't be read")
        val said = CalendarWords.tile(events, now, hideTitles = isLocked || modes.currentVisibility().screenShareSafe)
            ?: return TileLook(name, "Nothing planned")
        return TileLook(said.title, said.line, if (said.lit) TileLook.State.ON else TileLook.State.OFF)
    }

    override fun onClick() {
        super.onClick()
        unlocked { open(Intent(this, CalendarPanelActivity::class.java)) }
    }

    private companion object {
        const val MINUTE_MS = 60_000L
    }
}
