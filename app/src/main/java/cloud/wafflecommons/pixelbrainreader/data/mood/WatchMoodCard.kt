package cloud.wafflecommons.pixelbrainreader.data.mood

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The watch mood card (13.7, WC): an ordinary notification, which the Pixel Watch bridges from the
 * phone, so no watch app is needed. The mood faces are buttons on the phone and on the watch; a
 * face opens the tags step (the most used tags, each tap adds or removes one), then Save logs the
 * check-in with them and Skip logs the face alone. The card is there during the day, from a morning
 * time to an evening time, and is posted again quietly after every new check-in.
 *
 * Pure: the card's state, its hours, its tags and what a tap does. `WatchMoodCardController`
 * posts it and logs the check-ins; nothing here touches Android.
 *
 * Every card carries an id ([State.id]): a tap names the card it came from, and a tap from a card
 * that has been replaced does nothing, so a double tap on Save never logs twice.
 */
object WatchMoodCard {

    /** The tags offered after a face: what fits a watch's list without scrolling far. */
    const val MAX_TAGS = 6

    /** A face left in the tags step is logged as it stands after this long: a check-in is never lost. */
    const val PICK_TIMEOUT_MINUTES = 10L

    const val DEFAULT_MORNING = "08:00"
    const val DEFAULT_EVENING = "22:00"

    sealed interface State {
        /** The card's id: a tap carries the id of the card it came from. */
        val id: Long

        /** The faces, waiting for a check-in. */
        data class Faces(override val id: Long) : State

        /**
         * A face was tapped at [at]: its tags step, [offered] the tags shown (fixed for this pick, so
         * a button keeps its tag) and [picked] the ones tapped so far, in [offered]'s order.
         */
        data class Tags(
            override val id: Long,
            val score: Int,
            val at: LocalDateTime,
            val offered: List<String>,
            val picked: List<String>,
        ) : State

        /**
         * The card swiped away on [day] (on the phone or the watch, or with Clear all): it stays away
         * until a check-in made elsewhere, the next morning or a settings change (13.7 review).
         */
        data class Away(override val id: Long, val day: LocalDate) : State
    }

    /** What Save, Skip, a timeout or the card's dismissal logs. */
    data class CheckIn(val score: Int, val at: LocalDateTime, val tags: List<String>)

    /** A tap's result: the card's next state, and the check-in to log, if any. */
    data class Step(val next: State, val checkIn: CheckIn? = null)

    /**
     * Within the card's hours: from [morning] (included) to [evening] (excluded). An evening earlier
     * than the morning spans midnight; the same time for both means never.
     */
    fun inHours(now: LocalTime, morning: LocalTime, evening: LocalTime): Boolean = when {
        morning == evening -> false
        morning < evening -> now >= morning && now < evening
        else -> now >= morning || now < evening
    }

    /**
     * The [MAX_TAGS] tags offered after a face: the tag list's tags, the most used first (a tag's
     * uses counted through its aliases, as Settings › Moods shows them), ties A to Z.
     */
    fun topTags(tags: List<String>, uses: Map<String, Int>): List<String> =
        tags.distinct()
            .sortedWith(compareByDescending<String> { uses[it] ?: 0 }.thenBy { it.lowercase() })
            .take(MAX_TAGS)

    /**
     * A face on the faces card [cardId]: its tags step, or, with no tag to offer, the check-in at
     * once. Null when that card is no longer the one shown.
     */
    fun onFace(state: State, cardId: Long, score: Int, at: LocalDateTime, offered: List<String>, nextId: Long): Step? {
        if (state !is State.Faces || state.id != cardId || score !in 1..MoodEmojiSet.SCORES) return null
        if (offered.isEmpty()) return Step(State.Faces(nextId), CheckIn(score, at, emptyList()))
        return Step(State.Tags(nextId, score, at, offered, emptyList()))
    }

    /**
     * A tag button on the tags card [cardId]: [on] says what the button showed (add it, or take it
     * off), so a tap repeated before the card refreshes changes nothing more. Null for a card no
     * longer shown or a tag it didn't offer.
     */
    fun onTag(state: State, cardId: Long, tag: String, on: Boolean, nextId: Long): Step? {
        if (state !is State.Tags || state.id != cardId || tag !in state.offered) return null
        val picked = state.offered.filter { if (it == tag) on else it in state.picked }
        if (picked == state.picked) return null
        return Step(state.copy(id = nextId, picked = picked))
    }

