package cloud.wafflecommons.pixelbrainreader.wear.mood

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.MoodMeterRules
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchQuadrant
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWord
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** The Mood screen's pages, in their order (v14, WO3; the owner's Q32 and Q33): one step a page. */
enum class MoodStep { FACE, ENERGY, CLOSER, WORDS, TAGS }

/** What the edge button reads on a page: Skip while it holds no pick, Next once it does, Save on the last page. */
enum class MoodEdge { SKIP, NEXT, SAVE }

/**
 * What a check-in on the wrist offers, from the phone's last state: the device's faces (the classic
 * five before any state), the owner's score words, the tags (14.1, the owner's Q66: every tag of the
 * tag book in [tagGroups], by category; a 14.0 phone sends only the six most used, [tags]), the Mood
 * Meter's words, and whether the phone is read-only (then nothing is offered that it would refuse).
 */
data class MoodVocabulary(
    val faces: List<String> = CLASSIC_FACES,
    val scoreWords: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val meter: List<WatchQuadrant> = emptyList(),
    val readOnly: Boolean = false,
    val tagGroups: List<TagGroup> = emptyList()
) {
    /** One category of the tag book: the phone's [key] (`activities`, `people`, `places`), its [label], its [tags], most used first. */
    data class TagGroup(val key: String, val label: String, val tags: List<String>)

    /** Every tag the tags page offers: the tag book's, else the six most used. */
    val offeredTags: List<String> get() = if (tagGroups.isEmpty()) tags else tagGroups.flatMap { it.tags }

    /** The face for [score] (1 to 5). */
    fun face(score: Int): String = faces.getOrNull(score - 1) ?: CLASSIC_FACES[score - 1]

    /** The owner's word for [score]; null when the phone sent none. */
    fun scoreWord(score: Int): String? = scoreWords.getOrNull(score - 1)?.takeIf { it.isNotBlank() }

    /** The quadrant [key] names, as the phone sent it. */
    fun quadrant(key: String?): WatchQuadrant? = key?.let { wanted -> meter.firstOrNull { it.key == wanted } }

    /** The quadrant's label (the phone's, else this version's English name). */
    fun quadrantLabel(key: String): String = quadrant(key)?.label?.takeIf { it.isNotBlank() } ?: FALLBACK_LABELS[key] ?: key

    /** The words the quadrant [key] offers; none without a quadrant or before the phone sent them. */
    fun wordsOf(key: String?): List<WatchWord> = quadrant(key)?.words.orEmpty()

    companion object {
        /** The faces before the phone sends its own: the app's classic set, score 1 to 5. */
        val CLASSIC_FACES = listOf("😫", "😞", "😐", "🙂", "🤩")

        private val FALLBACK_LABELS = mapOf(
            MoodMeterRules.CHARGED to "Charged",
            MoodMeterRules.CALM to "Calm",
            MoodMeterRules.TENSE to "Tense",
            MoodMeterRules.DRAINED to "Drained"
        )

        /** The tag book's categories, as the phone names them, for a group sent without its label. */
        private val CATEGORY_LABELS = mapOf("activities" to "Activities", "people" to "People", "places" to "Places")

        fun of(state: WatchState?): MoodVocabulary {
            val mood = state?.mood ?: return MoodVocabulary()
            return MoodVocabulary(
                faces = mood.faces.takeIf { faces -> faces.size == CLASSIC_FACES.size && faces.all { it.isNotBlank() } } ?: CLASSIC_FACES,
                scoreWords = mood.words,
                tags = mood.tags.filter { it.isNotBlank() }.distinct(),
                meter = mood.meter,
                readOnly = state.readOnly,
                tagGroups = groups(state)
            )
        }

        /** The tag book's groups in the phone's order, each tag once, an empty group left out. */
        private fun groups(state: WatchState): List<TagGroup> {
            val seen = HashSet<String>()
            return state.mood.tagBook.mapNotNull { group ->
                val tags = group.tags.filter { it.isNotBlank() && seen.add(it) }
                if (tags.isEmpty()) return@mapNotNull null
                val label = group.label.takeIf { it.isNotBlank() } ?: CATEGORY_LABELS[group.key] ?: group.key
                TagGroup(group.key, label, tags)
            }
        }
    }
}

/**
 * A check-in on the wrist as the screen holds it: the [checkIn] logged (the `mood` action's id) with
 * its [score] at [loggedAt] (the tap's moment, epoch ms), then the picks, each with whether it was
 * touched (only a touched part is sent, so a part fixed on the phone meanwhile is kept), the page on
 * screen, and the last details [sent]. [notKept]: the last face tapped couldn't be kept on the watch.
 */
