package cloud.wafflecommons.pixelbrainreader.data.wear

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppliedIdsTest {

    private val now = 1_797_000_000_000L
    private val day = 24 * 3_600_000L

    @Test
    fun `an id added is found, another isn't`() {
        val raw = AppliedIds.add(null, "a1", now)

        assertTrue(AppliedIds.contains(raw, "a1"))
        assertFalse(AppliedIds.contains(raw, "a2"))
        assertFalse(AppliedIds.contains(null, "a1"))
        assertFalse(AppliedIds.contains("", "a1"))
    }

    @Test
    fun `the ids keep the order they were applied in, an id once`() {
        var raw: String? = null
        raw = AppliedIds.add(raw, "a1", now)
        raw = AppliedIds.add(raw, "a2", now + 1)
        raw = AppliedIds.add(raw, "a1", now + 2)

        assertEquals(listOf(AppliedIds.Entry("a2", now + 1), AppliedIds.Entry("a1", now + 2)), AppliedIds.parse(raw))
    }

    @Test
    fun `only the last ids are kept`() {
        var raw: String? = null
        repeat(AppliedIds.MAX_IDS + 20) { raw = AppliedIds.add(raw, "id$it", now + it) }

        val entries = AppliedIds.parse(raw)
        assertEquals(AppliedIds.MAX_IDS, entries.size)
        assertEquals("id20", entries.first().id)
        assertFalse(AppliedIds.contains(raw, "id19"))
        assertTrue(AppliedIds.contains(raw, "id${AppliedIds.MAX_IDS + 19}"))
    }

    @Test
    fun `an id older than two weeks goes at the next add`() {
        val old = AppliedIds.encode(listOf(AppliedIds.Entry("old", now - 15 * day), AppliedIds.Entry("recent", now - 13 * day)))

        val raw = AppliedIds.add(old, "new", now)

        assertEquals(listOf("recent", "new"), AppliedIds.parse(raw).map { it.id })
    }

    @Test
    fun `an id stamped after now, by a clock set back since, stays`() {
        val ahead = AppliedIds.encode(listOf(AppliedIds.Entry("ahead", now + 3 * day)))

        assertEquals(listOf("ahead", "new"), AppliedIds.parse(AppliedIds.add(ahead, "new", now)).map { it.id })
    }

    @Test
    fun `a line that doesn't read is skipped`() {
        val raw = "a1|5\ngarbage\n|7\nbad id|8\na2|x\na3|9"

        assertEquals(listOf(AppliedIds.Entry("a1", 5), AppliedIds.Entry("a3", 9)), AppliedIds.parse(raw))
    }

    @Test
    fun `entries survive their encoding`() {
        val entries = listOf(
            AppliedIds.Entry("6b1f0c1e-0000-4000-8000-000000000001", now),
            AppliedIds.Entry("a_2", now + 1),
            AppliedIds.Entry("a3", now + 2, ref = "2026-12-12/c0ffee01")
        )

        assertEquals(entries, AppliedIds.parse(AppliedIds.encode(entries)))
    }

    @Test
    fun `a check-in's line keeps what it wrote, a line without one still reads`() {
        var raw: String? = "a0|${now - 1}"
        raw = AppliedIds.add(raw, "a1", now, ref = "2026-12-12/c0ffee01")
        raw = AppliedIds.add(raw, "a2", now + 1)

        assertEquals("2026-12-12/c0ffee01", AppliedIds.refOf(raw, "a1"))
        assertNull(AppliedIds.refOf(raw, "a2"))
        assertNull(AppliedIds.refOf(raw, "a0"))
        assertNull(AppliedIds.refOf(raw, "a3"))
        assertEquals(listOf("a0", "a1", "a2"), AppliedIds.parse(raw).map { it.id })
    }

    @Test
    fun `a ref is read whole, a bar included, and one with a line break isn't kept`() {
        val raw = AppliedIds.add(null, "a1", now, ref = "2026-12-12/odd|id")
        assertEquals("2026-12-12/odd|id", AppliedIds.refOf(raw, "a1"))

        val broken = AppliedIds.add(raw, "a2", now + 1, ref = "2026-12-12/x\ny|9")
        assertEquals(listOf("a1", "a2"), AppliedIds.parse(broken).map { it.id })
        assertNull(AppliedIds.refOf(broken, "a2"))
    }
}
