package cloud.wafflecommons.pixelbrainreader.data.notifications

import android.content.Context
import android.util.Log
import cloud.wafflecommons.pixelbrainreader.bridge.AckStatus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.data.capture.CheckInRouting
import cloud.wafflecommons.pixelbrainreader.data.local.preferences.GamificationPreferences
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEntryIds
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodRepository
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodWrite
import cloud.wafflecommons.pixelbrainreader.data.wear.KeptPrompt
import cloud.wafflecommons.pixelbrainreader.data.wear.WatchCopies
import cloud.wafflecommons.pixelbrainreader.domain.gamification.GrantXpUseCase
import cloud.wafflecommons.pixelbrainreader.domain.gamification.XpActionType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The evening check-in's steps (v12, MM4; 14.1, WO7), the same whether tapped on the phone's
 * notification ([CheckInReceiver]) or on the watch's (`WatchActionRouter`): a face (XP
 * `mood_checkin`), its energy written into that check-in, or skipped, then the line step on the phone
 * (Q53: no typing reaches the wrist). The watch's copy follows each step: it moves on to the energy
 * after a face and goes after the energy; the phone's goes when the watch answers.
 */
@Singleton
class EveningCheckIn @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val moods: MoodRepository,
    private val grantXp: GrantXpUseCase,
    private val gamification: GamificationPreferences,
    private val copies: WatchCopies
) {

    /** The worker's post: on the phone, and on the watch when it posts its own (then the phone's stays off the wrist). */
    suspend fun ask(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()) {
        val set = gamification.moodEmojiSetFlow.first()
        val words = gamification.moodScoreWordsFlow.first()
        val copy = copies.offer(CheckInPrompts.asked(set, words, now, zone), now)
        NotificationHelper.postCheckInMood(context, set, words, copy)
    }

    /**
     * A face tapped at [time] on [day]: written (a repeated tap finds the one written), XP once, then
     * the energy step for that check-in, or the line when it already has an energy or no id. [kept] and
     * [answeredBy]: the watch's prompt and the action that answered it (null: the phone's notification).
     */
    suspend fun face(score: Int, day: LocalDate, time: LocalTime, kept: KeptPrompt? = null, answeredBy: String? = null) {
        val fromWatch = answeredBy != null
        val set = gamification.moodEmojiSetFlow.first()
        val words = gamification.moodScoreWordsFlow.first()
        val entry = MoodEntry(
            // ROOT: a persisted key, ASCII digits whatever the phone's language.
            time = String.format(Locale.ROOT, "%02d:%02d", time.hour, time.minute),
            score = score,
            label = CheckInRouting.entryLabel(score),
            activities = emptyList(),
            note = null
        )
        // 13.5: a check-in in the same minute no longer replaces the last one, so a second quick tap of the
        // same mood writes nothing and earns nothing: the widget's rule, checked under the write lock.
        val checkIn = moods.addQuickCheckIn(day, entry)
        if (checkIn.written) {
            try {
                grantXp.execute(XP_SOURCE, XpActionType.MOOD_LOGGED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "XP not granted for a check-in: ${e.javaClass.simpleName}")
            }
        }
        val label = CheckInRouting.scoreLabel(score, set, words)
        val written = checkIn.entry
        if (MoodEntryIds.isValid(written.id) && written.energy == null) {
            // v14 (MM4): the energy next, for that check-in, on both sides.
            val asked = kept ?: copies.kept(CheckInPrompts.id(day)) ?: CheckInPrompts.asked(set, words, System.currentTimeMillis(), ZoneId.systemDefault())
            val moved = CheckInPrompts.afterFace(asked, day, written.id, score, label, answeredBy)
            val copy = copies.offer(moved)
            if (fromWatch) {
                // The watch asks the energy: the phone's copy goes (clearing one clears the other).
                NotificationHelper.cancelCheckIn(context)
            } else {
                NotificationHelper.postCheckInEnergy(context, label, day, written.id, score, copy)
            }
        } else {
            // A repeat that already has an energy (saved from the sheet that minute), or an older file's
            // check-in without an id: straight on to the line.
            line(CheckInRouting.savedTitle(label, MoodEnergy.fromKey(written.energy)), popUp = fromWatch)
        }
    }

    /** The energy for the check-in [id] of [day] (its face [score]), then the line, titled with what was saved. */
    suspend fun energy(day: LocalDate, id: String, score: Int, energy: MoodEnergy, fromWatch: Boolean) {
        val result = moods.setEnergy(day, MoodEntry(time = "", score = score, label = "", activities = emptyList(), id = id), energy)
        // Titled with the face the check-in holds now (fixed in the app meanwhile, it shows the new one).
        val title = if (result is MoodWrite.Done) {
            CheckInRouting.savedTitle(CheckInRouting.scoreLabel(result.entry.score, gamification.moodEmojiSetFlow.first(), gamification.moodScoreWordsFlow.first()), energy)
        } else {
            CheckInRouting.ENERGY_NOT_SAVED
        }
        line(title, popUp = fromWatch)
    }

    /**
     * No energy, on to the line, titled with the face the check-in holds now (MM7's review: fixed in the
     * app meanwhile, it shows its new face); [score] when the check-in can't be found or read. A new,
     * silent heads-up: on the phone, tapping the step's text closed the shade.
     */
    suspend fun skip(day: LocalDate?, id: String?, score: Int) {
        val current = if (day != null && id != null) {
            try {
                moods.getDailyMood(day).first()?.entries?.firstOrNull { it.id == id }?.score
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't read the check-in for the skip's title: ${e.javaClass.simpleName}")
                null
            }
        } else {
            null
        }
        val label = CheckInRouting.scoreLabel(current ?: score, gamification.moodEmojiSetFlow.first(), gamification.moodScoreWordsFlow.first())
        line(CheckInRouting.savedTitle(label, null), popUp = true)
    }

    /** An energy tap the phone couldn't read: the line step says so; the check-in itself is saved. */
    suspend fun energyNotSaved() = line(CheckInRouting.ENERGY_NOT_SAVED, popUp = false)

    /** The phone's line and done steps stay off the wrist while the watch asks the check-in (Q53). */
    suspend fun phoneOnly(): Boolean = copies.localOnly(WatchPromptKinds.CHECK_IN)

    /** The watch's copy goes (the check-in ended on the phone: answered, done, or a line step left). */
    suspend fun ended() = copies.withdrawKind(WatchPromptKinds.CHECK_IN)

    /**
     * The watch's answer to the check-in's [kept] prompt (WO7), tapped at [moment]: a face of its first
     * step, the energy or Skip of the energy step. Rejected when the phone moved past the step it answers
     * (answered on the phone meanwhile): the watch drops it and what names it, and the next state shows
     * the energy step of the phone's face. A clear is the router's (both copies go).
     */
    suspend fun answer(kept: KeptPrompt, action: WatchAction.Prompt, moment: LocalDateTime): AckStatus {
        val choice = action.choice ?: return AckStatus.REJECTED
        val step = kept.prompt.steps.firstOrNull() ?: return AckStatus.REJECTED
        return when (action.step) {
            WatchPromptKinds.STEP_MOOD -> when {
                // The resend of the answer that moved it on (its answer lost): applied, nothing written again.
                step.key != WatchPromptKinds.STEP_MOOD ->
                    if (kept.extras[CheckInPrompts.EXTRA_ANSWERED_BY] == action.id) AckStatus.APPLIED else AckStatus.REJECTED
                else -> {
                    val score = choice.toIntOrNull()?.takeIf { it in 1..5 } ?: return AckStatus.REJECTED
                    // Its day (Q55: an answer tapped before the phone's midnight counts for it), at the tap's time.
                    val day = CheckInPrompts.dayOf(kept.prompt.id) ?: moment.toLocalDate()
                    face(score, day, moment.toLocalTime(), kept, answeredBy = action.id)
                    AckStatus.APPLIED
                }
            }
            WatchPromptKinds.STEP_ENERGY -> {
                if (step.key != WatchPromptKinds.STEP_ENERGY) return AckStatus.REJECTED
                val day = kept.extras[CheckInPrompts.EXTRA_DATE]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val id = kept.extras[CheckInPrompts.EXTRA_ENTRY]?.takeIf { MoodEntryIds.isValid(it) }
                val score = kept.extras[CheckInPrompts.EXTRA_SCORE]?.toIntOrNull()
                if (day == null || id == null || score == null) return AckStatus.REJECTED
                // Either way the line step replaces the phone's copy with a new heads-up, and the watch's goes.
                if (choice == WatchPromptKinds.CHOICE_SKIP) {
                    skip(day, id, score)
                    return AckStatus.APPLIED
                }
                val energy = MoodEnergy.fromKey(choice) ?: return AckStatus.REJECTED
                energy(day, id, score, energy, fromWatch = true)
                AckStatus.APPLIED
            }
            else -> AckStatus.REJECTED
        }
    }

    /** The line step, after the watch's copy went; off the wrist while the watch asks the check-in. */
    private suspend fun line(title: String, popUp: Boolean) {
        ended()
        NotificationHelper.postCheckInLine(context, title, popUp = popUp, localOnly = phoneOnly())
    }

    companion object {
        private const val TAG = "EveningCheckIn"

        /** The evening check-in's XP, wherever it is answered (never the watch's quick log's `mood_watch`). */
        const val XP_SOURCE = "mood_checkin"
    }
}
