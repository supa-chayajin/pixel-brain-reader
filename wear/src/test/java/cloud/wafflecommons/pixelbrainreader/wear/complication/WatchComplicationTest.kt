package cloud.wafflecommons.pixelbrainreader.wear.complication

import cloud.wafflecommons.pixelbrainreader.bridge.WatchCheckIn
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchGame
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMeeting
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModes
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoodToday
import cloud.wafflecommons.pixelbrainreader.bridge.WatchQuadrant
import cloud.wafflecommons.pixelbrainreader.bridge.WatchSessions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTask
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import cloud.wafflecommons.pixelbrainreader.bridge.WatchVitals
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWork
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class WatchComplicationTest {

    private val zone: ZoneId = ZoneId.of("Europe/Paris")

    private fun at(local: String): Instant = LocalDateTime.parse(local).atZone(zone).toInstant()

    private val morning = at("2026-12-12T09:30")
    private val midnight = at("2026-12-13T00:00")

    private val words = listOf("Awful", "Bad", "Okay", "Good", "Great")

    private fun today(last: WatchCheckIn?) = WatchMood(
        words = words,
        meter = listOf(WatchQuadrant("calm", "Calm"), WatchQuadrant("charged", "Charged")),
        today = WatchMoodToday(count = if (last == null) 0 else 1, last = last)
    )

    private val meetings = listOf(
        WatchMeeting(at("2026-12-12T10:00").toEpochMilli(), "Standup"),
        WatchMeeting(at("2026-12-12T14:00").toEpochMilli(), "Weekly sync")
    )

    private val state = WatchState(
        publishedAt = morning.toEpochMilli(),
        day = "2026-12-12",
        tasks = WatchTasks(open = 4, done = 3, items = listOf(WatchTask("t1", "Call the plumber"))),
        habits = WatchHabits(done = 2, total = 5),
        mood = today(WatchCheckIn(time = "09:10", score = 4, face = "🙂", quadrant = "calm")),
        work = WatchWork(meetings = meetings),
        vitals = WatchVitals(sleepMinutes = 432)
    )

    @Test
    fun `the mood shows today's last check-in, its time as the title`() {
        val shown = WatchComplication.MOOD.at(state, morning, zone)

        assertEquals(
            Shown(text = "🙂", title = "09:10", longText = "🙂 09:10 · Calm", description = "Last check-in at 09:10: Good, Calm"),
            shown
        )
    }

    @Test
    fun `a check-in written without its face takes the device's face for its score`() {
        val faces = listOf("😖", "😟", "😶", "😊", "😁")
        val withFaces = state.copy(mood = today(WatchCheckIn(time = "09:10", score = 2)).copy(faces = faces))

        val shown = WatchComplication.MOOD.at(withFaces, morning, zone)

        assertEquals("😟", shown?.text)
        assertEquals("Last check-in at 09:10: Bad", shown?.description)
    }

    @Test
    fun `before the day's first check-in a plus invites one, but never on a read-only phone`() {
        val noCheckIn = state.copy(mood = today(last = null))

        assertEquals(WatchComplication.FIRST_CHECK_IN, WatchComplication.MOOD.at(noCheckIn, morning, zone))
        assertNull(WatchComplication.MOOD.at(noCheckIn.copy(readOnly = true), morning, zone))
        // A check-in already made still shows on a read-only phone.
        assertEquals("🙂", WatchComplication.MOOD.at(state.copy(readOnly = true), morning, zone)?.text)
    }

    @Test
    fun `the mood shows nothing without a state, from another day, or under screen-share safe`() {
        assertNull(WatchComplication.MOOD.at(null, morning, zone))
        assertNull(WatchComplication.MOOD.at(state.copy(day = "2026-12-11"), morning, zone))
        assertNull(WatchComplication.MOOD.at(state.copy(mood = state.mood.copy(today = null)), morning, zone))
    }

    @Test
    fun `tasks show done of all, and TalkBack how many are left`() {
        val shown = WatchComplication.TASKS.at(state, morning, zone)

        assertEquals(
            Shown("3/7", "Tasks", "4 tasks left, 3 of 7 done", "4 tasks left, 3 of 7 done", Progress(3, 7)),
            shown
        )
        fun description(open: Int, done: Int) =
            WatchComplication.TASKS.at(state.copy(tasks = WatchTasks(open = open, done = done)), morning, zone)?.description
        assertEquals("1 task left, 6 of 7 done", description(1, 6))
        assertEquals("All 7 tasks done", description(0, 7))
        assertEquals("Today's task is done", description(0, 1))
        assertEquals("No tasks today", description(0, 0))
    }

    @Test
    fun `no task today is an empty ring, never a ring of nothing`() {
        val shown = WatchComplication.TASKS.at(state.copy(tasks = WatchTasks()), morning, zone)

        assertEquals("0/0", shown?.text)
        assertEquals(Progress(0, 1), shown?.progress)
    }

    @Test
    fun `habits show done of all`() {
        val shown = WatchComplication.HABITS.at(state, morning, zone)

        assertEquals(Shown("2/5", "Habits", "2 of 5 habits done", "2 of 5 habits done", Progress(2, 5)), shown)
        fun habits(done: Int, total: Int) = WatchComplication.HABITS.at(state.copy(habits = WatchHabits(done, total)), morning, zone)
        assertEquals("0 of 1 habit done", habits(0, 1)?.description)
        assertEquals("No habits today", habits(0, 0)?.description)
        assertEquals(Progress(0, 1), habits(0, 0)?.progress)
        // A count past the total is held at it.
        assertEquals("3/3", habits(5, 3)?.text)
    }

    @Test
    fun `the sleep shows its hours and minutes toward 8 hours, no word, and nothing when not measured`() {
        val shown = WatchComplication.VITALS.at(state, morning, zone)

        assertEquals(Shown("7h12", null, "7h12", "Slept 7 hours 12 minutes last night", Progress(432, 480)), shown)
        fun sleep(minutes: Int?) = WatchComplication.VITALS.at(state.copy(vitals = WatchVitals(sleepMinutes = minutes)), morning, zone)
        assertEquals("0h45", sleep(45)?.text)
        assertEquals("Slept 45 minutes last night", sleep(45)?.description)
        assertEquals("Slept 8 hours last night", sleep(480)?.description)
        assertEquals("Slept 1 hour 1 minute last night", sleep(61)?.description)
        // A long night keeps its minutes: a goal shows them, a ranged value holds at its end.
        assertEquals(Progress(600, 480), sleep(600)?.progress)
        assertNull(sleep(null))
        assertNull(sleep(0))
        assertNull(WatchComplication.VITALS.at(state.copy(vitals = null), morning, zone))
    }

    @Test
    fun `a day's numbers go blank at the watch's midnight, without the phone`() {
        for (complication in listOf(WatchComplication.MOOD, WatchComplication.TASKS, WatchComplication.HABITS, WatchComplication.VITALS)) {
            val timeline = complication.timeline(state, morning, zone)

            assertEquals(complication.name, 2, timeline.size)
            assertEquals(Stretch(morning, complication.at(state, morning, zone)), timeline[0])
            assertNotNull(timeline[0].shown)
            assertEquals(Stretch(midnight, null), timeline[1])
        }
    }

    @Test
    fun `a state from the day before shows nothing at once`() {
        val yesterday = state.copy(day = "2026-12-11")

        for (complication in listOf(WatchComplication.MOOD, WatchComplication.TASKS, WatchComplication.HABITS, WatchComplication.VITALS)) {
            assertEquals(complication.name, listOf(Stretch(morning, null)), complication.timeline(yesterday, morning, zone))
        }
    }

    @Test
    fun `midnight follows the watch's zone, across a daylight saving change too`() {
        assertEquals(Instant.parse("2026-12-12T23:00:00Z"), WatchComplication.TASKS.timeline(state, morning, zone)[1].start)

        // Paris moves to summer time in the night of 28 to 29 March 2026: the phone's 29th lasts 23 hours.
        val ahead = state.copy(day = "2026-03-29")
        val timeline = WatchComplication.TASKS.timeline(ahead, at("2026-03-28T20:00"), zone)

        assertEquals(
            listOf(Instant.parse("2026-03-28T19:00:00Z"), Instant.parse("2026-03-28T23:00:00Z"), Instant.parse("2026-03-29T22:00:00Z")),
            timeline.map { it.start }
        )
        assertEquals(listOf(null, "3/7", null), timeline.map { it.shown?.text })
    }

    @Test
    fun `the next meeting moves on as starts pass, without the phone`() {
        val timeline = WatchComplication.MEETING.timeline(state, morning, zone)

        assertEquals(listOf(morning, at("2026-12-12T10:00"), at("2026-12-12T14:00")), timeline.map { it.start })
        assertEquals(Shown("10:00", "Standup", "10:00 Standup", "Next meeting at 10:00: Standup"), timeline[0].shown)
        assertEquals("14:00", timeline[1].shown?.text)
        assertEquals("Weekly sync", timeline[1].shown?.title)
        assertNull(timeline[2].shown)
        // Between the two, the second; after both, nothing.
        assertEquals("14:00", WatchComplication.MEETING.at(state, at("2026-12-12T10:00"), zone)?.text)
        assertNull(WatchComplication.MEETING.at(state, at("2026-12-12T15:00"), zone))
    }

    @Test
    fun `the meeting shows in Work mode only, and only while the phone vouches for the mode`() {
        assertNull(WatchComplication.MEETING.at(state.copy(work = null), morning, zone))
        assertNull(WatchComplication.MEETING.at(null, morning, zone))

        val until = state.copy(mode = WatchModes(current = "work", until = at("2026-12-12T12:00").toEpochMilli()))
        val timeline = WatchComplication.MEETING.timeline(until, morning, zone)
        assertEquals(listOf(morning, at("2026-12-12T10:00"), at("2026-12-12T12:00")), timeline.map { it.start })
        assertNull(timeline.last().shown)

        val over = state.copy(mode = WatchModes(current = "work", until = at("2026-12-12T09:00").toEpochMilli()))
        assertEquals(listOf(Stretch(morning, null)), WatchComplication.MEETING.timeline(over, morning, zone))
    }

    @Test
    fun `the meeting's start is in the watch's zone, its title shortened for a short text`() {
        val title = "Quarterly planning with the whole extended team"
        val meeting = state.copy(work = WatchWork(meetings = listOf(WatchMeeting(Instant.parse("2026-12-12T13:00:00Z").toEpochMilli(), title))))

        val paris = WatchComplication.MEETING.at(meeting, morning, zone)
        val utc = WatchComplication.MEETING.at(meeting, morning, ZoneOffset.UTC)

        assertEquals("14:00", paris?.text)
        assertEquals("13:00", utc?.text)
        assertEquals("Quarterly planning…", paris?.title)
        assertTrue(paris!!.longText.startsWith("14:00 Quarterly planning with the whole"))
        assertTrue(paris.longText.endsWith("…"))
        assertEquals("Next meeting at 14:00: $title", paris.description)
    }

    @Test
    fun `a meeting without a title shows its start alone`() {
        val untitled = state.copy(work = WatchWork(meetings = listOf(WatchMeeting(at("2026-12-12T14:00").toEpochMilli(), ""))))

        assertEquals(
            Shown(text = "14:00", title = null, longText = "14:00", description = "Next meeting at 14:00"),
            WatchComplication.MEETING.at(untitled, morning, zone)
        )
    }

    @Test
    fun `a new state asks again only the complications whose content changed`() {
        fun changed(after: WatchState) = WatchComplication.changed(state, after, morning, zone)

        assertEquals(emptyList<WatchComplication>(), changed(state.copy(publishedAt = morning.toEpochMilli() + 60_000)))
        // A task's label isn't shown by any complication.
        assertEquals(emptyList<WatchComplication>(), changed(state.copy(tasks = state.tasks.copy(items = emptyList()))))
        assertEquals(listOf(WatchComplication.TASKS), changed(state.copy(tasks = WatchTasks(open = 3, done = 4))))
        assertEquals(listOf(WatchComplication.MEETING), changed(state.copy(work = null)))
        assertEquals(listOf(WatchComplication.VITALS), changed(state.copy(vitals = WatchVitals(sleepMinutes = 400))))
        // A new day changes every day's number.
        assertEquals(
            listOf(WatchComplication.MOOD, WatchComplication.TASKS, WatchComplication.HABITS, WatchComplication.VITALS),
            changed(state.copy(day = "2026-12-11"))
        )
        assertEquals(WatchComplication.entries.toList(), WatchComplication.changed(null, state, morning, zone))
    }

    @Test
    fun `a timeline's default is the first thing shown, a NoData entry covering each blank stretch`() {
        val tasks = Timelines.layout(WatchComplication.TASKS.timeline(state, morning, zone))
        assertEquals(WatchComplication.TASKS.at(state, morning, zone), tasks.default)
        assertEquals(listOf(TimelineSlot(midnight, Timelines.UNTIL_UPDATED, null)), tasks.entries)

        val meeting = Timelines.layout(WatchComplication.MEETING.timeline(state, morning, zone))
        assertEquals("10:00", meeting.default?.text)
        assertEquals(
            listOf(at("2026-12-12T10:00") to "14:00", at("2026-12-12T14:00") to null),
            meeting.entries.map { it.start to it.shown?.text }
        )
        assertEquals(listOf(at("2026-12-12T14:00"), Timelines.UNTIL_UPDATED), meeting.entries.map { it.end })

        assertEquals(TimelineLayout(null, emptyList()), Timelines.layout(WatchComplication.TASKS.timeline(null, morning, zone)))
    }

    @Test
    fun `a state from the phone's next day shows from the watch's midnight to the next`() {
        val ahead = state.copy(day = "2026-12-13")

        val layout = Timelines.layout(WatchComplication.TASKS.timeline(ahead, morning, zone))

        assertEquals("3/7", layout.default?.text)
        assertEquals(
            listOf(TimelineSlot(morning, midnight, null), TimelineSlot(at("2026-12-14T00:00"), Timelines.UNTIL_UPDATED, null)),
            layout.entries
        )
    }

    @Test
    fun `each complication has a preview, from a made-up day`() {
        for (complication in WatchComplication.entries) assertNotNull(complication.name, complication.preview())
        assertEquals("3/7", WatchComplication.TASKS.preview()?.text)
        assertEquals("14:00", WatchComplication.MEETING.preview()?.text)
        assertEquals("Weekly sync", WatchComplication.MEETING.preview()?.title)
        assertEquals("🙂", WatchComplication.MOOD.preview()?.text)
    }

    // The session (14.1, WO3c).

    private fun sessions(focus: WatchFocus? = null, game: WatchGame? = null, focusOffered: Boolean = true, nextGame: String? = null) =
        WatchState(day = "2026-12-12", sessions = WatchSessions(focus = focus, game = game, focusOffered = focusOffered, nextGame = nextGame))

    private val focus = WatchFocus(startedAt = at("2026-12-12T09:00").toEpochMilli(), minutes = 50)

    private val game = WatchGame(startedAt = at("2026-12-12T08:00").toEpochMilli(), title = "Hades")

    @Test
    fun `the session counts Focus down to its end, then offers a start`() {
        val shown = WatchComplication.SESSION.at(sessions(focus = focus), morning, zone)
        assertEquals(
            Shown("", "Focus", "Focus until 09:50", "Focus, ends at 09:50", timer = Timer(at("2026-12-12T09:50"), countDown = true)),
            shown
        )
        assertEquals(
            listOf(Stretch(morning, shown), Stretch(at("2026-12-12T09:50"), WatchComplication.START)),
            WatchComplication.SESSION.timeline(sessions(focus = focus), morning, zone)
        )
        // The end in the watch's zone, wherever it is.
        assertEquals("Focus, ends at 08:50", WatchComplication.SESSION.at(sessions(focus = focus), morning, ZoneOffset.UTC)?.description)
    }

    @Test
    fun `a game counts up from its start, past midnight too`() {
        val late = WatchGame(startedAt = at("2026-12-12T23:00").toEpochMilli(), title = "Hades")
        val shown = WatchComplication.SESSION.at(sessions(game = late), at("2026-12-13T00:30"), zone)
        assertEquals(
            Shown("", "Hades", "Hades since 23:00", "Playing Hades since 23:00", timer = Timer(at("2026-12-12T23:00"), countDown = false)),
            shown
        )
        assertEquals("Game", WatchComplication.SESSION.at(sessions(game = late.copy(title = " ")), at("2026-12-13T00:30"), zone)?.title)
    }

    @Test
    fun `Focus comes first while both run, then the game`() {
        val stretches = WatchComplication.SESSION.timeline(sessions(focus = focus, game = game), morning, zone)
        assertEquals(listOf(morning, at("2026-12-12T09:50")), stretches.map { it.start })
        assertEquals(true, stretches[0].shown?.timer?.countDown)
        assertEquals(Timer(at("2026-12-12T08:00"), countDown = false), stretches[1].shown?.timer)
    }

    @Test
    fun `an unanswered Still playing ends the game's timer at its deadline`() {
        val asked = game.copy(askedAt = at("2026-12-12T09:00").toEpochMilli(), answerBy = at("2026-12-12T10:00").toEpochMilli())
        assertEquals(
            listOf(morning, at("2026-12-12T10:00")),
            WatchComplication.SESSION.timeline(sessions(game = asked), morning, zone).map { it.start }
        )
        assertEquals(WatchComplication.START, WatchComplication.SESSION.at(sessions(game = asked), at("2026-12-12T10:00"), zone))
    }

    @Test
    fun `nothing running offers a start, except where nothing can start`() {
        assertEquals(WatchComplication.START, WatchComplication.SESSION.at(sessions(), morning, zone))
        assertNull(WatchComplication.SESSION.at(sessions().copy(readOnly = true), morning, zone))
        assertNull(WatchComplication.SESSION.at(sessions(focusOffered = false), morning, zone))
        assertEquals(WatchComplication.START, WatchComplication.SESSION.at(sessions(focusOffered = false, nextGame = "Hades"), morning, zone))
        assertNull(WatchComplication.SESSION.at(null, morning, zone))
    }

    @Test
    fun `the session's sample is plain text, and a start asks the session complication again`() {
        assertEquals(Shown("0:42", "Focus", "Focus until 11:24", "Focus, ends at 11:24"), WatchComplication.SESSION.preview())
        assertTrue(WatchComplication.SESSION in WatchComplication.changed(sessions(), sessions(focus = focus), morning, zone))
        assertTrue(WatchComplication.SESSION !in WatchComplication.changed(sessions(focus = focus), sessions(focus = focus), morning, zone))
    }
}