data class MoodDraft(
    val checkIn: String? = null,
    val score: Int? = null,
    val loggedAt: Long? = null,
    val energy: String? = null,
    val pick: String? = null,
    val feelings: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val energyTouched: Boolean = false,
    val pickTouched: Boolean = false,
    val feelingsTouched: Boolean = false,
    val tagsTouched: Boolean = false,
    val step: MoodStep = MoodStep.FACE,
    val sent: String? = null,
    val notKept: Boolean = false
)

/**
 * The Mood screen's rules (v14, WO3), pure for the tests: the phone's sheet's steps (MM3) with the
 * bridge's copy of the Mood Meter's rules, and the details each Save or leave sends (Q33).
 */
object MoodFlow {

    /** How long a single choice (an energy, the closer quadrant) shows before the next page, as on the phone. */
    const val AUTO_ADVANCE_MS = 300L

    /**
     * How long the screen stays on a check-in it comes back to: as long as the phone asks a quick
     * check-in's energy (MoodQuickEnergy.ASK_MINUTES).
     */
    const val DRAFT_MINUTES = 10L

    /** The check-in [checkIn] was logged with the face [score] at [at]: the next page is the energy. */
    fun logged(draft: MoodDraft, checkIn: String, score: Int, at: Long): MoodDraft =
        draft.copy(checkIn = checkIn, score = score, loggedAt = at, step = MoodStep.ENERGY, notKept = false)

    /**
     * True when the screen, coming back at [now], should finish the check-in it holds and start over
     * on the faces: logged [DRAFT_MINUTES] or more before, on another day in [zone], after [now] (the
     * clock set back since), or at a moment the draft doesn't know. Hours later, the picks would go to
     * a check-in long past.
     */
    fun expired(draft: MoodDraft, now: Instant, zone: ZoneId): Boolean {
        if (draft.checkIn == null) return false
        val at = draft.loggedAt?.let(Instant::ofEpochMilli) ?: return true
        if (now.isBefore(at) || Duration.between(at, now) >= Duration.ofMinutes(DRAFT_MINUTES)) return true
        return at.atZone(zone).toLocalDate() != now.atZone(zone).toLocalDate()
    }

    /**
     * The pages: the face alone until a check-in is logged; then the energy; "which is closer?" while
     * the face and the energy leave it between quadrants (a skipped energy included); the quadrant's
     * words while one is known (or a word is picked); the tags when the phone sent some. The closer
     * and the words need the phone's Mood Meter words, which come with its first state.
     */
    fun steps(draft: MoodDraft, vocabulary: MoodVocabulary): List<MoodStep> {
        val score = draft.score
        if (draft.checkIn == null || score == null) return listOf(MoodStep.FACE)
        return buildList {
            add(MoodStep.ENERGY)
            if (MoodMeterRules.quadrantFor(score, draft.energy) == null && vocabulary.meter.isNotEmpty()) add(MoodStep.CLOSER)
            if (vocabulary.wordsOf(quadrant(draft)).isNotEmpty() || draft.feelings.isNotEmpty()) add(MoodStep.WORDS)
            if (vocabulary.offeredTags.isNotEmpty() || draft.tags.isNotEmpty()) add(MoodStep.TAGS)
        }
    }

    /** The page on screen: the draft's while the steps show it, else the page before its place. */
    fun shown(draft: MoodDraft, vocabulary: MoodVocabulary): MoodStep {
        val steps = steps(draft, vocabulary)
        return if (draft.step in steps) draft.step else steps.lastOrNull { it.ordinal < draft.step.ordinal } ?: steps.first()
    }

    /** The page Next leads to; null on the last page. */
    fun next(draft: MoodDraft, vocabulary: MoodVocabulary): MoodStep? {
        val shown = shown(draft, vocabulary)
        return steps(draft, vocabulary).firstOrNull { it.ordinal > shown.ordinal }
    }

    /** The page a swipe back leads to; null on the first page (the swipe then leaves the screen). */
    fun previous(draft: MoodDraft, vocabulary: MoodVocabulary): MoodStep? {
        val shown = shown(draft, vocabulary)
        return steps(draft, vocabulary).lastOrNull { it.ordinal < shown.ordinal }
    }

    /** The edge button's word on the page on screen. */
    fun edge(draft: MoodDraft, vocabulary: MoodVocabulary): MoodEdge {
        val shown = shown(draft, vocabulary)
        return when {
            next(draft, vocabulary) == null -> MoodEdge.SAVE
            holdsPick(draft, shown) -> MoodEdge.NEXT
            else -> MoodEdge.SKIP
        }
    }

