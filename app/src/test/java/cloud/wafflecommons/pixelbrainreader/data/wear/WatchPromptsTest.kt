package cloud.wafflecommons.pixelbrainreader.data.wear

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeCodec
import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoiceSends
import cloud.wafflecommons.pixelbrainreader.bridge.WatchLimits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPrompt
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptStep
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import cloud.wafflecommons.pixelbrainreader.data.modes.ContextMode
import cloud.wafflecommons.pixelbrainreader.data.modes.Visibility
import cloud.wafflecommons.pixelbrainreader.data.notifications.ReminderPrompts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class WatchPromptsTest {

    private val zone = ZoneId.of("Europe/Paris")
    private val now = LocalDateTime.of(2026, 12, 17, 19, 0).atZone(zone).toInstant().toEpochMilli()
    private val hour = 3_600_000L
    private val day = 24 * hour
    private val work = Visibility(mode = ContextMode.WORK, workFolders = listOf("Work"))
    private val personal = work.copy(mode = ContextMode.PERSONAL)

    private fun kept(id: String, kind: String = WatchPromptKinds.REVIEWS, endsAt: Long? = now + hour, title: String = id) =
        KeptPrompt(WatchPrompt(id, kind, listOf(WatchPromptStep(title = title)), postedAt = now, endsAt = endsAt))

    @Test
    fun `a prompt replaces its own id, and a kind posted once at a time the one before`() {
        var list = WatchPromptList.put(emptyList(), kept("vault_reminder:2026-12-16", WatchPromptKinds.VAULT), now)
        list = WatchPromptList.put(list, kept("reviews:month:2026-11"), now)
        list = WatchPromptList.put(list, kept("vault_reminder:2026-12-17", WatchPromptKinds.VAULT), now)
        list = WatchPromptList.put(list, kept("reviews:month:2026-11", title = "again"), now)

        assertEquals(listOf("vault_reminder:2026-12-17", "reviews:month:2026-11"), list.map { it.prompt.id })
        assertEquals("again", list.last().prompt.steps.single().title)
    }

    @Test
    fun `meetings' prompts sit side by side, and each goes on its own`() {
        var list = WatchPromptList.put(emptyList(), kept("meeting_prep:a", WatchPromptKinds.MEETING_PREP), now)
        list = WatchPromptList.put(list, kept("meeting_prep:b", WatchPromptKinds.MEETING_PREP), now)
        list = WatchPromptList.put(list, kept("one_on_one:c", WatchPromptKinds.ONE_ON_ONE), now)

        assertEquals(listOf("meeting_prep:a", "meeting_prep:b", "one_on_one:c"), list.map { it.prompt.id })
        assertEquals(listOf("meeting_prep:b", "one_on_one:c"), WatchPromptList.remove(list, "meeting_prep:a").map { it.prompt.id })
        assertEquals(listOf("one_on_one:c"), WatchPromptList.removeKind(list, WatchPromptKinds.MEETING_PREP).map { it.prompt.id })
    }

    @Test
    fun `an ended prompt is no longer asked, but kept a day for the answers tapped before its end`() {
        var list = WatchPromptList.put(emptyList(), kept("reviews:week:51", endsAt = now - 1), now)
        list = WatchPromptList.put(list, kept("one_on_one:c", WatchPromptKinds.ONE_ON_ONE), now)

        assertEquals(listOf("reviews:week:51", "one_on_one:c"), list.map { it.prompt.id })
        assertEquals(listOf("one_on_one:c"), WatchPromptList.live(list, now).map { it.prompt.id })
        // A day after its end (one_on_one:c ends an hour after now), each goes.
        list = WatchPromptList.put(list, kept("one_on_one:d", WatchPromptKinds.ONE_ON_ONE, endsAt = null), now + WatchPromptList.ANSWER_GRACE_MS)
        assertEquals(listOf("one_on_one:c", "one_on_one:d"), list.map { it.prompt.id })
        list = WatchPromptList.put(list, kept("one_on_one:e", WatchPromptKinds.ONE_ON_ONE), now + hour + WatchPromptList.ANSWER_GRACE_MS)
        assertEquals(listOf("one_on_one:d", "one_on_one:e"), list.map { it.prompt.id })
    }

    @Test
    fun `the list round-trips, its extras included, and anything unreadable reads as none`() {
        val list = listOf(SessionPrompts.focusDone(now - hour, 50, listOf("a.md", "b.md"), canLog = true, now = now, zone = zone))

        assertEquals(list, WatchPromptList.decode(WatchPromptList.encode(list)))
        assertEquals(listOf("a.md", "b.md"), SessionPrompts.notesOf(list.single()))
        assertEquals(emptyList<KeptPrompt>(), WatchPromptList.decode("not json"))
        assertEquals(emptyList<KeptPrompt>(), WatchPromptList.decode(null))
    }

    @Test
    fun `the phone keeps its copies off the wrist only while a 14_1 watch said it posts them, within a month`() {
        val posts = WatchHelloRecord("w", BridgeVersions.V14_1, notifications = true, at = now - day)

        assertTrue(WatchPromptRules.watchPosts(listOf(posts), now))
        assertFalse(WatchPromptRules.watchPosts(emptyList(), now))
        assertFalse(WatchPromptRules.watchPosts(listOf(posts.copy(versionCode = 140000L)), now))
        assertFalse(WatchPromptRules.watchPosts(listOf(posts.copy(notifications = false)), now))
        assertFalse(WatchPromptRules.watchPosts(listOf(posts.copy(at = now - WatchPromptRules.HELLO_KEPT_MS - 1)), now))
        // Another watch that does counts.
        assertTrue(WatchPromptRules.watchPosts(listOf(posts.copy(node = "old", notifications = false), posts), now))
    }

    @Test
    fun `each watch's last hello is kept, a few watches at most, never a node that would split a line`() {
        var raw = WatchHelloRecords.put(null, WatchHelloRecord("a", 140000L, false, 1L))
        raw = WatchHelloRecords.put(raw, WatchHelloRecord("a", BridgeVersions.V14_1, true, 2L))
        raw = WatchHelloRecords.put(raw, WatchHelloRecord("b|c", BridgeVersions.V14_1, true, 3L))

        assertEquals(listOf(WatchHelloRecord("a", BridgeVersions.V14_1, true, 2L)), WatchHelloRecords.parse(raw))
        for (i in 1..6) raw = WatchHelloRecords.put(raw, WatchHelloRecord("w$i", 1L, false, i.toLong()))
        assertEquals(listOf("w3", "w4", "w5", "w6"), WatchHelloRecords.parse(raw).map { it.node })
    }

    @Test
    fun `a meeting's and a 1_1's prompts show on the watch only where its Work glance would`() {
        assertTrue(WatchPromptRules.shows(WatchPromptKinds.MEETING_PREP, work))
        assertFalse(WatchPromptRules.shows(WatchPromptKinds.MEETING_PREP, personal))
        assertFalse(WatchPromptRules.shows(WatchPromptKinds.ONE_ON_ONE, work.copy(screenShareSafe = true)))
        assertTrue(WatchPromptRules.shows(WatchPromptKinds.VAULT, personal))
        assertTrue(WatchPromptRules.shows(WatchPromptKinds.CHECK_IN, work.copy(screenShareSafe = true)))
    }

    @Test
    fun `the state carries the live prompts the watch shows, newest first, cut to their caps`() {
        val list = listOf(
            kept("reviews:month:2026-11"),
            kept("meeting_prep:a", WatchPromptKinds.MEETING_PREP),
            kept("vault_reminder:2026-12-16", WatchPromptKinds.VAULT, endsAt = now),
            kept("chores:2026-12-17:1900", WatchPromptKinds.CHORES, title = "x".repeat(200))
        )

        val shown = WatchPromptRules.forState(list, personal, now)

        assertEquals(listOf("chores:2026-12-17:1900", "reviews:month:2026-11"), shown.map { it.id })
        assertEquals(WatchLimits.TEXT, shown.first().steps.single().title.length)
    }

    @Test
    fun `the state's prompts stay within their count and their budget`() {
        val wide = "\u4e2d".repeat(WatchLimits.PROMPT_TEXT)
        val many = List(20) { i ->
            KeptPrompt(
                WatchPrompt(
                    "meeting_prep:$i", WatchPromptKinds.MEETING_PREP, postedAt = now, endsAt = now + hour,
                    steps = listOf(WatchPromptStep(title = wide, text = wide, lines = List(WatchLimits.PROMPT_LINES) { wide }))
                )
            )
        }

        val shown = WatchPromptRules.forState(many, work, now)
        val size = BridgeCodec.encode(WatchState(prompts = shown)).size - BridgeCodec.encode(WatchState()).size

        assertTrue(shown.size in 1..WatchLimits.PROMPTS)
        assertTrue("the prompts take $size bytes", size <= WatchLimits.PROMPT_BYTES)
        assertEquals("meeting_prep:19", shown.first().id)
    }

    @Test
    fun `the reminders are one prompt per occurrence, asked until the phone's midnight`() {
        val midnight = LocalDateTime.of(2026, 12, 18, 0, 0).atZone(zone).toInstant().toEpochMilli()
        val chores = ReminderPrompts.chores(
            "🧹 1 chore(s) due · ☑️ 2 habit(s) left", listOf("🧹 Vacuum", "☑️ Read", "☑️ Steps"),
            listOf(ReminderPrompts.HabitChoice("read", "Read")), now, zone
        )

        assertEquals("vault_reminder:2026-12-17", ReminderPrompts.vault(now, zone).prompt.id)
        assertEquals("chores:2026-12-17:1900", chores.prompt.id)
        assertEquals("reviews:month:2026-11", ReminderPrompts.monthly(YearMonth.of(2026, 11), now, zone).prompt.id)
        assertEquals("November's reports are ready", ReminderPrompts.monthly(YearMonth.of(2026, 11), now, zone).prompt.steps.single().title)
        assertEquals(midnight, chores.prompt.endsAt)
        // A habit left is ticked from the wrist as 14.0's habit kind, by its id.
        val choice = chores.prompt.steps.single().choices.single()
        assertEquals(WatchChoiceSends.HABIT to "read", choice.sends to choice.ref)
    }

    @Test
    fun `Still playing asks until its deadline, with Keep playing and Stop naming the session's start`() {
        val start = now - 3 * hour
        val kept = SessionPrompts.stillPlaying("Hades", start, endsAt = now - 2 * hour, answerBy = now + hour, now = now, zone = zone)

        assertEquals("still_playing:$start:$now", kept.prompt.id)
        assertEquals(now + hour, kept.prompt.endsAt)
        val step = kept.prompt.steps.single()
        assertEquals("Still playing Hades?", step.title)
        assertEquals("Playing since 16:00. No answer by 20:00: the session ends at 17:00.", step.text)
        assertEquals(
            listOf(WatchChoiceSends.KEEP_PLAYING to "$start", WatchChoiceSends.GAME_STOP to "$start"),
            step.choices.map { it.sends to it.ref }
        )
    }

    @Test
    fun `Focus done offers Log it only when the phone does, its notes kept on the phone`() {
        val withLog = SessionPrompts.focusDone(now - hour, 50, listOf("a.md"), canLog = true, now = now, zone = zone)
        val without = SessionPrompts.focusDone(now - hour, 50, listOf("a.md"), canLog = false, now = now, zone = zone)

        assertEquals(listOf(SessionPrompts.CHOICE_LOG), withLog.prompt.steps.single().choices.map { it.key })
        assertTrue(without.prompt.steps.single().choices.isEmpty())
        assertEquals("Focus done · 1 note edited", withLog.prompt.steps.single().title)
        assertFalse(BridgeCodec.encode(WatchState(prompts = listOf(withLog.prompt))).decodeToString().contains("a.md"))
    }
}
