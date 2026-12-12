package cloud.wafflecommons.pixelbrainreader.ui.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.MoodDayEdits
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntryDto
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeter
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodMeterChoice
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodSheetStep.CLOSER
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodSheetStep.ENERGY
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodSheetStep.FACE
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodSheetStep.NOTE
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodSheetStep.TAGS
import cloud.wafflecommons.pixelbrainreader.ui.mood.MoodSheetStep.WORDS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The check-in sheet's steps (v14, MM3; the owner's Q2, Q5, Q13 and Q14). */
class MoodSheetStepsTest {

    @Test
    fun `before a face the sheet shows the face alone`() {
        assertEquals(listOf(FACE), MoodSheetSteps.steps(null, MoodEnergy.HIGH, null, emptyList()))
    }

    @Test
    fun `a face and an energy on a side skip the closer page and offer the words`() {
        assertEquals(listOf(FACE, ENERGY, WORDS, TAGS, NOTE), MoodSheetSteps.steps(5, MoodEnergy.HIGH, null, emptyList()))
        assertEquals(listOf(FACE, ENERGY, WORDS, TAGS, NOTE), MoodSheetSteps.steps(1, MoodEnergy.LOW, null, emptyList()))
    }

    @Test
    fun `an in-between check-in asks which is closer, a skipped energy included, then offers the words once picked`() {
        // The neutral face, a medium energy, or no energy at all (Q14).
        assertEquals(listOf(FACE, ENERGY, CLOSER, TAGS, NOTE), MoodSheetSteps.steps(3, MoodEnergy.LOW, null, emptyList()))
        assertEquals(listOf(FACE, ENERGY, CLOSER, TAGS, NOTE), MoodSheetSteps.steps(4, MoodEnergy.MEDIUM, null, emptyList()))
        assertEquals(listOf(FACE, ENERGY, CLOSER, TAGS, NOTE), MoodSheetSteps.steps(2, null, null, emptyList()))
        // Once a candidate is picked, its words.
        assertEquals(listOf(FACE, ENERGY, CLOSER, WORDS, TAGS, NOTE), MoodSheetSteps.steps(4, null, MoodQuadrant.CALM, emptyList()))
        // A pick the face and energy don't leave open offers nothing.
        assertEquals(listOf(FACE, ENERGY, CLOSER, TAGS, NOTE), MoodSheetSteps.steps(4, null, MoodQuadrant.TENSE, emptyList()))
    }

    @Test
    fun `picked words keep the words page in reach without a quadrant`() {
        assertEquals(listOf(FACE, ENERGY, CLOSER, WORDS, TAGS, NOTE), MoodSheetSteps.steps(3, null, null, listOf("zesty")))
    }

    @Test
    fun `next and back follow the pages shown, from any place`() {
        val steps = listOf(FACE, ENERGY, WORDS, TAGS, NOTE)
        assertEquals(ENERGY, MoodSheetSteps.next(FACE, steps))
        assertEquals(WORDS, MoodSheetSteps.next(ENERGY, steps))
        assertEquals(WORDS, MoodSheetSteps.next(CLOSER, steps))
        assertNull(MoodSheetSteps.next(NOTE, steps))
        assertEquals(ENERGY, MoodSheetSteps.previous(WORDS, steps))
        assertEquals(ENERGY, MoodSheetSteps.previous(CLOSER, steps))
        assertNull(MoodSheetSteps.previous(FACE, steps))
    }

    @Test
    fun `a page no longer shown gives way to the page before its place`() {
        val steps = listOf(FACE, ENERGY, WORDS, TAGS, NOTE)
        assertEquals(TAGS, MoodSheetSteps.shown(TAGS, steps))
        assertEquals(ENERGY, MoodSheetSteps.shown(CLOSER, steps))
        assertEquals(FACE, MoodSheetSteps.shown(NOTE, listOf(FACE)))
    }

    @Test
    fun `a new check-in arriving with its face opens on the energy`() {
        assertEquals(ENERGY, MoodSheetSteps.first(editing = false, initialScore = 4))
        assertEquals(FACE, MoodSheetSteps.first(editing = false, initialScore = null))
        assertEquals(FACE, MoodSheetSteps.first(editing = true, initialScore = 4))
    }

    @Test
    fun `an edit's words read by their keys, any other as written`() {
        assertEquals(listOf("anxious", "zesty"), MoodSheetSteps.initialWords(listOf(" Anxious", "zesty ", "", "anxious")))
    }

    @Test
    fun `a new quadrant keeps its own words and the check-in's, never another quadrant's picks`() {
        val words = listOf("excited", "anxious", "zesty")
        assertEquals(listOf("anxious", "zesty"), MoodSheetSteps.wordsAfter(words, MoodQuadrant.TENSE, carried = listOf("zesty")))
        assertEquals(listOf("excited", "zesty"), MoodSheetSteps.wordsAfter(words, MoodQuadrant.CHARGED, carried = listOf("zesty")))
        assertEquals(listOf("zesty"), MoodSheetSteps.wordsAfter(words, null, carried = listOf("zesty")))
    }