    /** The quadrant the check-in shows: derived from the face and the energy, else the pick while it is a candidate. */
    fun quadrant(draft: MoodDraft): String? {
        val score = draft.score ?: return null
        return MoodMeterRules.quadrantOf(score, draft.energy, draft.pick)
    }

    /** The quadrants "which is closer?" offers. */
    fun candidates(draft: MoodDraft): List<String> {
        val score = draft.score ?: return emptyList()
        return MoodMeterRules.candidates(score, draft.energy)
    }

    /**
     * The energy [key] picked, or taken back by a second tap. The quadrant shown carries over as the
     * pick while it is still one between the new candidates (the phone's `carriedPick`), and the words
     * the new quadrant doesn't offer go.
     */
    fun pickEnergy(draft: MoodDraft, key: String, vocabulary: MoodVocabulary): MoodDraft {
        val score = draft.score ?: return draft
        val energy = MoodMeterRules.energyKey(key)?.takeIf { it != draft.energy }
        val pick = MoodMeterRules.storedQuadrant(score, energy, quadrant(draft))
        return withWordsFor(
            draft.copy(energy = energy, energyTouched = true, pick = pick, pickTouched = draft.pickTouched || pick != draft.pick),
            vocabulary
        )
    }

    /** The closer quadrant [key] picked, or taken back by a second tap; a key that isn't a candidate changes nothing. */
    fun pickCloser(draft: MoodDraft, key: String, vocabulary: MoodVocabulary): MoodDraft {
        val wanted = MoodMeterRules.quadrantKey(key)?.takeIf { it in candidates(draft) } ?: return draft
        val pick = wanted.takeIf { it != draft.pick }
        return withWordsFor(draft.copy(pick = pick, pickTouched = true), vocabulary)
    }

    /** The word [key] picked or untapped. */
    fun toggleWord(draft: MoodDraft, key: String): MoodDraft =
        draft.copy(feelings = toggled(draft.feelings, key), feelingsTouched = true)

    /** The tag [tag] picked or untapped. */
    fun toggleTag(draft: MoodDraft, tag: String): MoodDraft =
        draft.copy(tags = toggled(draft.tags, tag), tagsTouched = true)

    /**
     * The rest of the check-in as the phone takes it (Q33): the logged face, and each part touched so
     * far, a pick taken back as `""` (energy, quadrant) or an empty list; null before a check-in or
     * while nothing was touched. The quadrant is the one the phone writes: a pick between quadrants
     * only, never a derived one.
     */
    fun details(draft: MoodDraft, id: String, at: Long): WatchAction.MoodDetails? {
        val checkIn = draft.checkIn ?: return null
        val score = draft.score ?: return null
        if (!draft.energyTouched && !draft.pickTouched && !draft.feelingsTouched && !draft.tagsTouched) return null
        return WatchAction.MoodDetails(
            id = id,
            at = at,
            checkIn = checkIn,
            energy = if (draft.energyTouched) draft.energy.orEmpty() else null,
            quadrant = if (draft.pickTouched) MoodMeterRules.storedQuadrant(score, draft.energy, draft.pick).orEmpty() else null,
            feelings = draft.feelings.takeIf { draft.feelingsTouched },
            tags = draft.tags.takeIf { draft.tagsTouched },
            score = score
        )
    }

    /** What [details] say, their id and moment aside: the same details aren't sent twice. */
    fun signature(details: WatchAction.MoodDetails): String =
        BridgeCodec.encode(details.copy(id = SIGNATURE_ID, at = 1L)).decodeToString()

    private fun holdsPick(draft: MoodDraft, step: MoodStep): Boolean = when (step) {
        MoodStep.FACE -> false
        MoodStep.ENERGY -> draft.energy != null
        MoodStep.CLOSER -> draft.pick != null
        MoodStep.WORDS -> draft.feelings.isNotEmpty()
        MoodStep.TAGS -> draft.tags.isNotEmpty()
    }

    /** The words still picked once the quadrant shown moved: the ones it offers. */
    private fun withWordsFor(draft: MoodDraft, vocabulary: MoodVocabulary): MoodDraft {
        val offered = vocabulary.wordsOf(quadrant(draft)).mapTo(HashSet()) { it.key }
        val words = draft.feelings.filter { it in offered }
        return if (words == draft.feelings) draft else draft.copy(feelings = words, feelingsTouched = true)
    }

    private fun toggled(items: List<String>, item: String): List<String> = when {
        item in items -> items - item
        items.size >= WatchActions.MAX_LIST || item.length > WatchActions.MAX_KEY -> items
        else -> items + item
    }

    private const val SIGNATURE_ID = "signature"
}
