package cloud.wafflecommons.pixelbrainreader.data.capture

import cloud.wafflecommons.pixelbrainreader.data.capture.CheckInRouting.Destination
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodScoreWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class CheckInRoutingTest {

    @Test
    fun `a plain line is a moment of the day, not a scrap`() {
        val r = CheckInRouting.route("Belle balade au bord du lac")!!
        assertEquals(Destination.MOMENT, r.destination)
        assertEquals("Belle balade au bord du lac", r.text)
    }

    @Test
    fun `a written time stays on the moment`() {
        assertEquals(LocalTime.of(18, 0), CheckInRouting.route("18h apéro avec Sam")!!.guess.time)
    }

    @Test
    fun `gratitude by words or by the Thankful field`() {
        assertEquals(Destination.GRATITUDE, CheckInRouting.route("Merci pour le dîner")!!.destination)
        val forced = CheckInRouting.route("le soleil", forceGratitude = true)!!
        assertEquals(Destination.GRATITUDE, forced.destination)
        assertEquals("le soleil", forced.text)
    }

    @Test
    fun `a to-do at night is for tomorrow, an idea goes to the scratchpad`() {
        assertEquals(Destination.TASK_TOMORROW, CheckInRouting.route("Appeler le garage à 9h")!!.destination)
        val idea = CheckInRouting.route("Idée : un carnet de voyage")!!
        assertEquals(Destination.SCRAP, idea.destination)
        assertEquals("💡 un carnet de voyage", idea.text)
    }

    @Test
    fun `an empty reply does nothing`() {
        assertNull(CheckInRouting.route("   "))
        assertNull(CheckInRouting.route("", forceGratitude = true))
    }

    @Test
    fun `mood buttons use scores and labels the app already stores`() {
        assertEquals(listOf(4, 3, 2), CheckInRouting.MOODS.map { it.first })
        assertEquals(listOf("Good", "Okay", "Bad"), CheckInRouting.MOODS.map { it.second })
    }

    @Test
    fun `mood buttons wear the faces of the device's emoji set and the owner's words (S-F4)`() {
        assertEquals(
            listOf("🙂 Good", "😐 Okay", "😞 Bad"),
            CheckInRouting.MOODS.map { CheckInRouting.buttonLabel(it, MoodEmojiSets.CLASSIC, MoodScoreWords.DEFAULT) }
        )
        val words = MoodScoreWords(listOf("Rough", "Low", "Meh", "Fine", "Top"))
        assertEquals(
            listOf("🌖 Fine", "🌗 Meh", "🌘 Low"),
            CheckInRouting.MOODS.map { CheckInRouting.buttonLabel(it, MoodEmojiSets.byId("moon"), words) }
        )
        // What the check-in writes keeps the app's own labels.
        assertEquals("Bad", CheckInRouting.entryLabel(2))
    }

    @Test
    fun `a check-in fixed to a face beyond the buttons is titled with its own`() {
        val faces = MoodEmojiSets.CLASSIC
        val words = MoodScoreWords.DEFAULT
        assertEquals("${faces.forScore(1)} Awful", CheckInRouting.scoreLabel(1, faces, words))
        assertEquals("${faces.forScore(5)} Great", CheckInRouting.scoreLabel(5, faces, words))
        assertEquals(
            CheckInRouting.MOODS.map { CheckInRouting.buttonLabel(it, faces, words) },
            listOf(4, 3, 2).map { CheckInRouting.scoreLabel(it, faces, words) }
        )
    }

    @Test
    fun `each step says what was saved, the energy once it is in`() {
        assertEquals("🙂 Good — saved", CheckInRouting.savedTitle("🙂 Good", null))
        assertEquals("🙂 Good · High energy — saved", CheckInRouting.savedTitle("🙂 Good", MoodEnergy.HIGH))
        assertEquals("😞 Hard · Low energy — saved", CheckInRouting.savedTitle("😞 Hard", MoodEnergy.LOW))
        assertEquals("😐 Okay · Medium energy — saved", CheckInRouting.savedTitle("😐 Okay", MoodEnergy.MEDIUM))
    }
}
