package cloud.wafflecommons.pixelbrainreader.data.wrapped

import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionRecord
import cloud.wafflecommons.pixelbrainreader.data.health.HealthInsights
import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.model.HabitLogEntry
import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.remote.FileHistory
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.ui.wrapped.WrappedLines
import cloud.wafflecommons.pixelbrainreader.ui.wrapped.WrappedVisibility
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class WrappedTest {

    private val zone = ZoneOffset.UTC
    private val from = LocalDate.of(2026, 1, 1)
    private val today = LocalDate.of(2026, 11, 15)

    private fun at(date: LocalDate): Long = date.atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000

    private fun facts(
        history: FileHistory = FileHistory(),
        hiddenWork: (String) -> Boolean = { false },
        tags: Map<String, List<String>> = emptyMap(),
        moods: Map<LocalDate, Double> = emptyMap(),
        checkIns: List<MoodEntry> = emptyList(),
        habits: List<HabitConfig> = emptyList(),
        logs: Map<String, List<HabitLogEntry>> = emptyMap(),
        health: List<HealthInsights.Day> = emptyList(),
        games: List<GameSessionRecord> = emptyList(),
        level: Int = 0,
        xp: Int = 0
    ) = Wrapped.Facts(from, today, history, zone, hiddenWork, tags, moods, checkIns, habits, logs, null, health, games, level, xp, "")

    /** A check-in as the screens read it: a face, with the Mood Meter's energy and pick as written. */
    private fun checkIn(score: Int, energy: String? = null, quadrant: String? = null) =
        MoodEntry(time = "12:00", score = score, label = "", activities = emptyList(), energy = energy, quadrant = quadrant)

    private val history = FileHistory(
        firstSeen = mapOf(
            "20_Projects/App/Idea.md" to at(LocalDate.of(2026, 3, 1)),
            "20_Projects/App/Plan.md" to at(LocalDate.of(2026, 4, 1)),
            "30_Areas/Health.md" to at(LocalDate.of(2025, 6, 1)),
            "30_Areas/Old.md" to at(LocalDate.of(2024, 6, 1)),
            "README.md" to at(LocalDate.of(2026, 2, 1)),
            "10_Journal/2026-03-02.md" to at(LocalDate.of(2026, 3, 2)),
            "99_Private/Journal.md.enc" to at(LocalDate.of(2026, 3, 2)),
            "40_Work/Client.md" to at(LocalDate.of(2026, 5, 1))
        ),
        lastChanged = mapOf(
            "30_Areas/Health.md" to at(LocalDate.of(2026, 9, 1)),
            "30_Areas/Old.md" to at(LocalDate.of(2025, 1, 1))
        )
    )

    @Test
    fun `the notes are those created or changed this year, daily and private ones aside`() {
        assertEquals(
            listOf("20_Projects/App/Idea.md", "20_Projects/App/Plan.md", "30_Areas/Health.md", "40_Work/Client.md", "README.md"),
            Wrapped.countedNotes(history, from, today, zone)
        )
    }

    @Test
    fun `created and edited are told apart, the folders ranked`() {
        val notes = Wrapped.notes(facts(history = history))
        assertEquals(4, notes.created)
        assertEquals(1, notes.edited)
        assertEquals(
            listOf(Wrapped.Count("20_Projects", 2), Wrapped.Count("30_Areas", 1), Wrapped.Count("40_Work", 1)),
            notes.topFolders
        )
    }

    @Test
    fun `work notes are counted, never named, while work is hidden`() {
        val notes = Wrapped.notes(facts(history = history, hiddenWork = { it.startsWith("40_Work/") }))
        assertEquals(1, notes.workNotes)
        assertTrue(notes.topFolders.none { it.name == "40_Work" })
        assertEquals(3, notes.created)
    }

    @Test
    fun `tags count once a note, work ones aside while hidden`() {
        val tags = mapOf(
            "20_Projects/App/Idea.md" to listOf("#Idea", "app", "idea"),
            "20_Projects/App/Plan.md" to listOf("app"),
            "40_Work/Client.md" to listOf("client-name")
        )
        val card = Wrapped.tags(facts(history = history, hiddenWork = { it.startsWith("40_Work/") }, tags = tags))!!
        assertEquals(listOf(Wrapped.Count("app", 2), Wrapped.Count("idea", 1)), card.top)
    }

    @Test
    fun `the mood's best month needs enough days`() {
        val moods = (1..5).associate { LocalDate.of(2026, 3, it) to 4.0 } +
            (1..2).associate { LocalDate.of(2026, 4, it) to 5.0 } +
            (1..6).associate { LocalDate.of(2026, 5, it) to 3.0 }
        val card = Wrapped.mood(moods)!!
        assertEquals(13, card.days)
        assertEquals(YearMonth.of(2026, 3), card.bestMonth)
        assertEquals(4.0, card.bestMonthAverage!!, 1e-9)
        assertNull(Wrapped.mood(emptyMap()))
    }

    @Test
    fun `the Mood Meter card is left out while no check-in has a quadrant`() {
        assertNull(Wrapped.moodQuadrants(emptyList()))
        // No energy (every check-in before 14.0), or in between without a pick: no quadrant.
        val unplaced = listOf(checkIn(5), checkIn(1), checkIn(3, energy = "medium"), checkIn(4, energy = "medium"))
        assertNull(Wrapped.moodQuadrants(unplaced))
        val cards = Wrapped.cards(facts(moods = mapOf(LocalDate.of(2026, 3, 1) to 3.25), checkIns = unplaced))
        assertTrue(cards.any { it is Wrapped.Card.Mood })
        assertTrue(cards.none { it is Wrapped.Card.MoodQuadrants })
    }

    @Test
    fun `the Mood Meter card counts the quadrants most first, a check-in without one in the total only`() {
        val card = Wrapped.moodQuadrants(
            listOf(
                checkIn(4, energy = "low"), // calm
                checkIn(5, energy = "low"), // calm
                checkIn(5, energy = "high"), // charged
                checkIn(3, energy = "high", quadrant = "tense"), // picked between charged and tense
                checkIn(3), // no energy: no quadrant
                checkIn(2, energy = "medium") // in between, nothing picked: no quadrant
            )
        )!!
        assertEquals(MoodQuadrant.CALM, card.top)
        assertEquals(
            listOf(
                Wrapped.QuadrantShare(MoodQuadrant.CALM, 2, 50),
                Wrapped.QuadrantShare(MoodQuadrant.CHARGED, 1, 25),
                Wrapped.QuadrantShare(MoodQuadrant.TENSE, 1, 25)
            ),
            card.shares
        )
        assertEquals(4, card.placed)
        assertEquals(6, card.checkIns)
    }

    @Test
    fun `a tie lists the card with the first quadrant in the Meter's order, and its headline names both`() {
        val card = Wrapped.moodQuadrants(
            listOf(
                checkIn(1, energy = "low"), // drained
                checkIn(2, energy = "low"), // drained
                checkIn(2, energy = "high"), // tense
                checkIn(1, energy = "high") // tense
            )
        )!!
        assertEquals(MoodQuadrant.TENSE, card.top)
        assertEquals(listOf(MoodQuadrant.TENSE, MoodQuadrant.DRAINED), card.shares.map { it.quadrant })
        assertEquals(listOf(50, 50), card.shares.map { it.percent })
        // No "Mostly" without a lead (the review): a tie of two names both.
        assertEquals(listOf(MoodQuadrant.TENSE, MoodQuadrant.DRAINED), card.leaders)
        assertEquals("Tense and Drained", WrappedLines.moodMeterHeadline(card))
    }

    @Test
    fun `the headline says Mostly only for a quadrant that leads, and an even mix for a wider tie`() {
        val lead = Wrapped.moodQuadrants(listOf(checkIn(5, energy = "low"), checkIn(4, energy = "low"), checkIn(1, energy = "high")))!!
        assertEquals(listOf(MoodQuadrant.CALM), lead.leaders)
        assertEquals("Mostly Calm", WrappedLines.moodMeterHeadline(lead))

        val three = Wrapped.moodQuadrants(listOf(checkIn(5, energy = "high"), checkIn(5, energy = "low"), checkIn(1, energy = "high")))!!
        assertEquals(listOf(MoodQuadrant.CHARGED, MoodQuadrant.CALM, MoodQuadrant.TENSE), three.leaders)
        assertEquals("An even mix", WrappedLines.moodMeterHeadline(three))
    }

    @Test
    fun `shares are whole percents rounded down, so none reads as more than it is`() {
        val card = Wrapped.moodQuadrants(List(199) { checkIn(5, energy = "low") } + checkIn(1, energy = "high"))!!
        val calm = card.shares.single { it.quadrant == MoodQuadrant.CALM }
        val tense = card.shares.single { it.quadrant == MoodQuadrant.TENSE }
        // 99.5 %: never 100 while a check-in is elsewhere.
        assertEquals(199, calm.count)
        assertEquals(99, calm.percent)
        assertFalse(calm.belowOnePercent)
        // 0.5 %: under 1 %, never shown as none.
        assertEquals(1, tense.count)
        assertEquals(0, tense.percent)
        assertTrue(tense.belowOnePercent)
        assertEquals(200, card.placed)
        assertEquals(33, Wrapped.percentDown(1, 3))
        assertEquals(66, Wrapped.percentDown(2, 3))
        assertEquals(100, Wrapped.percentDown(3, 3))
        assertEquals(0, Wrapped.percentDown(0, 7))
        assertEquals(0, Wrapped.percentDown(4, 0))
    }

    @Test
    fun `the Mood Meter card comes right after the mood card`() {
        val checkIns = listOf(checkIn(4, energy = "low"), checkIn(2, energy = "high"), checkIn(3))
        val cards = Wrapped.cards(facts(moods = mapOf(LocalDate.of(2026, 11, 1) to 3.0), checkIns = checkIns))
        assertEquals(
            listOf(
                Wrapped.Card.Opening(2026, from, today),
                Wrapped.Card.Mood(3.0, 1, null, null),
                Wrapped.Card.MoodQuadrants(
                    top = MoodQuadrant.CALM,
                    shares = listOf(Wrapped.QuadrantShare(MoodQuadrant.CALM, 1, 50), Wrapped.QuadrantShare(MoodQuadrant.TENSE, 1, 50)),
                    placed = 2,
                    checkIns = 3
                ),
                Wrapped.Card.Closing
            ),
            cards
        )
    }

    @Test
    fun `screen-share safe leaves the Mood Meter card out, as it does the mood card`() {
        val cards = Wrapped.cards(facts(moods = mapOf(LocalDate.of(2026, 11, 1) to 4.0), checkIns = listOf(checkIn(5, energy = "high"))))
        assertTrue(cards.any { it is Wrapped.Card.MoodQuadrants })
        assertEquals(listOf(Wrapped.Card.Opening(2026, from, today), Wrapped.Card.Closing), WrappedVisibility.shown(cards, hideHealth = true))
        assertEquals(cards, WrappedVisibility.shown(cards, hideHealth = false))
    }

    @Test
    fun `the places card counts each city once a day, the most days first, named as first written`() {
        val card = Wrapped.places(
            mapOf(
                LocalDate.of(2026, 3, 2) to listOf("Rouen · Rive Gauche", "Rouen · Saint-Sever"),
                LocalDate.of(2026, 3, 1) to listOf("Rouen", "Paris · Le Marais"),
                LocalDate.of(2026, 3, 3) to listOf("rouen  · Rive Droite", "Lyon"),
                LocalDate.of(2026, 3, 4) to listOf("Paris"),
                LocalDate.of(2026, 3, 5) to emptyList()
            )
        )

        // Four days with a place; Rouen three times (once a day), Paris twice, Lyon once.
        assertEquals(
            Wrapped.Card.Places(days = 4, cities = 3, top = listOf(Wrapped.Count("Rouen", 3), Wrapped.Count("Paris", 2), Wrapped.Count("Lyon", 1))),
            card
        )
        assertEquals(null, Wrapped.places(emptyMap()))
        assertEquals(null, Wrapped.places(mapOf(LocalDate.of(2026, 3, 1) to emptyList())))
    }

    @Test
    fun `the places card sits after sleep and steps, counts only the year so far and is left out without a place`() {
        val inYear = facts(health = listOf(HealthInsights.Day(LocalDate.of(2026, 6, 1), sleepMinutes = 420.0)))
            .copy(placesByDay = mapOf(LocalDate.of(2026, 5, 1) to listOf("Lyon"), LocalDate.of(2025, 12, 31) to listOf("Nantes")))
        val cards = Wrapped.cards(inYear)
        val places = cards.filterIsInstance<Wrapped.Card.Places>().single()

        assertEquals(Wrapped.Card.Places(days = 1, cities = 1, top = listOf(Wrapped.Count("Lyon", 1))), places)
        assertEquals(cards.indexOfFirst { it is Wrapped.Card.Body } + 1, cards.indexOf(places))
        assertTrue(Wrapped.cards(facts()).none { it is Wrapped.Card.Places })
    }

    private fun log(habit: String, date: LocalDate, status: HabitStatus = HabitStatus.COMPLETED) =
        HabitLogEntry(habit, date.toString(), 1.0, status, 0L)

    @Test
    fun `a run carries over the days a habit isn't planned`() {
        val habit = HabitConfig(id = "run", title = "Run", frequency = listOf("MON", "WED", "FRI"))
        // 2026-11-02 is a Monday.
        val logs = listOf(2, 4, 6, 9).map { log("run", LocalDate.of(2026, 11, it)) }
        assertEquals(4, Wrapped.longestStreak(habit, logs, from, today, null))
    }

    @Test
    fun `a planned day missed ends the run, a protected skip carries it`() {
        val habit = HabitConfig(id = "read", title = "Read")
        val days = listOf(1, 2, 3, 5, 6).map { log("read", LocalDate.of(2026, 10, it)) } +
            log("read", LocalDate.of(2026, 10, 7), HabitStatus.PROTECTED) +
            log("read", LocalDate.of(2026, 10, 8))
        assertEquals(3, Wrapped.longestStreak(habit, days, from, today, null))
        val protectedRun = listOf(5, 6).map { log("read", LocalDate.of(2026, 10, it)) } +
            log("read", LocalDate.of(2026, 10, 7), HabitStatus.PROTECTED) +
            listOf(8, 9).map { log("read", LocalDate.of(2026, 10, it)) }
        assertEquals(4, Wrapped.longestStreak(habit, protectedRun, from, today, null))
    }

    @Test
    fun `today isn't over, so not done yet keeps the run`() {
        val habit = HabitConfig(id = "walk", title = "Walk")
        val logs = (12..14).map { log("walk", LocalDate.of(2026, 11, it)) }
        assertEquals(3, Wrapped.longestStreak(habit, logs, from, today, null))
    }

    @Test
    fun `the habits card counts this year's check-ins only`() {
        val habit = HabitConfig(id = "walk", title = "Walk")
        val logs = mapOf("walk" to listOf(log("walk", LocalDate.of(2025, 12, 31))) + (1..3).map { log("walk", LocalDate.of(2026, 2, it)) })
        val card = Wrapped.habits(facts(habits = listOf(habit), logs = logs))!!
        assertEquals(3, card.checkIns)
        assertEquals(1, card.habitsKept)
        assertEquals(Wrapped.Count("Walk", 3), card.bestStreak)
        assertNull(Wrapped.habits(facts(habits = listOf(habit))))
    }

    @Test
    fun `sleep and steps average the measured days only`() {
        val days = listOf(
            HealthInsights.Day(LocalDate.of(2026, 6, 1), sleepMinutes = 420.0, steps = 10_000.0),
            HealthInsights.Day(LocalDate.of(2026, 6, 2), sleepMinutes = 480.0),
            HealthInsights.Day(LocalDate.of(2026, 6, 3), steps = 20_000.0),
            HealthInsights.Day(LocalDate.of(2026, 6, 4))
        )
        val card = Wrapped.body(days)!!
        assertEquals(450.0, card.sleepMinutes!!, 1e-9)
        assertEquals(2, card.nights)
        assertEquals(15_000.0, card.steps!!, 1e-9)
        assertEquals(LocalDate.of(2026, 6, 3) to 20_000, card.bestSteps)
        assertNull(Wrapped.body(listOf(HealthInsights.Day(LocalDate.of(2026, 6, 4)))))
    }

    @Test
    fun `games add up, the most played named from its page`() {
        val sessions = listOf(
            GameSessionRecord("1", "2026-03-01", minutes = 90, source = GameSessionRecord.SOURCE_MANUAL, page = "50_Games/Moss Lantern.md"),
            GameSessionRecord("2", "2026-03-02", minutes = 60, source = GameSessionRecord.SOURCE_MANUAL, page = "50_Games/Moss Lantern.md"),
            GameSessionRecord("3", "2026-03-03", minutes = 120, source = GameSessionRecord.SOURCE_MANUAL, page = "50_Games/Tetris.md"),
            GameSessionRecord("4", "2026-03-04", minutes = 200, source = GameSessionRecord.SOURCE_PSN, titleId = "CUSA0000")
        )
        val card = Wrapped.games(sessions)!!
        assertEquals(470, card.minutes)
        assertEquals(4, card.sessions)
        assertEquals(Wrapped.Count("Moss Lantern", 150), card.top)
    }

    @Test
    fun `a card without data is left out, the opening first and the closing last`() {
        val cards = Wrapped.cards(facts())
        assertEquals(listOf(Wrapped.Card.Opening(2026, from, today), Wrapped.Card.Closing), cards)
        assertEquals(319, (cards.first() as Wrapped.Card.Opening).days)
        val withXp = Wrapped.cards(facts(level = 12, xp = 3_415))
        assertTrue(withXp.any { it is Wrapped.Card.Xp })
    }
}
