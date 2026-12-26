package cloud.wafflecommons.pixelbrainreader.wear.tile

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchBlockKeys
import cloud.wafflecommons.pixelbrainreader.bridge.WatchCheckIn
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDaily
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDue
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDueChores
import cloud.wafflecommons.pixelbrainreader.bridge.WatchDueItem
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMeeting
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModeStyle
import cloud.wafflecommons.pixelbrainreader.bridge.WatchModes
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoment
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMood
import cloud.wafflecommons.pixelbrainreader.bridge.WatchMoodToday
import cloud.wafflecommons.pixelbrainreader.bridge.WatchNextAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchSessions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTask
import cloud.wafflecommons.pixelbrainreader.bridge.WatchTasks
import cloud.wafflecommons.pixelbrainreader.bridge.WatchVitals
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWeather
import cloud.wafflecommons.pixelbrainreader.bridge.WatchWork
import cloud.wafflecommons.pixelbrainreader.wear.bridge.Settled
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** A day of the phone's state and the watch's clock for the tile tests: 2026-12-17, 10:00 in Paris. */
internal object TileFixtures {
    val zone: ZoneId = ZoneId.of("Europe/Paris")
    const val DAY = "2026-12-17"

    /** [hour]:[minute] that day, as epoch millis. */
    fun at(hour: Int, minute: Int, day: Int = 17): Long =
        LocalDateTime.of(2026, 12, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    val now: Instant = Instant.ofEpochMilli(at(10, 0))

    val modes = WatchModes(
        current = "work",
        styles = listOf(WatchModeStyle("work", "Work", "work"), WatchModeStyle("personal", "Perso", "home"), WatchModeStyle("off", "Off", "dnd"))
    )

    val tasks = WatchTasks(
        open = 2,
        done = 1,
        items = listOf(WatchTask("t1", "Call the plumber"), WatchTask("t2", "Book the dentist", time = "14:00"), WatchTask("t3", "Pay the rent", done = true))
    )

    val habits = WatchHabits(
        done = 1,
        total = 2,
        items = listOf(WatchHabit("h1", "Water", target = 2000.0, unit = "ml", value = 1500.0, step = 250.0), WatchHabit("h2", "Read", done = true))
    )

    val sessions = WatchSessions(focusMinutes = listOf(25, 50, 90), nextGame = "Hades", nextGameKey = "k1")

    val work = WatchWork(meetings = listOf(WatchMeeting(at(14, 0), "Weekly sync")), next = WatchNextAction("Garden", "Review the API draft"))

    val vitals = WatchVitals(sleepMinutes = 432, steps = 6430, recoveryLevel = "usual", measuredAt = at(9, 30))

    /** The rest of Daily, as a 15.0 phone sends it. */
    val daily = WatchDaily(
        blocks = WatchBlockKeys.DEFAULT,
        weather = WatchWeather("🌧️", "10°", "Rainy"),
        timeline = listOf(WatchMoment("09:10", "Walk by the river"), WatchMoment("14:00", "Dentist"), WatchMoment("18:30", "Cinema")),
        due = WatchDue(items = listOf(WatchDueItem("Renew the passport", "Papers", 2)), chores = WatchDueChores(6, "Kitchen, Bathroom", 9)),
        gratitude = listOf("Coffee on the balcony"),
        mantra = "One thing at a time"
    )

    val mood = WatchMood(
        faces = listOf("😫", "😞", "😐", "🙂", "🤩"),
        words = listOf("Awful", "Bad", "Okay", "Good", "Great"),
        today = WatchMoodToday(count = 2, last = WatchCheckIn("09:20", 4, "🙂", "calm"))
    )

    fun state(
        day: String = DAY,
        readOnly: Boolean = false,
        mode: WatchModes = modes,
        tasks: WatchTasks = TileFixtures.tasks,
        habits: WatchHabits = TileFixtures.habits,
        sessions: WatchSessions = TileFixtures.sessions,
        work: WatchWork? = TileFixtures.work,
        vitals: WatchVitals? = TileFixtures.vitals,
        publishedAt: Long = at(9, 55),
        daily: WatchDaily? = null,
        mood: WatchMood = WatchMood()
    ) = WatchState(
        publishedAt = publishedAt,
        phoneVersionCode = 140100L,
        day = day,
        readOnly = readOnly,
        mode = mode,
        tasks = tasks,
        habits = habits,
        sessions = sessions,
        work = work,
        vitals = vitals,
        daily = daily,
        mood = mood
    )

    fun glance(
        state: WatchState?,
        pending: List<WatchAction> = emptyList(),
        reachable: Boolean? = true,
        now: Instant = TileFixtures.now,
        settled: List<Settled> = emptyList()
    ) = TileGlance(state, pending, reachable, now, zone, settled)
}
