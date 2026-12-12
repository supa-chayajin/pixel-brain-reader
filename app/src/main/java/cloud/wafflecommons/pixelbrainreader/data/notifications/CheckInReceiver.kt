package cloud.wafflecommons.pixelbrainreader.data.notifications

import cloud.wafflecommons.pixelbrainreader.data.device.VaultWriteGate
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import cloud.wafflecommons.pixelbrainreader.data.capture.CheckInRouting
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEntryIds
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyDashboardRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.DailyNoteRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.repository.ScratchRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.TaskRepository
import cloud.wafflecommons.pixelbrainreader.di.ApplicationScope
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import javax.inject.Inject

/**
 * Answers the evening check-in notification without opening the app: a mood tap logs the mood and
 * asks its energy (v14, MM4: one tap, written into that check-in; tapping the text skips it, a swipe
 * leaves it without), then one line; a reply files that line ([CheckInRouting]). Not exported — only
 * our own notification's PendingIntents reach it. Writes go through the same repositories as the app
 * (each requests its own batched push).
 */
@AndroidEntryPoint
class CheckInReceiver : BroadcastReceiver() {

    @Inject lateinit var moodRepository: MoodRepository
    @Inject lateinit var dashboardRepository: DailyDashboardRepository
    @Inject lateinit var dailyNoteRepository: DailyNoteRepository
    @Inject lateinit var taskRepository: TaskRepository
    @Inject lateinit var scratchRepository: ScratchRepository
    @Inject lateinit var grantXpUseCase: GrantXpUseCase
    @Inject lateinit var gamificationPreferences: GamificationPreferences
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (VaultWriteGate.readOnly) return // a read-only device logs nothing
        val pending = goAsync()
        val app = context.applicationContext
        appScope.launch {
            try {
                when (intent.action) {
                    ACTION_MOOD -> logMood(app, intent.getIntExtra(EXTRA_SCORE, 0))
                    ACTION_ENERGY -> logEnergy(app, intent)
                    ACTION_ENERGY_SKIP -> skipEnergy(app, intent)
                    ACTION_REPLY -> reply(app, intent, forceGratitude = false)
                    ACTION_GRATITUDE -> reply(app, intent, forceGratitude = true)
                    ACTION_DONE -> NotificationHelper.cancelCheckIn(app)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Check-in action failed", e)
                NotificationHelper.postCheckInDone(app, "Couldn't save that. Open the app to add it.")
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun logMood(context: Context, score: Int) {
        val mood = CheckInRouting.MOODS.firstOrNull { it.first == score } ?: return
        val now = LocalTime.now()
        val time = String.format(Locale.ROOT, "%02d:%02d", now.hour, now.minute)
        // 13.5: a check-in in the same minute no longer replaces the last one, so a second quick tap of
        // the same mood writes nothing and earns nothing: the widget's rule, checked under the write lock.
        val today = LocalDate.now()
        val checkIn = moodRepository.addQuickCheckIn(
            today,
            MoodEntry(time = time, score = score, label = mood.second, activities = emptyList(), note = null)
        )
        if (checkIn.written) runCatching { grantXpUseCase.execute("mood_checkin", XpActionType.MOOD_LOGGED) }
        val label = CheckInRouting.buttonLabel(mood, gamificationPreferences.moodEmojiSetFlow.first())
        // v14 (MM4): the energy next, for that check-in. A repeat that already has one (saved from the sheet
        // that minute) keeps it, and one an older file holds without an id: straight on to the line.
        val known = MoodEnergy.fromKey(checkIn.entry.energy)
        if (MoodEntryIds.isValid(checkIn.entry.id) && checkIn.entry.energy == null) {
            NotificationHelper.postCheckInEnergy(context, label, today, checkIn.entry.id, score)
        } else {
            NotificationHelper.postCheckInLine(context, CheckInRouting.savedTitle(label, known))
        }
    }

    /**
     * The energy tapped on step 2 (v14, MM4): written into the check-in the step was posted for (its day and
     * id in the action), then the line step, as before. A check-in gone meanwhile, or a write that fails,
     * says so in the line step's title: the mood itself is saved.
     */
    private suspend fun logEnergy(context: Context, intent: Intent) {
        val score = intent.getIntExtra(EXTRA_SCORE, 0)
        val energy = MoodEnergy.fromKey(intent.getStringExtra(EXTRA_ENERGY))
        val date = intent.getStringExtra(EXTRA_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val id = intent.getStringExtra(EXTRA_ENTRY_ID)?.takeIf { MoodEntryIds.isValid(it) }
        val result = if (energy != null && date != null && id != null) {
            moodRepository.setEnergy(date, MoodEntry(time = "", score = score, label = "", activities = emptyList(), id = id), energy)
        } else {
            null
        }
        // Titled with the face the check-in holds now (fixed in the app meanwhile, it shows the new one).
        val title = if (result is MoodWrite.Done) {
            CheckInRouting.savedTitle(CheckInRouting.scoreLabel(result.entry.score, gamificationPreferences.moodEmojiSetFlow.first()), energy)
        } else {
            CheckInRouting.ENERGY_NOT_SAVED
        }
        NotificationHelper.postCheckInLine(context, title)
    }

    /**
     * The energy step's text tapped (v14, MM4, the owner's call): no energy, on to the line step, titled
     * with the face the check-in holds now, as [logEnergy] titles (MM7's review: a check-in fixed in the
     * app meanwhile shows its new face); the face tapped when the check-in can't be found or read.
     */
    private suspend fun skipEnergy(context: Context, intent: Intent) {
        val date = intent.getStringExtra(EXTRA_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        val id = intent.getStringExtra(EXTRA_ENTRY_ID)?.takeIf { MoodEntryIds.isValid(it) }
        val current = if (date != null && id != null) {
            try {
                moodRepository.getDailyMood(date).first()?.entries?.firstOrNull { it.id == id }?.score
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read the check-in for the skip's title: ${e.javaClass.simpleName}")
                null
            }
        } else {
            null
        }
        val score = current ?: intent.getIntExtra(EXTRA_SCORE, 0)
        val label = CheckInRouting.scoreLabel(score, gamificationPreferences.moodEmojiSetFlow.first())
        NotificationHelper.postCheckInLine(context, CheckInRouting.savedTitle(label, null), popUp = true)
    }

    private suspend fun reply(context: Context, intent: Intent, forceGratitude: Boolean) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString().orEmpty()
        val routed = CheckInRouting.route(text, forceGratitude)
        if (routed == null) {
            NotificationHelper.cancelCheckIn(context)
            return
        }
        val today = LocalDate.now()
        val message = when (routed.destination) {
            CheckInRouting.Destination.MOMENT -> {
                dashboardRepository.addTimelineEntry(today, routed.text, routed.guess.time ?: LocalTime.now().withSecond(0).withNano(0))
                "Added to today's timeline."
            }
            CheckInRouting.Destination.GRATITUDE -> {
                dailyNoteRepository.addGratitude(today, routed.text)
                "Added to today's gratitude."
            }
            CheckInRouting.Destination.TASK_TOMORROW -> {
                taskRepository.addTask(routed.text, today.plusDays(1), routed.guess.time)
                "Added to tomorrow's tasks."
            }
            CheckInRouting.Destination.SCRAP -> {
                scratchRepository.saveScrap(routed.text, 0xFF000000.toInt())
                "Added to the scratchpad."
            }
        }
        NotificationHelper.postCheckInDone(context, message)
    }

    companion object {
        private const val TAG = "CheckInReceiver"
        const val ACTION_MOOD = "cloud.wafflecommons.pixelbrainreader.checkin.MOOD"
        const val ACTION_ENERGY = "cloud.wafflecommons.pixelbrainreader.checkin.ENERGY"
        const val ACTION_ENERGY_SKIP = "cloud.wafflecommons.pixelbrainreader.checkin.ENERGY_SKIP"
        const val ACTION_REPLY = "cloud.wafflecommons.pixelbrainreader.checkin.REPLY"
        const val ACTION_GRATITUDE = "cloud.wafflecommons.pixelbrainreader.checkin.GRATITUDE"
        const val ACTION_DONE = "cloud.wafflecommons.pixelbrainreader.checkin.DONE"
        const val EXTRA_SCORE = "score"
        const val EXTRA_ENERGY = "energy"
        const val EXTRA_DATE = "date"
        const val EXTRA_ENTRY_ID = "entry_id"
        const val KEY_TEXT = "checkin_text"
    }
}