    @Test
    fun `the chips are the quadrant's six, then every other picked word`() {
        assertEquals(
            listOf("relaxed", "content", "grateful", "peaceful", "cozy", "relieved", "anxious"),
            MoodSheetSteps.wordChips(MoodQuadrant.CALM, listOf("cozy", "anxious"))
        )
        assertEquals(listOf("zesty"), MoodSheetSteps.wordChips(null, listOf("zesty")))
    }

    @Test
    fun `an edit's own words stay as chips once untapped, and keep the words page while no quadrant shows`() {
        // The review of MM3: an untapped carried word used to vanish, and with it the page under the finger.
        assertEquals(
            listOf("excited", "motivated", "proud", "happy", "focused", "inspired", "anxious", "zesty"),
            MoodSheetSteps.wordChips(MoodQuadrant.CHARGED, emptyList(), carried = listOf("anxious", "zesty"))
        )
        assertEquals(listOf("zesty", "cozy"), MoodSheetSteps.wordChips(null, listOf("cozy", "zesty"), carried = listOf("zesty")))
        assertEquals(listOf(FACE, ENERGY, CLOSER, WORDS, TAGS, NOTE), MoodSheetSteps.steps(3, null, null, emptyList(), carried = listOf("zesty")))
        assertEquals(listOf(FACE, ENERGY, CLOSER, TAGS, NOTE), MoodSheetSteps.steps(3, null, null, emptyList(), carried = emptyList()))
    }

    @Test
    fun `a move carries the quadrant shown over as the pick while it is still one`() {
        // 5 + high showed Charged; the face moved to 3: Charged is still a pick between Tense and Charged.
        assertEquals(MoodQuadrant.CHARGED, MoodSheetSteps.carriedPick(3, MoodEnergy.HIGH, MoodQuadrant.CHARGED))
        // 4 + low showed Calm; the energy cleared: Calm is still a pick between Charged and Calm.
        assertEquals(MoodQuadrant.CALM, MoodSheetSteps.carriedPick(4, null, MoodQuadrant.CALM))
        // A face and an energy that name a quadrant write none, and one ruled out goes.
        assertNull(MoodSheetSteps.carriedPick(1, MoodEnergy.HIGH, MoodQuadrant.CHARGED))
        assertNull(MoodSheetSteps.carriedPick(2, null, MoodQuadrant.CALM))
        assertNull(MoodSheetSteps.carriedPick(3, MoodEnergy.HIGH, null))
    }

    @Test
    fun `a carried pick is what save writes and what the closer page shows`() {
        val energies = listOf(null) + MoodEnergy.entries
        val shown = listOf(null) + MoodQuadrant.entries
        for (score in 1..5) for (energy in energies) for (before in shown) {
            val carried = MoodSheetSteps.carriedPick(score, energy, before)
            val written = MoodDayEdits.withMeter(MoodEntryDto(time = "08:00", score = score, label = "x"), MoodMeterChoice(energy, carried, emptyList()))
            assertEquals("score $score, energy $energy, before $before", carried?.key, written.quadrant)
            if (carried != null) assertEquals(carried, MoodMeter.quadrantOf(score, energy, carried))
        }
    }

    @Test
    fun `the closer choices sit as the Mood Meter's grid`() {
        val all = MoodQuadrant.entries.toList()
        assertEquals(listOf(listOf(MoodQuadrant.TENSE, MoodQuadrant.CHARGED), listOf(MoodQuadrant.DRAINED, MoodQuadrant.CALM)), MoodSheetSteps.grid(all))
        assertEquals(listOf(listOf(MoodQuadrant.CHARGED, MoodQuadrant.CALM)), MoodSheetSteps.grid(listOf(MoodQuadrant.CALM, MoodQuadrant.CHARGED)))
        assertEquals(listOf(listOf(MoodQuadrant.DRAINED, MoodQuadrant.CALM)), MoodSheetSteps.grid(listOf(MoodQuadrant.CALM, MoodQuadrant.DRAINED)))
        assertEquals(emptyList<List<MoodQuadrant>>(), MoodSheetSteps.grid(emptyList()))
    }

    @Test
    fun `save hands a new check-in's choice over always, a fix's only once the Mood Meter changed`() {
        val choice = MoodMeterChoice(MoodEnergy.MEDIUM, MoodQuadrant.CALM, listOf("cozy"))
        assertEquals(choice, MoodSheetSteps.choice(editing = false, touched = false, MoodEnergy.MEDIUM, MoodQuadrant.CALM, listOf("cozy")))
        assertNull(MoodSheetSteps.choice(editing = true, touched = false, MoodEnergy.MEDIUM, MoodQuadrant.CALM, listOf("cozy")))
        assertEquals(choice, MoodSheetSteps.choice(editing = true, touched = true, MoodEnergy.MEDIUM, MoodQuadrant.CALM, listOf("cozy")))
    }
}
