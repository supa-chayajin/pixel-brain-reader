package cloud.wafflecommons.pixelbrainreader.wear.notify

import cloud.wafflecommons.pixelbrainreader.bridge.BridgeVersions
import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoice
import cloud.wafflecommons.pixelbrainreader.bridge.WatchChoiceSends
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabit
import cloud.wafflecommons.pixelbrainreader.bridge.WatchHabits
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPrompt
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptKinds
import cloud.wafflecommons.pixelbrainreader.bridge.WatchPromptStep
import cloud.wafflecommons.pixelbrainreader.bridge.WatchState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchNoticesTest {

    private val now = 1_765_990_800_000L
    private val hour = 3_600_000L

    private val checkIn = WatchPrompt(
        id = "checkin:2026-12-17",
        kind = WatchPromptKinds.CHECK_IN,
        postedAt = now - hour,
        endsAt = now + 3 * hour,
        steps = listOf(
            WatchPromptStep(WatchPromptKinds.STEP_MOOD, "How was today?", "One tap for your mood, then your energy.", choices = (5 downTo 1).map { WatchChoice("$it", "face $it") }),
            WatchPromptStep(WatchPromptKinds.STEP_ENERGY, "Mood saved", "And your energy?", choices = listOf(WatchChoice("low", "Low"), WatchChoice("skip", "Skip")))
        )
    )

    private val chores = WatchPrompt(
        id = "chores:2026-12-17:1900",
        kind = WatchPromptKinds.CHORES,
        postedAt = now - hour,
        endsAt = now + 3 * hour,
        steps = listOf(
            WatchPromptStep(
                title = "☑️ 2 habit(s) left",
                lines = listOf("☑️ Read", "☑️ Stretch"),
                choices = listOf(
                    WatchChoice("h0", "Read", WatchChoiceSends.HABIT, "read"),
                    WatchChoice("h1", "Stretch", WatchChoiceSends.HABIT, "stretch")
                )
            )
        )
    )

    private fun state(vararg prompts: WatchPrompt, version: Long = BridgeVersions.V14_1, habits: List<WatchHabit> = emptyList()) =
        WatchState(phoneVersionCode = version, prompts = prompts.toList(), habits = WatchHabits(items = habits))

    @Test
    fun `a 14_1 phone's prompts are posted until their end, an older phone's never`() {
        val ended = chores.copy(id = "chores:2026-12-17:1200", endsAt = now)

        assertEquals(listOf(checkIn.id, chores.id), WatchNotices.of(state(checkIn, chores, ended), emptyList(), NoticeMemory(), now).map { it.tag })
        assertTrue(WatchNotices.of(state(checkIn, version = 140_000L), emptyList(), NoticeMemory(), now).isEmpty())
        assertTrue(WatchNotices.of(state(checkIn).copy(readOnly = true), emptyList(), NoticeMemory(), now).isEmpty())
        assertTrue(WatchNotices.of(null, emptyList(), NoticeMemory(), now).isEmpty())
    }

    @Test
    fun `the check-in walks on to its energy once its face is answered here, naming that answer`() {
        val first = WatchNotices.of(state(checkIn), emptyList(), NoticeMemory(), now).single()
        assertEquals(WatchPromptKinds.STEP_MOOD, first.step)
        assertTrue(first.hasNext)
        assertNull(first.after)

        val face = NoticeActions.choice(first, first.choices[1], "a1", now) as WatchAction.Prompt
        val memory = NoticeActions.remember(NoticeMemory(), first, first.choices[1], "a1")
        val energy = WatchNotices.of(state(checkIn), listOf(face), memory, now).single()

        assertEquals(WatchPromptKinds.STEP_ENERGY, energy.step)
        assertEquals("a1", energy.after)
        // The face's tap delivered twice, or another face tapped before the update: this step is taken.
        assertTrue(memory.took(first))
        assertEquals(false, memory.took(energy))
        val answer = NoticeActions.choice(energy, energy.choices.first(), "a2", now) as WatchAction.Prompt
        assertEquals(WatchAction.Prompt("a2", now, prompt = checkIn.id, step = WatchPromptKinds.STEP_ENERGY, choice = "low", after = "a1"), answer)
        // The energy answered, the check-in ends here.
        assertTrue(WatchNotices.of(state(checkIn), listOf(face, answer), NoticeActions.remember(memory, energy, energy.choices.first(), "a2"), now).isEmpty())
    }

    @Test
    fun `once the phone moved the check-in on, its own step shows, whoever tapped the face`() {
        val moved = checkIn.copy(steps = listOf(checkIn.steps[1].copy(title = "🙂 Good — saved")))
        val memory = NoticeMemory().answer(checkIn.id, WatchPromptKinds.STEP_MOOD, "a1")

        val shown = WatchNotices.of(state(moved), emptyList(), memory, now).single()

        assertEquals("🙂 Good — saved", shown.title)
        assertNull(shown.after)
    }

    @Test
    fun `a prompt cleared or answered here shows no more while the phone lists it, and is forgotten once it doesn't`() {
        val notice = WatchNotices.of(state(chores), emptyList(), NoticeMemory(), now).single()
        val cleared = NoticeActions.cleared(notice, "c1", now)
        val memory = NoticeMemory().handle(chores.id)

        assertEquals(WatchAction.Prompt("c1", now, prompt = chores.id, step = "", choice = null), cleared)
        // Its end clears it the way a swipe does: nothing for the phone then.
        assertEquals(false, NoticeActions.endedBy(notice, now))
        assertEquals(true, NoticeActions.endedBy(notice, chores.endsAt!! - 1_000L))
        assertTrue(WatchNotices.of(state(chores), listOf(cleared), memory, now).isEmpty())
        assertEquals(NoticeMemory(), memory.prunedTo(setOf(checkIn.id)))
    }

    @Test
    fun `a habit ticked from the reminder leaves it up, its choice gone once done here or on the phone`() {
        val notice = WatchNotices.of(state(chores), emptyList(), NoticeMemory(), now).single()
        val tick = NoticeActions.choice(notice, notice.choices.first(), "t1", now)

        assertEquals(WatchAction.ToggleHabit("t1", now, habitId = "read", done = true), tick)
        assertEquals(NoticeMemory(), NoticeActions.remember(NoticeMemory(), notice, notice.choices.first(), "t1"))
        val habits = listOf(WatchHabit("read", "Read"), WatchHabit("stretch", "Stretch"))
        assertEquals(listOf("h1"), WatchNotices.of(state(chores, habits = habits), listOf(tick!!), NoticeMemory(), now).single().choices.map { it.key })
        val done = habits.map { it.copy(done = true) }
        assertTrue(WatchNotices.of(state(chores, habits = done), emptyList(), NoticeMemory(), now).single().choices.isEmpty())
    }

    @Test
    fun `Keep playing and Stop go as 14_0's kinds by the session's start, and end the question here`() {
        val start = now - 3 * hour
        val ask = WatchPrompt(
            id = "still_playing:$start:$now", kind = WatchPromptKinds.STILL_PLAYING, postedAt = now, endsAt = now + hour,
            steps = listOf(WatchPromptStep(title = "Still playing Hades?", choices = listOf(
                WatchChoice("keep", "Keep playing", WatchChoiceSends.KEEP_PLAYING, "$start"),
                WatchChoice("stop", "Stop", WatchChoiceSends.GAME_STOP, "$start")
            )))
        )
        val notice = WatchNotices.of(state(ask), emptyList(), NoticeMemory(), now).single()

        assertEquals(WatchAction.KeepPlaying("k1", now, startedAt = start), NoticeActions.choice(notice, notice.choices[0], "k1", now))
        assertEquals(WatchAction.StopGame("s1", now, startedAt = start), NoticeActions.choice(notice, notice.choices[1], "s1", now))
        assertEquals(setOf(ask.id), NoticeActions.remember(NoticeMemory(), notice, notice.choices[0], "k1").handled)
        assertNull(NoticeActions.choice(notice, WatchChoice("x", "x", WatchChoiceSends.GAME_STOP, "soon"), "s2", now))
        assertNull(NoticeActions.choice(notice, WatchChoice("y", "y", "a_kind_from_later", ""), "s3", now))
        assertEquals(NoticeChannel.STILL_PLAYING, NoticeChannel.of(notice.kind))
        assertEquals(NoticeChannel.REMINDERS, NoticeChannel.of("a_kind_from_later"))
    }

    @Test
    fun `the memory round-trips, and anything unreadable reads as nothing done here`() {
        val memory = NoticeMemory().handle("vault_reminder:2026-12-17").answer(checkIn.id, WatchPromptKinds.STEP_MOOD, "a1")

        assertEquals(memory, NoticeMemory.decode(NoticeMemory.encode(memory)))
        assertEquals(NoticeMemory(), NoticeMemory.decode("{not json"))
        assertEquals(NoticeMemory(), NoticeMemory.decode("""{"v":2,"handled":["x"]}"""))
        assertEquals(NoticeMemory(), NoticeMemory.decode(null))
    }
}
