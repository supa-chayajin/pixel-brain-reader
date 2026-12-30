package cloud.wafflecommons.pixelbrainreader.ui.mood

import android.util.Log
import androidx.lifecycle.ViewModel
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuickDetails
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.repository.QuickCheckIn
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.inject.Inject

/**
 * A face tapped on the Mood widget (15.0; the owner's answer of 2026-12-26: "the full process when I
 * log a mood from the widget"). The check-in is written at the tap, as the widget always did, so the
 * sheet that then asks the rest can be left on any page: what was picked until then ([picked]) goes
 * into that check-in when the sheet ends ([end]), once. Both writes run in the app's own scope: the
 * activity is gone before the last one is done.
 */
@HiltViewModel
class WidgetCheckInViewModel @Inject constructor(
    private val moods: MoodRepository,
    private val gamification: GamificationPreferences,
    private val grantXp: GrantXpUseCase,
    @param:ApplicationScope private val scope: CoroutineScope
) : ViewModel() {

    private val _at = MutableStateFlow<LocalDateTime?>(null)

    /** When the face was tapped, to the minute: the check-in's own time, which the sheet shows and doesn't change. */
    val at: StateFlow<LocalDateTime?> = _at.asStateFlow()

    /** When the sheet opened, to the minute; null in a sheet the system brought back without this. */
    var opened: LocalDateTime? = null
        private set

    private val _failed = MutableStateFlow(false)

    /** The face couldn't be written: there is nothing to complete. */
    val failed: StateFlow<Boolean> = _failed.asStateFlow()

    // Main thread only.
    private var writing: Deferred<QuickCheckIn?>? = null
    private var draft: MoodCheckInDraft? = null
    private var ended = false

    /** The sheet opens: with the face the widget's tap picked, or on its faces ([score] null: the Mood tile, 15.1's QT). */
    fun open(score: Int?) {
        opened = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        if (score != null) log(score)
    }

    /**
     * Writes the check-in of [score] for right now, once for this sheet, and earns the widget's XP. A
     * same-minute, same-face repeat is the check-in already there (`MoodRepository.addQuickCheckIn`).
     */
    fun log(score: Int) {
        if (writing != null) return
        val moment = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        _at.value = moment
        writing = scope.async {
            try {
                val entry = MoodEntry(
                    // ROOT: a persisted key, ASCII digits whatever the phone's language.
                    time = String.format(Locale.ROOT, "%02d:%02d", moment.hour, moment.minute),
                    score = score,
                    // The face as its label, as the sheet and the watch write it.
                    label = gamification.moodEmojiSetFlow.first().forScore(score),
                    activities = emptyList(),
                    note = null
                )
                val checkIn = moods.addQuickCheckIn(moment.toLocalDate(), entry)
                if (checkIn.written) earn()
                checkIn
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "The widget's check-in couldn't be saved: ${e.javaClass.simpleName}")
                _failed.value = true
                null
            }
        }
    }

    private suspend fun earn() {
        try {
            grantXp.execute(XP_SOURCE, XpActionType.MOOD_LOGGED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "XP not granted for a widget check-in: ${e.javaClass.simpleName}")
        }
    }

    /** What the sheet holds now, at each change. Opened on its faces, its first one is the check-in: written at once. */
    fun picked(draft: MoodCheckInDraft) {
        log(draft.score)
        this.draft = draft
    }

    /**
     * The sheet ended, saved or left halfway: what it picked goes into the check-in. Only the first end
     * counts. [say] gets the line to show, on the main thread, once it is written.
     */
    fun end(say: (String) -> Unit) = finish(say) { day, checkIn ->
        val held = draft ?: return@finish SAVED
        val details = MoodQuickDetails.of(checkIn.entry, held.score, held.activities, held.note, held.meter)
        when (moods.updateEntry(day, checkIn.entry, details.score, details.activities, details.note, details.meter)) {
            is MoodWrite.Done -> SAVED
            // The face is there; the rest isn't.
            MoodWrite.Changed, MoodWrite.Failed, MoodWrite.ReadOnly -> "Only the face was saved"
        }
    }

    /**
     * The tap was a slip: its check-in goes. One that was already there when the face was tapped (a second
     * tap within the minute) stays: this tap added nothing.
     */
    fun delete(say: (String) -> Unit) = finish(say) { day, checkIn ->
        when {
            !checkIn.written -> "Nothing added: that check-in was already there"
            moods.deleteEntry(day, checkIn.entry) is MoodWrite.Done -> "Check-in deleted"
            else -> "Couldn't delete the check-in"
        }
    }

    private fun finish(say: (String) -> Unit, last: suspend (LocalDate, QuickCheckIn) -> String) {
        val written = writing ?: return
        val day = _at.value?.toLocalDate() ?: return
        if (ended) return
        ended = true
        // A face that couldn't be written is said by the sheet ([failed]); once it has ended, here.
        val saidBySheet = _failed.value
        scope.launch {
            val checkIn = written.await()
            val line = when {
                checkIn != null -> last(day, checkIn)
                saidBySheet -> return@launch
                else -> NOT_SAVED
            }
            withContext(Dispatchers.Main) { say(line) }
        }
    }

    private companion object {
        const val TAG = "WidgetCheckIn"
        const val SAVED = "Check-in saved"
        const val NOT_SAVED = "Couldn't save the check-in"

        /** The XP history's source for the widget's check-ins, as "mood_watch" for the watch's: never renamed. */
        const val XP_SOURCE = "mood_widget"
    }
}
