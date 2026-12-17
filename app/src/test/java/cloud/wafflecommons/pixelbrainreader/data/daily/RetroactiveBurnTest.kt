package cloud.wafflecommons.pixelbrainreader.data.daily

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class RetroactiveBurnTest {

    private val today = LocalDate.of(2026, 12, 15)

    private fun burn(
        boards: List<LocalDate>,
        journal: Set<LocalDate> = emptySet(),
        elsewhere: Set<LocalDate> = emptySet(),
        asked: MutableList<LocalDate> = mutableListOf()
    ): List<LocalDate> = RetroactiveBurn.daysToBurn(
        boards = boards,
        today = today,
        inJournal = { it in journal },
        existsElsewhere = { asked += it; it in elsewhere }
    )

    @Test
    fun `today is burned whether or not its note exists`() {
        assertEquals(listOf(today), burn(listOf(today)))
        assertEquals(listOf(today), burn(listOf(today), journal = setOf(today)))
    }

    @Test
    fun `a day without a board is never burned`() {
        assertEquals(emptyList<LocalDate>(), burn(emptyList()))
    }

    @Test
    fun `a missing day of the last week is caught up`() {
        val yesterday = today.minusDays(1)
        val weekAgo = today.minusDays(RetroactiveBurn.WINDOW_DAYS)
        assertEquals(listOf(weekAgo, yesterday), burn(listOf(yesterday, weekAgo)))
    }

    @Test
    fun `a missing day found elsewhere in the vault is left alone`() {
        val yesterday = today.minusDays(1)
        assertEquals(emptyList<LocalDate>(), burn(listOf(yesterday), elsewhere = setOf(yesterday)))
    }

    @Test
    fun `a day older than the window is never burned, and the vault isn't searched for it`() {
        val old = today.minusDays(RetroactiveBurn.WINDOW_DAYS + 1)
        val asked = mutableListOf<LocalDate>()
        assertEquals(emptyList<LocalDate>(), burn(listOf(old), asked = asked))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `an earlier day whose note is in the journal is left alone`() {
        val yesterday = today.minusDays(1)
        val asked = mutableListOf<LocalDate>()
        assertEquals(emptyList<LocalDate>(), burn(listOf(yesterday), journal = setOf(yesterday), asked = asked))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a later day is burned only while its note is missing`() {
        val tomorrow = today.plusDays(1)
        assertEquals(listOf(tomorrow), burn(listOf(tomorrow)))
        assertEquals(emptyList<LocalDate>(), burn(listOf(tomorrow), journal = setOf(tomorrow)))
    }

    @Test
    fun `the night of 15 December 2026 writes no archived day back`() {
        // Room held every board since 18 October; the owner had archived October's notes that morning.
        val boards = generateSequence(LocalDate.of(2026, 10, 18)) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.toList()
        val archived = boards.filter { it.monthValue == 10 }.toSet()
        val inJournal = boards.filter { it.monthValue == 12 || it.monthValue == 11 }.toSet()
        assertEquals(listOf(today), burn(boards, journal = inJournal, elsewhere = archived))
    }

    @Test
    fun `the days come out once, oldest first`() {
        val yesterday = today.minusDays(1)
        assertEquals(listOf(yesterday, today), burn(listOf(today, yesterday, today)))
    }

    @Test
    fun `a daily note's name`() {
        assertEquals("2026-10-18.md", RetroactiveBurn.noteName(LocalDate.of(2026, 10, 18)))
        assertTrue(RetroactiveBurn.isNoteName("2026-10-18.md"))
        assertFalse(RetroactiveBurn.isNoteName("2026-W50.md"))
        assertFalse(RetroactiveBurn.isNoteName("2026-13-40.md"))
        assertFalse(RetroactiveBurn.isNoteName("2026-10-18.md.enc"))
        assertFalse(RetroactiveBurn.isNoteName("Note 2026-10-18.md"))
    }

    @Test
    fun `a daily note found elsewhere is the owner's, never a desktop worklog or mirror`() {
        assertTrue(RetroactiveBurn.countsAsNote("90_Archives/Journal/2026-10-18.md"))
        assertTrue(RetroactiveBurn.countsAsNote("2026-10-18.md"))
        // 14.1 review: a day with only a worklog is still caught up.
        assertFalse(RetroactiveBurn.countsAsNote("20_Projects/21_App/Worklog/2026-10-18.md"))
        assertFalse(RetroactiveBurn.countsAsNote("20_Projects/21_App/Repo/docs/2026-10-18.md"))
        assertFalse(RetroactiveBurn.countsAsNote("20_Projects/21_App/Claude/Memory/2026-10-18.md"))
        assertFalse(RetroactiveBurn.countsAsNote("90_Archives/Journal/2026-10-18 notes.md"))
    }
}
