package cloud.wafflecommons.pixelbrainreader.wear.bridge

import cloud.wafflecommons.pixelbrainreader.bridge.WatchAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OutboxFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val now = 1_797_000_000_000L

    @Test
    fun `the outbox comes back as it was kept, actions and answers`() {
        val state = OutboxState(
            pending = listOf(
                WatchAction.LogMood(id = "m1", at = now, score = 4, energy = "low"),
                WatchAction.MoodDetails(id = "d1", at = now, checkIn = "m1", energy = "", feelings = listOf("content"), score = 4),
                WatchAction.StopFocus(id = "s2", at = now, startId = "s1")
            ),
            settled = listOf(Settled("s1", applied = true, at = now, kind = "focus_start"), Settled("x", applied = false, at = now - 1))
        )

        assertEquals(state, OutboxFile.decode(OutboxFile.encode(state)))
        // An answer kept by 14.0's watch app has no kind.
        val older = """{"v":1,"pending":[],"settled":[{"id":"s1","applied":true,"at":$now}]}"""
        assertEquals(listOf(Settled("s1", applied = true, at = now)), OutboxFile.decode(older)?.settled)
    }

    @Test
    fun `an action that can't be read is left out, the rest kept`() {
        val text = """{"v":1,"pending":["{\"v\":1,\"body\":{\"type\":\"teleport\",\"id\":\"z\",\"at\":1}}",""" +
            """"{\"v\":1,\"body\":{\"type\":\"task\",\"id\":\"t\",\"at\":5,\"taskId\":\"a\",\"done\":true}}",7],""" +
            """"settled":[{"id":"s","applied":true,"at":3},{"id":"broken"}]}"""

        val state = OutboxFile.decode(text)

        assertEquals(listOf(WatchAction.ToggleTask(id = "t", at = 5, taskId = "a", done = true)), state?.pending)
        assertEquals(listOf(Settled("s", applied = true, at = 3)), state?.settled)
    }

    @Test
    fun `a file that isn't an outbox reads as none`() {
        assertNull(OutboxFile.decode("not json"))
        assertNull(OutboxFile.decode("""{"v":2,"pending":[]}"""))
        assertNull(OutboxFile.decode("[]"))
    }

    @Test
    fun `a file is written whole, and an unreadable one set aside`() {
        val file = File(folder.root, "bridge/outbox.json")
        AtomicFiles.write(file, "first".encodeToByteArray())
        AtomicFiles.write(file, "second".encodeToByteArray())

        assertEquals("second", AtomicFiles.read(file)?.decodeToString())
        assertEquals(listOf("outbox.json"), file.parentFile?.list()?.toList())

        AtomicFiles.setAside(file)
        assertNull(AtomicFiles.read(file))
        assertEquals("second", AtomicFiles.read(File(folder.root, "bridge/outbox.json.bad"))?.decodeToString())
    }
}