    /** Save on the tags card [cardId]: the check-in with its picked tags, then the faces again. */
    fun onSave(state: State, cardId: Long, nextId: Long): Step? {
        if (state !is State.Tags || state.id != cardId) return null
        return Step(State.Faces(nextId), CheckIn(state.score, state.at, state.picked))
    }

    /** Skip on the tags card [cardId]: the face alone, then the faces again. */
    fun onSkip(state: State, cardId: Long, nextId: Long): Step? {
        if (state !is State.Tags || state.id != cardId) return null
        return Step(State.Faces(nextId), CheckIn(state.score, state.at, emptyList()))
    }

    /**
     * The tags step left alone (the timeout, the card swiped away, taken away in the evening or
     * switched off): its face is logged as it stands, with the tags picked so far. Null when no
     * face waits.
     */
    fun settle(state: State, nextId: Long): Step? =
        if (state is State.Tags) Step(State.Faces(nextId), CheckIn(state.score, state.at, state.picked)) else null

    /**
     * The card swiped away on [day]: a face waiting is logged as [settle] logs it, and the card
     * stays away ([State.Away]). Null when it is already away.
     */
    fun dismiss(state: State, nextId: Long, day: LocalDate): Step? = when (state) {
        is State.Away -> null
        is State.Faces -> Step(State.Away(nextId, day))
        is State.Tags -> Step(State.Away(nextId, day), CheckIn(state.score, state.at, state.picked))
    }

    /** True while a card swiped away stays away: the day it was swiped (an earlier day's card is a fresh one). */
    fun staysAway(state: State, today: LocalDate): Boolean = state is State.Away && !state.day.isBefore(today)

    /**
     * True when the tags step has waited [PICK_TIMEOUT_MINUTES] or more since its face. A clock set
     * back since the face (the autumn hour, a trip west) counts as waited enough: the face is logged
     * rather than left waiting.
     */
    fun timedOut(state: State, now: LocalDateTime): Boolean {
        if (state !is State.Tags) return false
        val waited = Duration.between(state.at, now)
        return waited.isNegative || waited >= Duration.ofMinutes(PICK_TIMEOUT_MINUTES)
    }

    /**
     * The whole minutes the tags step still has to wait (at least 1, at most [PICK_TIMEOUT_MINUTES]),
     * for a timeout that came early by the clock; null when it has timed out or no face waits.
     */
    fun minutesLeft(state: State, now: LocalDateTime): Long? {
        if (state !is State.Tags || timedOut(state, now)) return null
        val left = Duration.ofMinutes(PICK_TIMEOUT_MINUTES).minus(Duration.between(state.at, now))
        return ((left.seconds + 59) / 60).coerceIn(1, PICK_TIMEOUT_MINUTES)
    }

    // --- the state as the phone keeps it (device-only preferences) -------------------------------

    private const val SEP = "\u001F"
    private const val TAG_SEP = "\u001E"

    /** One line: `F|id`, `A|id|day` or `T|id|score|at|offered|picked`, with separators no tag holds. */
    fun encode(state: State): String = when (state) {
        is State.Faces -> listOf("F", state.id.toString()).joinToString(SEP)
        is State.Away -> listOf("A", state.id.toString(), state.day.toString()).joinToString(SEP)
        is State.Tags -> listOf(
            "T", state.id.toString(), state.score.toString(), state.at.toString(),
            state.offered.joinToString(TAG_SEP), state.picked.joinToString(TAG_SEP),
        ).joinToString(SEP)
    }

    /** The kept state; anything unreadable is a fresh faces card. */
    fun decode(raw: String?): State {
        val parts = raw?.split(SEP) ?: return State.Faces(0)
        return when (parts.firstOrNull()) {
            "F" -> State.Faces(parts.getOrNull(1)?.toLongOrNull() ?: 0)
            "A" -> runCatching { State.Away(parts[1].toLong(), LocalDate.parse(parts[2])) }
                .getOrElse { State.Faces(parts.getOrNull(1)?.toLongOrNull() ?: 0) }
            "T" -> runCatching {
                State.Tags(
                    id = parts[1].toLong(),
                    score = parts[2].toInt().also { require(it in 1..MoodEmojiSet.SCORES) },
                    at = LocalDateTime.parse(parts[3]),
                    offered = parts[4].split(TAG_SEP).filter { it.isNotEmpty() },
                    picked = parts[5].split(TAG_SEP).filter { it.isNotEmpty() },
                )
            }.getOrElse { State.Faces(parts.getOrNull(1)?.toLongOrNull() ?: 0) }
            else -> State.Faces(0)
        }
    }
}
