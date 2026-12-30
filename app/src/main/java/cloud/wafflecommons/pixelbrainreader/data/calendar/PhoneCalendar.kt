package cloud.wafflecommons.pixelbrainreader.data.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone's own calendar, read only (15.1's QT; the owner's answers of 2026-12-30: this phone's
 * calendar, every calendar on it, the same in every mode). It is always up to date and knows the coming
 * days, where the Google import (`GoogleCalendarRepository`) holds today alone, as of the last sync.
 */
@Singleton
class PhoneCalendar @Inject constructor(@param:ApplicationContext private val context: Context) {

    fun allowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /**
     * The events that touch [from] to [to], the first to start first. Null when the calendar can't be
     * read (not allowed, or its provider failed): never an empty list, which means a free day.
     */
    suspend fun events(from: Instant, to: Instant): List<CalendarEvent>? = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext null
        try {
            val span = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .also { ContentUris.appendId(it, from.toEpochMilli()) }
                .also { ContentUris.appendId(it, to.toEpochMilli()) }
                .build()
            context.contentResolver.query(span, COLUMNS, null, null, "${CalendarContract.Instances.BEGIN} ASC")
                ?.use { rows -> CalendarRows.events(generateSequence { if (rows.moveToNext()) rows.row() else null }) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The phone's calendar couldn't be read: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun Cursor.row() = CalendarRow(
        id = getLong(0),
        title = getString(1),
        calendar = getString(2),
        begin = getLong(3),
        end = getLong(4),
        allDay = getInt(5) != 0,
        status = if (isNull(6)) null else getInt(6),
        answer = if (isNull(7)) null else getInt(7)
    )

    companion object {
        private const val TAG = "PhoneCalendar"

        private val COLUMNS = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS
        )

        /** Opens [event] in the phone's calendar app, on this occurrence of it. */
        fun openIntent(event: CalendarEvent): Intent =
            Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id))
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin.toEpochMilli())
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end.toEpochMilli())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens the phone's calendar app at [moment]. */
        fun openIntent(moment: Instant): Intent {
            val at = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").also { ContentUris.appendId(it, moment.toEpochMilli()) }
            return Intent(Intent.ACTION_VIEW, at.build()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

/** A row of the phone's calendar as its provider gives it. [status] and [answer] are null when it has none. */
data class CalendarRow(
    val id: Long,
    val title: String?,
    val calendar: String?,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val status: Int?,
    val answer: Int?
)

/** From the provider's rows to the events shown (pure). */
object CalendarRows {

    /**
     * What is cancelled, or what the owner declined, isn't in their day; the same event in two calendars
     * (an invitation received twice) shows once, by the first.
     */
    fun events(rows: Sequence<CalendarRow>): List<CalendarEvent> =
        rows.filter { it.status != CalendarContract.Events.STATUS_CANCELED && it.answer != CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED }
            .map { row ->
                CalendarEvent(
                    id = row.id,
                    // One line, whatever the invitation holds: a tile has no second one for it.
                    title = row.title.orEmpty().replace(LINE_BREAKS, " ").trim().ifEmpty { NO_TITLE },
                    calendar = row.calendar.orEmpty().trim(),
                    begin = Instant.ofEpochMilli(row.begin),
                    end = Instant.ofEpochMilli(row.end),
                    allDay = row.allDay
                )
            }
            .distinctBy { listOf(it.title, it.begin, it.end, it.allDay) }
            .toList()

    const val NO_TITLE = "No title"
    private val LINE_BREAKS = Regex("[\\r\\n\\t]+")
}
