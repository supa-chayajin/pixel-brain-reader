package cloud.wafflecommons.pixelbrainreader.data.mood

import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard.CheckIn
import cloud.wafflecommons.pixelbrainreader.data.mood.WatchMoodCard.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class WatchMoodCardTest {

    private val nine = LocalDateTime.of(2026, 12, 12, 9, 0)
    private val offered = listOf("Sport", "Work", "Family")

    private fun t(text: String) = LocalTime.parse(text)

    // --- the card's hours ------------------------------------------------------------------------

    @Test
    fun `the card shows from the morning time up to the evening time`() {
        assertFalse(WatchMoodCard.inHours(t("07:59"), t("08:00"), t("22:00")))
        assertTrue(WatchMoodCard.inHours(t("08:00"), t("08:00"), t("22:00")))
        assertTrue(WatchMoodCard.inHours(t("21:59"), t("08:00"), t("22:00")))
        assertFalse(WatchMoodCard.inHours(t("22:00"), t("08:00"), t("22:00")))
    }

    @Test
    fun `an evening time before the morning time spans midnight`() {
        assertTrue(WatchMoodCard.inHours(t("23:30"), t("20:00"), t("02:00")))
        assertTrue(WatchMoodCard.inHours(t("01:00"), t("20:00"), t("02:00")))
        assertFalse(WatchMoodCard.inHours(t("12:00"), t("20:00"), t("02:00")))
    }

    @Test
    fun `the same time for both means never`() {
        assertFalse(WatchMoodCard.inHours(t("08:00"), t("08:00"), t("08:00")))
        assertFalse(WatchMoodCard.inHours(t("15:00"), t("08:00"), t("08:00")))
    }

    // --- the tags offered ------------------------------------------------------------------------

    @Test
    fun `the most used tags come first, at most six, ties A to Z`() {
        val tags = listOf("walk", "Work", "sport", "family", "music", "rain", "tea", "beach")
        val uses = mapOf("Work" to 9, "sport" to 4, "family" to 4, "tea" to 1)
        assertEquals(listOf("Work", "family", "sport", "tea", "beach", "music"), WatchMoodCard.topTags(tags, uses))
    }

    @Test
    fun `no tags offers nothing`() {
        assertEquals(emptyList<String>(), WatchMoodCard.topTags(emptyList(), emptyMap()))
    }

    // --- a face, then the tags -------------------------------------------------------------------

    @Test
    fun `a face opens the tags step`() {
        val step = WatchMoodCard.onFace(State.Faces(1), cardId = 1, score = 4, at = nine, offered = offered, nextId = 2)
        assertEquals(State.Tags(2, 4, nine, offered, emptyList()), step?.next)
        assertNull(step?.checkIn)
    }

    @Test
    fun `with no tag to offer, a face is logged at once`() {
        val step = WatchMoodCard.onFace(State.Faces(1), cardId = 1, score = 3, at = nine, offered = emptyList(), nextId = 2)
        assertEquals(State.Faces(2), step?.next)
        assertEquals(CheckIn(3, nine, emptyList()), step?.checkIn)
    }

    @Test
    fun `a face from a card no longer shown does nothing`() {
        assertNull(WatchMoodCard.onFace(State.Faces(5), cardId = 4, score = 4, at = nine, offered = offered, nextId = 6))
        val tags = State.Tags(5, 3, nine, offered, emptyList())
        assertNull(WatchMoodCard.onFace(tags, cardId = 5, score = 4, at = nine, offered = offered, nextId = 6))
    }

    @Test
    fun `a score outside the faces does nothing`() {
        assertNull(WatchMoodCard.onFace(State.Faces(1), cardId = 1, score = 0, at = nine, offered = offered, nextId = 2))
        assertNull(WatchMoodCard.onFace(State.Faces(1), cardId = 1, score = 6, at = nine, offered = offered, nextId = 2))
    }

    @Test
    fun `each tag tap adds it, in the offered order`() {
        var state: State = State.Tags(2, 4, nine, offered, emptyList())
        state = WatchMoodCard.onTag(state, cardId = 2, tag = "Family", on = true, nextId = 3)!!.next
        state = WatchMoodCard.onTag(state, cardId = 3, tag = "Sport", on = true, nextId = 4)!!.next
        assertEquals(State.Tags(4, 4, nine, offered, listOf("Sport", "Family")), state)
    }

    @Test
    fun `a picked tag tapped again comes off`() {
        val state = State.Tags(2, 4, nine, offered, listOf("Sport", "Work"))
        val step = WatchMoodCard.onTag(state, cardId = 2, tag = "Sport", on = false, nextId = 3)
        assertEquals(listOf("Work"), (step!!.next as State.Tags).picked)
    }

    @Test
    fun `a repeated tap from the same card changes nothing more`() {
        val state = State.Tags(2, 4, nine, offered, listOf("Sport"))
        assertNull(WatchMoodCard.onTag(state, cardId = 2, tag = "Sport", on = true, nextId = 3))
    }

    @Test
    fun `a tag from an older card or one not offered does nothing`() {
        val state = State.Tags(3, 4, nine, offered, emptyList())
        assertNull(WatchMoodCard.onTag(state, cardId = 2, tag = "Sport", on = true, nextId = 4))
        assertNull(WatchMoodCard.onTag(state, cardId = 3, tag = "Rain", on = true, nextId = 4))
        assertNull(WatchMoodCard.onTag(State.Faces(3), cardId = 3, tag = "Sport", on = true, nextId = 4))
    }

    // --- Save, Skip, and a face left alone -------------------------------------------------------

    @Test
    fun `Save logs the face with its tags at the face's time, then the faces again`() {
        val state = State.Tags(4, 4, nine, offered, listOf("Sport"))
        val step = WatchMoodCard.onSave(state, cardId = 4, nextId = 5)
        assertEquals(State.Faces(5), step?.next)
        assertEquals(CheckIn(4, nine, listOf("Sport")), step?.checkIn)
    }

    @Test
    fun `Skip logs the face alone`() {
        val state = State.Tags(4, 2, nine, offered, listOf("Sport"))
        assertEquals(CheckIn(2, nine, emptyList()), WatchMoodCard.onSkip(state, cardId = 4, nextId = 5)?.checkIn)
    }

    @Test
    fun `a second Save from the same card logs nothing`() {
        val saved = WatchMoodCard.onSave(State.Tags(4, 4, nine, offered, emptyList()), cardId = 4, nextId = 5)!!.next
        assertNull(WatchMoodCard.onSave(saved, cardId = 4, nextId = 6))
        assertNull(WatchMoodCard.onSkip(saved, cardId = 4, nextId = 6))
    }

    @Test
    fun `a face left alone is logged with the tags picked so far`() {
        val state = State.Tags(4, 5, nine, offered, listOf("Work"))
        val step = WatchMoodCard.settle(state, nextId = 5)
        assertEquals(CheckIn(5, nine, listOf("Work")), step?.checkIn)
        assertEquals(State.Faces(5), step?.next)
        assertNull(WatchMoodCard.settle(State.Faces(5), nextId = 6))
    }

    @Test
    fun `the tags step times out after ten minutes`() {
        val state = State.Tags(4, 5, nine, offered, emptyList())
        assertFalse(WatchMoodCard.timedOut(state, nine.plusMinutes(9)))
        assertTrue(WatchMoodCard.timedOut(state, nine.plusMinutes(10)))
        assertFalse(WatchMoodCard.timedOut(State.Faces(4), nine.plusHours(3)))
    }

    @Test
    fun `a clock set back since the face counts as waited enough`() {
        val state = State.Tags(4, 5, nine, offered, emptyList())
        assertTrue(WatchMoodCard.timedOut(state, nine.minusMinutes(50)))
        assertNull(WatchMoodCard.minutesLeft(state, nine.minusMinutes(50)))
    }

    @Test
    fun `a timeout early by the clock waits the whole minutes left`() {
        val state = State.Tags(4, 5, nine, offered, emptyList())
        assertEquals(10L, WatchMoodCard.minutesLeft(state, nine))
        assertEquals(3L, WatchMoodCard.minutesLeft(state, nine.plusMinutes(7).plusSeconds(30)))
        assertEquals(1L, WatchMoodCard.minutesLeft(state, nine.plusMinutes(9).plusSeconds(59)))
        assertNull(WatchMoodCard.minutesLeft(state, nine.plusMinutes(10)))
        assertNull(WatchMoodCard.minutesLeft(State.Faces(4), nine))
    }

    @Test
    fun `a swipe puts the card away, a face waiting logged`() {
        val day = nine.toLocalDate()
        assertEquals(WatchMoodCard.Step(State.Away(5, day)), WatchMoodCard.dismiss(State.Faces(4), nextId = 5, day = day))
        val tags = State.Tags(4, 2, nine, offered, listOf("Sport"))
        assertEquals(
            WatchMoodCard.Step(State.Away(5, day), CheckIn(2, nine, listOf("Sport"))),
            WatchMoodCard.dismiss(tags, nextId = 5, day = day)
        )
        assertNull(WatchMoodCard.dismiss(State.Away(5, day), nextId = 6, day = day))
    }

    @Test
    fun `a card swiped away stays away that day only, and takes no tap`() {
        val day = nine.toLocalDate()
        val away = State.Away(5, day)
        assertTrue(WatchMoodCard.staysAway(away, day))
        assertFalse(WatchMoodCard.staysAway(away, day.plusDays(1)))
        assertFalse(WatchMoodCard.staysAway(State.Faces(5), day))
        assertNull(WatchMoodCard.onFace(away, 5, 3, nine, offered, nextId = 6))
        assertNull(WatchMoodCard.settle(away, nextId = 6))
        assertFalse(WatchMoodCard.timedOut(away, nine.plusHours(1)))
    }

    @Test
    fun `a card swiped away survives its round trip, an unreadable one is a fresh faces card`() {
        val away = State.Away(9, nine.toLocalDate())
        assertEquals(away, WatchMoodCard.decode(WatchMoodCard.encode(away)))
        assertEquals(State.Faces(9), WatchMoodCard.decode("A\u001F9\u001Fnot-a-day"))
    }

    // --- the kept state --------------------------------------------------------------------------

    @Test
    fun `the state survives its round trip, tags with spaces and punctuation included`() {
        val faces = State.Faces(17)
        val tags = State.Tags(18, 3, nine, listOf("Long walk", "Café, terrasse", "a|b"), listOf("a|b"))
        assertEquals(faces, WatchMoodCard.decode(WatchMoodCard.encode(faces)))
        assertEquals(tags, WatchMoodCard.decode(WatchMoodCard.encode(tags)))
    }

    @Test
    fun `a tags step with nothing offered survives its round trip`() {
        val tags = State.Tags(3, 1, nine, emptyList(), emptyList())
        assertEquals(tags, WatchMoodCard.decode(WatchMoodCard.encode(tags)))
    }

    @Test
    fun `an unreadable state is a fresh faces card`() {
        assertEquals(State.Faces(0), WatchMoodCard.decode(null))
        assertEquals(State.Faces(0), WatchMoodCard.decode("garbage"))
        assertEquals(State.Faces(7), WatchMoodCard.decode("T\u001F7\u001F9\u001Fnot a time\u001F\u001F"))
    }
}
