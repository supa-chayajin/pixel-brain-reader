package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.WatchActions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchCheckIn
import cloud.wafflecommons.pixelbrainreader.bridge.WatchFocus
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchLimits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeStyle
import cloud.wafflecommons.pixelbrainreader.bridge.WatchNextAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchRecoveryKeys
import cloud.wafflecommons.pixelbrainreader.data.focus.FocusSession
import cloud.wafflecommons.pixelbrainreader.data.games.GameSessionGuard
import cloud.wafflecommons.pixelbrainreader.data.games.RunningGame
import cloud.wafflecommons.pixelbrainreader.data.games.SessionCheck
import cloud.wafflecommons.pixelbrainreader.data.health.DailyHealthMetrics
import cloud.wafflecommons.pixelbrainreader.data.health.RecoveryStatus
import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.model.HabitConfig
import cloud.wafflecommons.pixelbrainreader.data.model.HabitLogEntry
import cloud.wafflecommons.pixelbrainreader.data.model.HabitStatus
import cloud.wafflecommons.pixelbrainreader.data.model.HabitType
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeAppearance
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeBlocks
import cloud.wafflecommons.pixelbrainreader.data.modes.ModeStyle
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdit
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWordEdits
import cloud.wafflecommons.pixelbrainreader.data.mood.MeterWords
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEmojiSets
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodEntry
import cloud.wafflecommons.pixelbrainreader.data.repository.MoodTagCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class WatchStateBuilderTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 12, 12)
    private val now = LocalDateTime.of(2026, 12, 12, 10, 0).atZone(zone).toInstant().toEpochMilli()
    private val faces = MoodEmojiSets.CLASSIC.faces

    private val work = Visibility(mode = ContextMode.WORK, workFolders = listOf("Work"))
    private val personal = work.copy(mode = ContextMode.PERSONAL)

    private fun inputs(visibility: Visibility = work) = WatchStateInputs(
        day = day,
        now = now,
        zone = zone,
        readOnly = false,
        visibility = visibility,
        tasks = listOf(task("t1", "Call the bank", done = false, time = "09:30"), task("t2", "Water the plants", done = true)),
        habits = listOf(WatchHabitRow("reading", "Read", done = true, automatic = false), WatchHabitRow("steps", "Steps", done = false, automatic = true)),
        mood = WatchMoodInputs(
            faces = faces,
            words = listOf("Awful", "Bad", "Okay", "Good", "Great"),
            tags = listOf("Sport", "Work", "Family"),
            tagUses = mapOf("Work" to 9, "Sport" to 2),
            today = listOf(
                MoodEntry(time = "08:10", score = 3, label = "", activities = listOf("Family"), note = "a private line", position = 0),
                MoodEntry(time = "09:45", score = 4, label = "", activities = emptyList(), energy = "low", feelings = listOf("calm-word"), position = 1)
            )
        ),
        work = WatchWorkInputs(
            timeline = listOf(
                meeting("e1", LocalTime.of(9, 0), "[Work] Standup"),
                meeting("e2", LocalTime.of(14, 0), "[Work] Planning (room 2)"),
                meeting("e3", LocalTime.of(11, 0), "[Work] One-on-one"),
                TimelineEntryEntity(date = day, time = LocalTime.of(12, 0), content = "Lunch with a friend")
            ),
            project = "Garden Planner",
            nextAction = "Draft the watering schedule"
        ),
        health = WatchHealthInputs(metrics = metrics(steps = 4321, sleep = 410), recovery = "In your usual range")
    )

    @Test
    fun `the Work glances show in Work mode only`() {
        val shown = WatchStateBuilder.build(inputs(work)).work

        assertNotNull(shown)
        assertEquals(listOf("One-on-one", "Planning"), shown!!.meetings.map { it.title })
        assertEquals(LocalDateTime.of(2026, 12, 12, 11, 0).atZone(zone).toInstant().toEpochMilli(), shown.meetings.first().startsAt)
        assertEquals(WatchNextAction("Garden Planner", "Draft the watering schedule"), shown.next)

        assertNull(WatchStateBuilder.build(inputs(personal)).work)
        assertNull(WatchStateBuilder.build(inputs(work.copy(mode = ContextMode.OFF))).work)
    }

    @Test
    fun `screen-share safe hides the Work glances, the vitals and today's check-ins`() {
        val state = WatchStateBuilder.build(inputs(work.copy(screenShareSafe = true)))

        assertNull(state.work)
        assertNull(state.vitals)
        assertNull(state.mood.today)
        assertTrue(state.mode.screenShareSafe)
        // What a check-in on the wrist needs stays.
        assertEquals(faces, state.mood.faces)
        assertEquals(listOf("Work", "Sport", "Family"), state.mood.tags)
    }

    @Test
    fun `Work mode with nothing read still says so, with nothing to show`() {
        val state = WatchStateBuilder.build(inputs(work).copy(work = null))

        assertEquals(emptyList<Any>(), state.work?.meetings)
        assertNull(state.work?.next)
    }

    @Test
    fun `nothing private reaches the watch`() {
        val visibility = personal.copy(childLabel = "the-child-label")
        val text = BridgeCodec.encode(WatchStateBuilder.build(inputs(visibility))).decodeToString()

        assertFalse(text.contains("the-child-label"))
        assertFalse(text.contains("a private line"))
        assertFalse(text.contains("Lunch with a friend"))
        assertFalse(text.contains("Standup"))
        assertFalse(text.contains("Draft the watering schedule"))
        // Today's last check-in: its time, face and quadrant, never its words or tags.
        assertFalse(text.contains("calm-word"))
    }

    @Test
    fun `the vitals as the phone computed them, a sleep habit first`() {
        val vitals = WatchStateBuilder.build(inputs()).vitals

        assertEquals(410, vitals?.sleepMinutes)
        assertEquals(4321, vitals?.steps)
        assertEquals("In your usual range", vitals?.recovery)

        val withHabit = inputs().copy(health = WatchHealthInputs(metrics = metrics(steps = 1, sleep = 410), sleepFromHabit = 450))
        assertEquals(450, WatchStateBuilder.build(withHabit).vitals?.sleepMinutes)

        val unmeasured = inputs().copy(health = WatchHealthInputs())
        assertEquals(null, WatchStateBuilder.build(unmeasured).vitals?.sleepMinutes)
        assertNotNull(WatchStateBuilder.build(unmeasured).vitals)
    }

    @Test
    fun `the verdict travels as its key too, and the vitals say when they were written`() {
        val written = now - 2 * 3_600_000L
        fun vitalsFor(status: RecoveryStatus?, measuredAt: Long? = written, metrics: Boolean = true) = WatchStateBuilder.build(
            inputs().copy(
                health = WatchHealthInputs(
                    metrics = if (metrics) metrics(steps = 4321, sleep = 410) else null,
                    recovery = "Verdict", recoveryStatus = status, measuredAt = measuredAt
                )
            )
        ).vitals

        assertEquals(WatchRecoveryKeys.BELOW, vitalsFor(RecoveryStatus.STRAINED)?.recoveryLevel)
        assertEquals(WatchRecoveryKeys.USUAL, vitalsFor(RecoveryStatus.IN_RANGE)?.recoveryLevel)
        assertEquals(WatchRecoveryKeys.BETTER, vitalsFor(RecoveryStatus.RESTED)?.recoveryLevel)
        assertNull(vitalsFor(RecoveryStatus.BUILDING_BASELINE)?.recoveryLevel)
        assertNull(vitalsFor(RecoveryStatus.NO_DATA)?.recoveryLevel)
        assertNull(vitalsFor(null)?.recoveryLevel)
        assertEquals(written, vitalsFor(RecoveryStatus.IN_RANGE)?.measuredAt)
        assertNull(vitalsFor(RecoveryStatus.IN_RANGE, metrics = false)?.measuredAt)
        assertNull(vitalsFor(RecoveryStatus.IN_RANGE, measuredAt = 0L)?.measuredAt)
    }

    @Test
    fun `the next game's page travels as an opaque key, never its path`() {
        val idle = inputs().copy(sessions = WatchSessionInputs(nextGame = "Some game", nextGamePage = "Games/Some_Game/Some_Game.md"))

        val state = WatchStateBuilder.build(idle)

        assertEquals(WatchGameKeys.of("Games/Some_Game/Some_Game.md"), state.sessions.nextGameKey)
        assertEquals(32, state.sessions.nextGameKey?.length)
        assertFalse(BridgeCodec.encode(state).decodeToString().contains("Games/"))
        assertNull(WatchStateBuilder.build(inputs().copy(sessions = WatchSessionInputs(nextGamePage = "Games/X/X.md"))).sessions.nextGameKey)
    }

    @Test
    fun `today's mood is the count and the latest check-in`() {
        val today = WatchStateBuilder.build(inputs()).mood.today

        assertEquals(2, today?.count)
        assertEquals(WatchCheckIn(time = "09:45", score = 4, face = faces[3], quadrant = "calm"), today?.last)
    }

    @Test
    fun `the tags are the six most used, a tie A to Z`() {
        val names = (1..9).map { "Tag$it" } + "alpha"
        val uses = mapOf("Tag9" to 5, "Tag3" to 5, "alpha" to 1, "Tag1" to 1)

        val tags = WatchStateBuilder.build(inputs().copy(mood = WatchMoodInputs(tags = names, tagUses = uses))).mood.tags

        assertEquals(listOf("Tag3", "Tag9", "alpha", "Tag1", "Tag2", "Tag4"), tags)
    }

    @Test
    fun `the tag book is every tag, by category in the sheet's order, the most used first`() {
        val names = listOf("Walk", "Mum", "Home", "Gym", "Office", "Read", "Friends")
        val uses = mapOf("Walk" to 3, "Gym" to 7, "Read" to 3, "Home" to 1, "Office" to 9, "Friends" to 2)
        val categories = mapOf(
            "Walk" to MoodTagCategory.ACTIVITIES, "Gym" to MoodTagCategory.ACTIVITIES,
            "Mum" to MoodTagCategory.PEOPLE, "Friends" to MoodTagCategory.PEOPLE,
            "Home" to MoodTagCategory.PLACES, "Office" to MoodTagCategory.PLACES
            // "Read" has none: an activity, as on the check-in sheet.
        )

        val book = WatchStateBuilder.build(
            inputs().copy(mood = WatchMoodInputs(tags = names, tagUses = uses, tagCategories = categories))
        ).mood.tagBook

        assertEquals(listOf("activities", "people", "places"), book.map { it.key })
        assertEquals(listOf("Activities", "People", "Places"), book.map { it.label })
        assertEquals(listOf("Gym", "Read", "Walk"), book[0].tags)
        assertEquals(listOf("Friends", "Mum"), book[1].tags)
        assertEquals(listOf("Office", "Home"), book[2].tags)
    }

    @Test
    fun `the tag book leaves out an empty category, a tag that can't travel back, and the least used past its cap`() {
        val tooLong = "x".repeat(WatchActions.MAX_KEY + 1)
        val names = List(WatchLimits.TAG_BOOK + 5) { "Tag$it" } + tooLong + "Two  spaces" + ""
        val uses = names.withIndex().associate { (i, name) -> name to 1_000 - i }

        val book = WatchStateBuilder.tagBook(names, uses, emptyMap())

        assertEquals(listOf("activities"), book.map { it.key })
        assertEquals(List(WatchLimits.TAG_BOOK) { "Tag$it" }, book.single().tags)
        assertEquals(emptyList<Any>(), WatchStateBuilder.tagBook(emptyList(), emptyMap(), emptyMap()))
    }

    @Test
    fun `the watch offers the owner's words (15_0's MW)`() {
        val words = (MeterWordEdits.replace(MeterWords.BUILT_IN, "excited", "Pumped") as MeterWordEdit.Done).words
        val base = inputs()

        val meter = WatchStateBuilder.build(base.copy(mood = base.mood.copy(meterWords = words))).mood.meter

        assertEquals(listOf("pumped", "motivated"), meter.first().words.take(2).map { it.key })
        assertEquals("Pumped", meter.first().words.first().label)
    }

    @Test
    fun `the Mood Meter's vocabulary comes with the state`() {
        val meter = WatchStateBuilder.build(inputs()).mood.meter

        assertEquals(listOf("charged", "calm", "tense", "drained"), meter.map { it.key })
        assertTrue(meter.all { it.words.size == 6 && it.label.isNotEmpty() })
    }

    @Test
    fun `tasks are capped, open ones first, the counts over the whole board`() {
        val board = (1..30).map { task("d$it", "Done $it", done = true) } + (1..5).map { task("o$it", "Open $it", done = false) }

        val tasks = WatchStateBuilder.build(inputs().copy(tasks = board)).tasks

        assertEquals(5, tasks.open)
        assertEquals(30, tasks.done)
        assertEquals(WatchLimits.TASKS, tasks.items.size)
        assertEquals(listOf("o1", "o2", "o3", "o4", "o5", "d1"), tasks.items.take(6).map { it.id })
    }

    @Test
    fun `a label is one line, cut, and an id too long to send back is left out`() {
        val long = task("t1", "Line one\nline two " + "x".repeat(200), done = false)
        val unusable = task("x".repeat(201), "Unusable", done = false)

        val items = WatchStateBuilder.build(inputs().copy(tasks = listOf(long, unusable))).tasks

        assertEquals(1, items.items.size)
        assertEquals(WatchLimits.TEXT, items.items.single().label.length)
        assertTrue(items.items.single().label.startsWith("Line one line two "))
        assertEquals(2, items.open)
    }

    @Test
    fun `habits are capped in the owner's order, the counts over every one scheduled`() {
        val rows = (1..25).map { WatchHabitRow("h$it", "Habit $it", done = it % 5 == 0, automatic = false) }

        val habits = WatchStateBuilder.build(inputs().copy(habits = rows)).habits

        assertEquals(5, habits.done)
        assertEquals(25, habits.total)
        assertEquals((1..WatchLimits.HABITS).map { "h$it" }, habits.items.map { it.id })
    }

    @Test
    fun `the modes come in the tile's order, under the owner's names`() {
        val named = work.copy(appearance = ModeAppearance(styles = mapOf(ContextMode.WORK to ModeStyle("Office", "apartment"))))

        val until = now + 8 * 3_600_000L
        val modes = WatchStateBuilder.build(inputs(named).copy(modeUntil = until)).mode

        assertEquals(WatchModeKeys.WORK, modes.current)
        assertEquals(until, modes.until)
        assertNull(WatchStateBuilder.build(inputs(named)).mode.until)
        assertEquals(
            listOf(
                WatchModeStyle(WatchModeKeys.WORK, "Office", "apartment"),
                WatchModeStyle(WatchModeKeys.PERSONAL, ModeAppearance.defaultLabel(ContextMode.PERSONAL), ModeAppearance.defaultIcon(ContextMode.PERSONAL)),
                WatchModeStyle(WatchModeKeys.OFF, ModeAppearance.defaultLabel(ContextMode.OFF), ModeAppearance.defaultIcon(ContextMode.OFF))
            ),
            modes.styles
        )
    }

    @Test
    fun `the sessions, Still playing asked about the running one only, Focus offered as the mode says`() {
        val start = now - 3 * 3_600_000L
        val asked = now - 60_000L
        val sessions = WatchSessionInputs(
            focus = FocusSession(now - 600_000L, 50),
            game = RunningGame(start, "Games/A game/A game.md"),
            check = SessionCheck(start, start + GameSessionGuard.ASK_AFTER_MS, askedAt = asked)
        )

        val state = WatchStateBuilder.build(inputs(work.copy(hiddenBlocks = setOf(ModeBlocks.FOCUS))).copy(sessions = sessions))

        assertEquals(WatchFocus(now - 600_000L, 50), state.sessions.focus)
        assertEquals("A game", state.sessions.game?.title)
        assertEquals(asked, state.sessions.game?.askedAt)
        assertEquals(asked + GameSessionGuard.ANSWER_MS, state.sessions.game?.answerBy)
        assertFalse(state.sessions.focusOffered)
        assertEquals(FocusSession.DURATIONS, state.sessions.focusMinutes)

        val olderCheck = sessions.copy(check = SessionCheck(start - 1, start, askedAt = asked), gameTitle = "Its title")
        val game = WatchStateBuilder.build(inputs().copy(sessions = olderCheck)).sessions.game
        assertNull(game?.askedAt)
        assertEquals("Its title", game?.title)
    }

    @Test
    fun `a read-only phone says so`() {
        assertTrue(WatchStateBuilder.build(inputs().copy(readOnly = true)).readOnly)
    }

    @Test
    fun `today's habits are the scheduled ones, not archived, in the owner's order`() {
        val configs = listOf(
            HabitConfig(id = "late", title = "Late", sortOrder = 2),
            HabitConfig(id = "first", title = "First", sortOrder = 1, type = HabitType.MEASURABLE, targetValue = 6.0),
            HabitConfig(id = "monday", title = "Mondays", frequency = listOf("MON")),
            HabitConfig(id = "archived", title = "Archived", archived = true),
            HabitConfig(id = "auto", title = "Auto", sortOrder = 3, autoSource = "steps")
        )
        val logs = mapOf(
            "first" to listOf(HabitLogEntry("first", "2026-12-12", 6.0, HabitStatus.COMPLETED)),
            "late" to listOf(HabitLogEntry("late", "2026-12-12", 0.0, HabitStatus.SKIPPED))
        )

        val rows = WatchStateBuilder.habitRows(configs, logs, emptyMap(), null, day) { value, target, type ->
            if (type == HabitType.MEASURABLE) target > 0 && value >= target else value > 0
        }

        assertEquals(
            listOf(
                WatchHabitRow("first", "First", done = true, automatic = false, target = 6.0, unit = "", value = 6.0),
                WatchHabitRow("late", "Late", done = false, automatic = false),
                WatchHabitRow("auto", "Auto", done = false, automatic = true)
            ),
            rows
        )
    }

    @Test
    fun `a measurable habit sends its number, its unit and one press's step, a plain one none`() {
        val rows = listOf(
            WatchHabitRow("water", "Water", done = false, automatic = false, target = 2000.0, unit = "ml", value = 750.0),
            WatchHabitRow("pages", "Read", done = true, automatic = false, target = 20.0, unit = "pages", value = 24.0),
            WatchHabitRow("plain", "Stretch", done = false, automatic = false, unit = "ignored", value = 3.0),
            WatchHabitRow("broken", "Broken", done = false, automatic = false, target = Double.NaN, unit = "ml", value = 1.0),
            WatchHabitRow("odd", "Odd", done = false, automatic = false, target = 5.0, unit = "x".repeat(40), value = Double.NaN)
        )

        val items = WatchStateBuilder.build(inputs().copy(habits = rows)).habits.items.associateBy { it.id }

        assertEquals(WatchHabit("water", "Water", target = 2000.0, unit = "ml", value = 750.0, step = 250.0), items["water"])
        assertEquals(WatchHabit("pages", "Read", done = true, target = 20.0, unit = "pages", value = 24.0, step = 1.0), items["pages"])
        assertEquals(WatchHabit("plain", "Stretch"), items["plain"])
        assertEquals(WatchHabit("broken", "Broken"), items["broken"])
        assertEquals(0.0, items.getValue("odd").value, 0.0)
        assertEquals(WatchLimits.UNIT, items.getValue("odd").unit.length)
    }

    @Test
    fun `the phone's version is stamped on the state`() {
        assertEquals(140100L, WatchStateBuilder.build(inputs().copy(phoneVersionCode = 140100L)).phoneVersionCode)
        assertEquals(0L, WatchStateBuilder.build(inputs()).phoneVersionCode)
    }

    @Test
    fun `a sleep habit's hours are its minutes`() {
        val logs = mapOf("Sommeil" to listOf(HabitLogEntry("Sommeil", "2026-12-12", 7.5, HabitStatus.COMPLETED)))

        assertEquals(450L, WatchStateBuilder.sleepFromHabit(logs, day))
        assertNull(WatchStateBuilder.sleepFromHabit(logs, day.minusDays(1)))
        assertNull(WatchStateBuilder.sleepFromHabit(mapOf("reading" to logs.values.first()), day))
    }

    @Test
    fun `the mode keys go both ways`() {
        for (mode in ContextMode.entries) assertEquals(mode, WearModes.modeOf(WearModes.keyOf(mode)))
        assertNull(WearModes.modeOf("holiday"))
    }

    private fun task(id: String, label: String, done: Boolean, time: String? = null) =
        DailyTaskEntity(id = id, scheduledDate = "2026-12-12", label = label, scheduledTime = time, isDone = done)

    private fun meeting(id: String, time: LocalTime, content: String) =
        TimelineEntryEntity(date = day, time = time, content = content, googleEventId = id)

    private fun metrics(steps: Long, sleep: Long) = DailyHealthMetrics(date = "2026-12-12", steps = steps, sleepDurationMinutes = sleep, averageHeartRate = 0)
    @Test
    fun `the prompts the watch posts follow the mode, and a read-only phone sends none`() {
        val at = inputs().now
        val kept = listOf(
            cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderPrompts.meetingPrep("e1", "Sync", 1, 0, at, ZoneId.systemDefault()),
            cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderPrompts.vault(at, ZoneId.systemDefault())
        )

        assertEquals(2, WatchStateBuilder.build(inputs(work).copy(prompts = kept)).prompts.size)
        assertEquals(listOf("vault_reminder"), WatchStateBuilder.build(inputs(personal).copy(prompts = kept)).prompts.map { it.kind })
        assertTrue(WatchStateBuilder.build(inputs(work).copy(prompts = kept, readOnly = true)).prompts.isEmpty())
    }
}
