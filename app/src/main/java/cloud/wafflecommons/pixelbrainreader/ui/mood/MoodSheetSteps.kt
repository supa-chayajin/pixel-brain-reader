package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeter
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant

/** The check-in sheet's pages (v14, MM3; the owner's Q5 and Q13): one step at a time, in this order. */
internal enum class MoodSheetStep { FACE, ENERGY, CLOSER, WORDS, TAGS, NOTE }

/**
 * The rules of the sheet's steps (v14, MM3), pure for the tests: which pages a check-in shows, where
 * Next and Back lead, which words stay picked as the quadrant moves, and what Save hands over.
 */
internal object MoodSheetSteps {

    /** How long a single choice (a face, an energy, the closer quadrant) shows before the next page. */
    const val AUTO_ADVANCE_MS = 300L

    /**
     * The pages, in the owner's order (Q5): the face; the energy; "which is closer?" while the face and
     * the energy leave the quadrant between candidates, a skipped energy included (Q2, Q14); the words
     * while a quadrant is known, a word is picked or an edit [carried] words of its own (so they stay in
     * reach, untapped ones included: the review of MM3); the tags; the note. Before a face, the face alone.
     */
    fun steps(
        score: Int?,
        energy: MoodEnergy?,
        picked: MoodQuadrant?,
        words: Collection<String>,
        carried: Collection<String> = emptyList()
    ): List<MoodSheetStep> {
        if (score == null) return listOf(MoodSheetStep.FACE)
        return buildList {
            add(MoodSheetStep.FACE)
            add(MoodSheetStep.ENERGY)
            if (MoodMeter.quadrantFor(score, energy) == null) add(MoodSheetStep.CLOSER)
            if (MoodMeter.quadrantOf(score, energy, picked) != null || words.isNotEmpty() || carried.isNotEmpty()) {
                add(MoodSheetStep.WORDS)
            }
            add(MoodSheetStep.TAGS)
            add(MoodSheetStep.NOTE)
        }
    }

    /** The page Next leads to: the first page after [current]'s place that [steps] shows; null after the last. */
    fun next(current: MoodSheetStep, steps: List<MoodSheetStep>): MoodSheetStep? =
        steps.firstOrNull { it.ordinal > current.ordinal }

    /** The page Back leads to: the last page before [current]'s place that [steps] shows; null on the first. */
    fun previous(current: MoodSheetStep, steps: List<MoodSheetStep>): MoodSheetStep? =
        steps.lastOrNull { it.ordinal < current.ordinal }

    /** The page on screen: [current] while [steps] shows it, else the page shown before its place. */
    fun shown(current: MoodSheetStep, steps: List<MoodSheetStep>): MoodSheetStep =
        if (current in steps) current else previous(current, steps) ?: steps.first()

    /** The page a sheet opens on: the energy when a new check-in arrives with its face (a day card's face), else the face. */
    fun first(editing: Boolean, initialScore: Int?): MoodSheetStep =
        if (!editing && initialScore != null) MoodSheetStep.ENERGY else MoodSheetStep.FACE

    /** An edit's words as the sheet holds them: a word [vocabulary] knows by its key, any other as written (trimmed), once each. */
    fun initialWords(feelings: List<String>, vocabulary: MeterWords = MeterWords.BUILT_IN): List<String> =
        feelings.mapNotNull { vocabulary.byKey(it)?.key ?: it.trim().takeIf { word -> word.isNotEmpty() } }.distinct()

    /**
     * The words still picked once the quadrant shown becomes [quadrant]: the ones it offers, and the
     * check-in's own [carried] words, which only an untap removes. A word picked for another quadrant goes.
     */
    fun wordsAfter(
        words: List<String>,
        quadrant: MoodQuadrant?,
        carried: Collection<String>,
        vocabulary: MeterWords = MeterWords.BUILT_IN
    ): List<String> {
        val offered = vocabulary.offered(quadrant).mapTo(HashSet()) { it.key }
        return words.filter { it in offered || it in carried }
    }

    /**
     * The words page's chips: the quadrant's six, then the edit's [carried] words and each other picked
     * word they don't include, so every picked word can be untapped and a carried one tapped again (the
     * review of MM3: an untapped carried word used to vanish).
     */
    fun wordChips(
        quadrant: MoodQuadrant?,
        words: List<String>,
        carried: List<String> = emptyList(),
        vocabulary: MeterWords = MeterWords.BUILT_IN
    ): List<String> {
        val offered = vocabulary.offered(quadrant).map { it.key }
        return offered + (carried + words).distinct().filter { it !in offered }
    }

    /**
     * The pick once the face or the energy moves (the review of MM3): the quadrant the check-in showed
     * carries over while it is still a pick between the new candidates, as `MoodDayEdits.keptQuadrant`
     * carries it for a fix; none once the new face and energy derive a quadrant or rule it out. So the
     * closer page shows, picked, what Save hands over.
     */
    fun carriedPick(score: Int, energy: MoodEnergy?, shown: MoodQuadrant?): MoodQuadrant? =
        MoodMeter.storedQuadrant(score, energy, shown)

    /**
     * The closer page's choices as rows: the Mood Meter's grid (high energy on top, the unpleasant side
     * on the left), so four candidates make two rows and two make one.
     */
    fun grid(candidates: List<MoodQuadrant>): List<List<MoodQuadrant>> {
        val top = listOf(MoodQuadrant.TENSE, MoodQuadrant.CHARGED).filter { it in candidates }
        val bottom = listOf(MoodQuadrant.DRAINED, MoodQuadrant.CALM).filter { it in candidates }
        return if (top.size == 2 && bottom.size == 2) listOf(top, bottom) else listOf(top + bottom).filter { it.isNotEmpty() }
    }

    /**
     * What Save hands over: a new check-in's choice, always (the writer leaves out what was skipped); a
     * fix's only once a Mood Meter step changed, since null keeps what the day file holds (MM1's review).
     */
    fun choice(editing: Boolean, touched: Boolean, energy: MoodEnergy?, picked: MoodQuadrant?, words: List<String>): MoodMeterChoice? =
        if (editing && !touched) null else MoodMeterChoice(energy, picked, words)
}
