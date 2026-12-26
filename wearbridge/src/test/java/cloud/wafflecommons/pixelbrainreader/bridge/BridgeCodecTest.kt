package cloud.wafflecommons.pixelbrainreader.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeCodecTest {

    private val at = 1_797_000_000_000L

    private val everyAction: List<WatchAction> = listOf(
        WatchAction.LogMood("a1", at, score = 4),
        WatchAction.LogMood(
            "a2", at, score = 2, energy = "low", quadrant = "drained",
            feelings = listOf("tired", "flat"), tags = listOf("Work", "Rain")
        ),
        WatchAction.MoodDetails("a17", at, checkIn = "a1"),
        WatchAction.MoodDetails(
            "a18", at, checkIn = "a1", energy = "medium", quadrant = "calm",
            feelings = emptyList(), tags = listOf("Family")
        ),
        WatchAction.ToggleTask("a3", at, taskId = "6b1f0c1e-0000-4000-8000-000000000001", done = true),
        WatchAction.ToggleTask("a4", at, taskId = "t", done = false),
        WatchAction.ToggleHabit("a5", at, habitId = "reading", done = true),
        WatchAction.ToggleHabit("a6", at, habitId = "reading", done = false),
        WatchAction.CycleMode("a7", at),
        WatchAction.CycleMode("a8", at, from = WatchModeKeys.PERSONAL),
        WatchAction.StartFocus("a9", at, minutes = 25),
        WatchAction.StopFocus("a10", at),
        WatchAction.StopFocus("a14", at, startedAt = at - 600_000L),
        WatchAction.StartGame("a11", at),
        WatchAction.StopGame("a12", at),
        WatchAction.StopGame("a15", at, startedAt = at - 3_600_000L),
        WatchAction.KeepPlaying("a13", at),
        WatchAction.KeepPlaying("a16", at, startedAt = at - 10_800_000L),
        WatchAction.StopFocus("a19", at, startId = "a9"),
        WatchAction.StopGame("a20", at, startId = "a11"),
        WatchAction.KeepPlaying("a21", at, startId = "a11"),
        WatchAction.MoodDetails("a22", at, checkIn = "a1", energy = "", quadrant = "", score = 4),
        WatchAction.SetHabitValue("a23", at, habitId = "water", value = 1750.0),
        WatchAction.SetHabitValue("a24", at, habitId = "water", value = 0.0),
        WatchAction.StartGame("a25", at, page = "0123456789abcdef0123456789abcdef"),
        WatchAction.Prompt("a26", at, prompt = "checkin:2026-12-17", step = WatchPromptKinds.STEP_MOOD, choice = "4"),
        WatchAction.Prompt("a27", at, prompt = "checkin:2026-12-17", step = WatchPromptKinds.STEP_ENERGY, choice = "low", after = "a26"),
        WatchAction.Prompt("a28", at, prompt = "focus_done:1797000000000")
    )

    @Test
    fun `every action survives a round trip`() {
        for (action in everyAction) {
            assertEquals(action, BridgeCodec.decodeAction(BridgeCodec.encode(action)))
        }
    }

    @Test
    fun `an action names its kind and travels in the versioned envelope`() {
        val text = BridgeCodec.encode(WatchAction.StopFocus("a10", at)).decodeToString()

        assertEquals("""{"v":1,"body":{"type":"focus_stop","id":"a10","at":$at}}""", text)
    }

    @Test
    fun `a skipped Mood Meter step is left out of the message`() {
        val text = BridgeCodec.encode(WatchAction.LogMood("a1", at, score = 4)).decodeToString()

        assertFalse(text.contains("energy"))
        assertFalse(text.contains("quadrant"))
        assertFalse(text.contains("feelings"))
        assertFalse(text.contains("tags"))
    }

    @Test
    fun `a check-in's details tell a part left alone from one emptied`() {
        val alone = BridgeCodec.encode(WatchAction.MoodDetails("a1", at, checkIn = "c1")).decodeToString()
        val emptied = BridgeCodec.encode(WatchAction.MoodDetails("a1", at, checkIn = "c1", tags = emptyList())).decodeToString()

        assertFalse(alone.contains("tags"))
        assertTrue(emptied.contains("\"tags\":[]"))
        assertEquals(emptyList<String>(), (BridgeCodec.decodeAction(emptied.encodeToByteArray()) as WatchAction.MoodDetails).tags)
        assertNull((BridgeCodec.decodeAction(alone.encodeToByteArray()) as WatchAction.MoodDetails).tags)
    }

    @Test
    fun `every ack status and the hello survive a round trip`() {
        for (status in AckStatus.entries) {
            val ack = WatchAck("a1", status)
            assertEquals(ack, BridgeCodec.decodeAck(BridgeCodec.encode(ack)))
        }
        assertEquals(WatchHello(140000L), BridgeCodec.decodeHello(BridgeCodec.encode(WatchHello(140000L))))
    }

    @Test
    fun `only a failed action is worth sending again`() {
        assertEquals(listOf(AckStatus.FAILED), AckStatus.entries.filter { it.retry })
    }

    @Test
    fun `an ack always says its status, a failed one included`() {
        assertEquals(
            """{"v":1,"body":{"id":"a1","status":"failed"}}""",
            BridgeCodec.encode(WatchAck("a1", AckStatus.FAILED)).decodeToString()
        )
    }

    @Test
    fun `a state from a phone before the version code reads as version 0`() {
        val state = BridgeCodec.decodeState("""{"v":1,"body":{"day":"2026-12-12"}}""".encodeToByteArray())
        assertEquals(0L, state?.phoneVersionCode)
        assertEquals(140000L, BridgeCodec.decodeState(BridgeCodec.encode(WatchState(phoneVersionCode = 140000L)))?.phoneVersionCode)
    }

    @Test
    fun `a 14_0 phone's mood part reads with no tag book, so the watch offers the six tags`() {
        val state = BridgeCodec.decodeState(
            """{"v":1,"body":{"day":"2026-12-12","mood":{"tags":["Work","Rain"]}}}""".encodeToByteArray()
        )
        assertEquals(listOf("Work", "Rain"), state?.mood?.tags)
        assertEquals(emptyList<WatchTagGroup>(), state?.mood?.tagBook)
    }

    @Test
    fun `a phone before 15_0 sends no Daily, and a part it leaves out reads as none`() {
        val old = BridgeCodec.decodeState("""{"v":1,"body":{"day":"2026-12-12","vitals":{"steps":4321}}}""".encodeToByteArray())
        assertNull(old?.daily)
        assertEquals(WatchVitals(steps = 4321), old?.vitals)

        val bare = BridgeCodec.decodeState("""{"v":1,"body":{"daily":{"blocks":["habits"],"due":{}}}}""".encodeToByteArray())
        assertEquals(WatchDaily(blocks = listOf(WatchBlockKeys.HABITS), due = WatchDue()), bare?.daily)
        assertEquals(0, bare?.daily?.due?.count)
    }

    @Test
    fun `what's due counts every line and every chore`() {
        assertEquals(12, WatchDue(items = List(2) { WatchDueItem("A") }, more = 4, chores = WatchDueChores(6)).count)
    }

    @Test
    fun `an ack status a newer phone sends reads as failed, so the watch tries again`() {
        val bytes = """{"v":1,"body":{"id":"a1","status":"postponed"}}""".encodeToByteArray()

        assertEquals(WatchAck("a1", AckStatus.FAILED), BridgeCodec.decodeAck(bytes))
    }

    @Test
    fun `the full state survives a round trip`() {
        val state = fullState()

        assertEquals(state, BridgeCodec.decodeState(BridgeCodec.encode(state)))
    }

    @Test
    fun `an empty state survives a round trip`() {
        assertEquals(WatchState(), BridgeCodec.decodeState(BridgeCodec.encode(WatchState())))
    }

    @Test
    fun `a field this version doesn't know is ignored`() {
        val action = """{"v":1,"body":{"type":"habit","id":"a5","at":$at,"habitId":"reading","done":true,"streak":12}}"""
        val state = """{"v":1,"body":{"publishedAt":5,"day":"2026-12-12","weather":{"sky":"rain"},"tasks":{"open":1,"extra":[1,2]}}}"""

        assertEquals(WatchAction.ToggleHabit("a5", at, "reading", true), BridgeCodec.decodeAction(action.encodeToByteArray()))
        val decoded = BridgeCodec.decodeState(state.encodeToByteArray())
        assertEquals(5L, decoded?.publishedAt)
        assertEquals(1, decoded?.tasks?.open)
    }

    @Test
    fun `an action of a kind this version doesn't know is unreadable, its id still read`() {
        val bytes = """{"v":1,"body":{"type":"water","id":"a20","at":$at,"glasses":2}}""".encodeToByteArray()

        assertNull(BridgeCodec.decodeAction(bytes))
        assertEquals("a20", BridgeCodec.actionIdOf(bytes))
    }

    @Test
    fun `an action missing a field it needs is unreadable`() {
        val bytes = """{"v":1,"body":{"type":"task","id":"a3","at":$at}}""".encodeToByteArray()

        assertNull(BridgeCodec.decodeAction(bytes))
        assertEquals("a3", BridgeCodec.actionIdOf(bytes))
    }

    @Test
    fun `another envelope version is unreadable`() {
        val bytes = """{"v":2,"body":{"type":"focus_stop","id":"a10","at":$at}}""".encodeToByteArray()

        assertNull(BridgeCodec.decodeAction(bytes))
        assertNull(BridgeCodec.decodeState("""{"v":2,"body":{}}""".encodeToByteArray()))
    }

    @Test
    fun `an envelope without its version is unreadable, its id still read`() {
        val bytes = """{"body":{"type":"focus_stop","id":"a10","at":$at}}""".encodeToByteArray()

        assertNull(BridgeCodec.decodeAction(bytes))
        assertEquals("a10", BridgeCodec.actionIdOf(bytes))
    }

    @Test
    fun `garbage never throws`() {
        val garbage = listOf(
            ByteArray(0),
            "not json".encodeToByteArray(),
            "{".encodeToByteArray(),
            "[]".encodeToByteArray(),
            "null".encodeToByteArray(),
            """{"v":"one","body":{}}""".encodeToByteArray(),
            """{"v":1,"body":[]}""".encodeToByteArray(),
            byteArrayOf(0xC3.toByte(), 0x28, 0xA0.toByte(), 0xA1.toByte()),
            ByteArray(WatchLimits.MAX_MESSAGE_BYTES + 1) { '{'.code.toByte() }
        )
        for (bytes in garbage) {
            assertNull(BridgeCodec.decodeAction(bytes))
            assertNull(BridgeCodec.decodeAck(bytes))
            assertNull(BridgeCodec.decodeState(bytes))
            assertNull(BridgeCodec.decodeHello(bytes))
            assertNull(BridgeCodec.actionIdOf(bytes))
        }
    }

    @Test
    fun `an id that isn't a usable string is never salvaged`() {
        assertNull(BridgeCodec.actionIdOf("""{"v":1,"body":{"type":"x","id":12}}""".encodeToByteArray()))
        assertNull(BridgeCodec.actionIdOf("""{"v":1,"body":{"type":"x","id":"  "}}""".encodeToByteArray()))
        assertNull(BridgeCodec.actionIdOf("""{"v":1,"body":{"type":"x","id":"${"x".repeat(65)}"}}""".encodeToByteArray()))
        assertNull(BridgeCodec.actionIdOf("""{"v":1,"body":{"type":"x","id":"a|1"}}""".encodeToByteArray()))
    }

    @Test
    fun `a 14_0 hello reads as a watch that posts no notification`() {
        assertEquals(WatchHello(140000L, notifications = false), BridgeCodec.decodeHello("""{"v":1,"body":{"versionCode":140000}}""".encodeToByteArray()))
        assertEquals(WatchHello(140100L, notifications = true), BridgeCodec.decodeHello(BridgeCodec.encode(WatchHello(140100L, notifications = true))))
    }

    @Test
    fun `a 14_0 state reads with no prompt`() {
        assertEquals(emptyList<WatchPrompt>(), BridgeCodec.decodeState("""{"v":1,"body":{"day":"2026-12-17"}}""".encodeToByteArray())?.prompts)
    }

    @Test
    fun `prompts at their caps stay within their budget, and a day's real ones take little`() {
        val widest = "\u4e2d"
        val worst = List(2) { prompt(it, text = widest) }
        val real = listOf(
            WatchPrompt(
                "checkin:2026-12-17", WatchPromptKinds.CHECK_IN, postedAt = at, endsAt = at + 3_600_000L,
                steps = listOf(
                    WatchPromptStep(WatchPromptKinds.STEP_MOOD, "How was today?", "One tap for your mood, one for your energy.",
                        choices = List(5) { WatchChoice("${it + 1}", listOf("😫", "😕", "😐", "🙂", "😄")[it]) }),
                    WatchPromptStep(WatchPromptKinds.STEP_ENERGY, "Mood saved. And your energy?",
                        choices = listOf("low", "medium", "high", "skip").map { WatchChoice(it, it.replaceFirstChar { c -> c.uppercase() }) })
                )
            ),
            WatchPrompt(
                "still_playing:1797000000000:1797010800000", WatchPromptKinds.STILL_PLAYING, postedAt = at, endsAt = at + 3_600_000L,
                steps = listOf(WatchPromptStep(title = "Still playing Hades?", text = "Playing since 20:15. No answer by 23:15: the session ends at 22:15.",
                    choices = listOf(WatchChoice("keep", "Keep playing", WatchChoiceSends.KEEP_PLAYING, "1797000000000"),
                        WatchChoice("stop", "Stop", WatchChoiceSends.GAME_STOP, "1797000000000"))))
            )
        )

        val worstSize = BridgeCodec.encode(WatchState(prompts = worst)).size - BridgeCodec.encode(WatchState()).size
        val realSize = BridgeCodec.encode(WatchState(prompts = real)).size - BridgeCodec.encode(WatchState()).size

        assertTrue("two widest prompts take $worstSize bytes", worstSize <= WatchLimits.PROMPT_BYTES)
        assertTrue("a check-in and a question take $realSize bytes", realSize < 2 * 1024)
        assertEquals(WatchState(prompts = worst), BridgeCodec.decodeState(BridgeCodec.encode(WatchState(prompts = worst))))
    }

    @Test
    fun `a full state with every list at its cap stays under 24 KB`() {
        val size = BridgeCodec.encode(fullState()).size

        assertTrue("the full state takes $size bytes", size < 24 * 1024)
    }

    @Test
    fun `the worst text the phone can send still fits in a message the watch reads`() {
        // Three UTF-8 bytes for each char, the most a line holds (control characters never reach one).
        val widest = "\u4e2d".repeat(WatchLimits.TEXT)
        // The prompts at their budget: two with every field at its longest.
        val state = fullState(text = widest, id = "x".repeat(WatchActions.MAX_REF)).copy(prompts = List(2) { prompt(it, text = "\u4e2d") })

        val bytes = BridgeCodec.encode(state)

        assertTrue("the widest state takes ${bytes.size} bytes", bytes.size <= WatchLimits.MAX_MESSAGE_BYTES)
        assertEquals(state, BridgeCodec.decodeState(bytes))
    }

    /** A prompt with every field at its longest, [text] repeated to each one's length. */
    private fun prompt(n: Int, text: String): WatchPrompt {
        fun long(max: Int) = text.repeat(max)
        val step = WatchPromptStep(
            key = "k".repeat(WatchLimits.CHOICE_KEY),
            title = long(WatchLimits.TEXT),
            text = long(WatchLimits.PROMPT_TEXT),
            lines = List(WatchLimits.PROMPT_LINES) { long(WatchLimits.TEXT) },
            choices = List(WatchLimits.PROMPT_CHOICES) {
                WatchChoice("c".repeat(WatchLimits.CHOICE_KEY), long(WatchLimits.CHOICE_LABEL), WatchChoiceSends.HABIT, "r".repeat(WatchActions.MAX_KEY))
            }
        )
        return WatchPrompt("p$n:" + "x".repeat(WatchActions.MAX_REF - 3), WatchPromptKinds.CHORES, List(WatchLimits.PROMPT_STEPS) { step }, at, at + 1)
    }

    /** Every list at its cap, every text at its length: what a busy day on a phone in Work mode sends. */
    private fun fullState(
        text: String = "Préparer la réunion d'équipe et relire les notes de la semaine dernière, à fin".take(WatchLimits.TEXT),
        id: String? = null
    ): WatchState = WatchState(
        publishedAt = at,
        day = "2026-12-12",
        readOnly = false,
        mode = WatchModes(
            current = WatchModeKeys.WORK,
            styles = listOf(
                WatchModeStyle(WatchModeKeys.WORK, "Work", "work"),
                WatchModeStyle(WatchModeKeys.PERSONAL, "Personal", "home"),
                WatchModeStyle(WatchModeKeys.OFF, "Off", "bedtime")
            ),
            until = at + 8 * 3_600_000L
        ),
        tasks = WatchTasks(
            open = 30, done = 12,
            items = List(WatchLimits.TASKS) { i ->
                WatchTask(id ?: "6b1f0c1e-0000-4000-8000-0000000000%02d".format(i), text, "09:%02d".format(i), done = i > 15)
            }
        ),
        habits = WatchHabits(
            done = 7, total = 25,
            items = List(WatchLimits.HABITS) { i ->
                WatchHabit(
                    id ?: "habit-$i", text, done = i % 2 == 0, automatic = i == 3,
                    target = 2_000.0, unit = text.take(WatchLimits.UNIT), value = 1_750.25, step = 250.0
                )
            }
        ),
        mood = WatchMood(
            faces = listOf("😫", "😕", "😐", "🙂", "😄"),
            words = listOf("Awful", "Bad", "Okay", "Good", "Great"),
            tags = List(WatchLimits.TAGS) { text },
            meter = listOf("charged", "calm", "tense", "drained").map { key ->
                WatchQuadrant(key, key.replaceFirstChar { it.uppercase() }, List(6) { WatchWord("$key-word-$it", text.take(20)) })
            },
            today = WatchMoodToday(count = 4, last = WatchCheckIn("14:05", 4, "🙂", "calm")),
            tagBook = listOf("activities" to "Activities", "people" to "People", "places" to "Places").mapIndexed { g, (key, label) ->
                // The cap shared by the three categories, every tag at the longest that travels back.
                val count = WatchLimits.TAG_BOOK / 3 + if (g < WatchLimits.TAG_BOOK % 3) 1 else 0
                WatchTagGroup(key, label, List(count) { text.take(WatchActions.MAX_KEY) })
            }
        ),
        sessions = WatchSessions(
            focus = WatchFocus(at, 50),
            game = WatchGame(at, text, askedAt = at + 1, answerBy = at + 2),
            focusMinutes = listOf(25, 50, 90),
            focusOffered = true,
            nextGame = text,
            nextGameKey = "0123456789abcdef0123456789abcdef"
        ),
        work = WatchWork(
            meetings = List(WatchLimits.MEETINGS) { WatchMeeting(at + it, text) },
            next = WatchNextAction(text, text)
        ),
        vitals = WatchVitals(
            sleepMinutes = 432, steps = 12_345, recovery = "In your usual range",
            recoveryLevel = WatchRecoveryKeys.USUAL, measuredAt = at - 3_600_000L, hrvMs = 42, restingHeartRate = 58
        ),
        daily = WatchDaily(
            blocks = WatchBlockKeys.DEFAULT,
            weather = WatchWeather("🌧️", "-12°", "Partly Cloudy"),
            timeline = List(WatchLimits.TIMELINE) { WatchMoment("09:%02d".format(it), sentence(text)) },
            earlier = 12,
            due = WatchDue(
                items = List(WatchLimits.DUE) { WatchDueItem(text, text, daysLate = 120) },
                more = 40,
                chores = WatchDueChores(30, text, 90)
            ),
            gratitude = List(WatchLimits.GRATITUDE) { sentence(text) },
            mantra = sentence(text)
        )
    )

    /** [text]'s first character over a whole [WatchLimits.SENTENCE] when it is the widest one, else the text as it is. */
    private fun sentence(text: String): String = if (text.all { it == text[0] }) text.take(1).repeat(WatchLimits.SENTENCE) else text
}
