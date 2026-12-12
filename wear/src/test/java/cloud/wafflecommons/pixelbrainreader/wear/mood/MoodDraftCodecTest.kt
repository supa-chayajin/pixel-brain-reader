package cloud.wafflecommons.pixelbrainreader.wear.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoodDraftCodecTest {

    @Test
    fun `a draft comes back as it was saved`() {
        val draft = MoodDraft(
            checkIn = "0f8c2a4e-1b2d-4c5e-9f00-112233445566",
            score = 4,
            energy = "medium",
            pick = "calm",
            feelings = listOf("content", "relieved"),
            tags = listOf("walk"),
            energyTouched = true,
            pickTouched = true,
            feelingsTouched = true,
            tagsTouched = false,
            step = MoodStep.WORDS,
            sent = """{"v":1,"body":{"type":"mood_details"}}"""
        )

        assertEquals(draft, MoodDraftCodec.decode(MoodDraftCodec.encode(draft)))
        assertEquals(MoodDraft(), MoodDraftCodec.decode(MoodDraftCodec.encode(MoodDraft())))
    }

    @Test
    fun `nothing saved, or something unreadable, is no draft`() {
        assertNull(MoodDraftCodec.decode(null))
        assertNull(MoodDraftCodec.decode(""))
        assertNull(MoodDraftCodec.decode("{not json"))
    }

    @Test
    fun `an unknown page or a score out of range reads as none`() {
        val draft = MoodDraftCodec.decode("""{"checkIn":"c1","score":9,"step":"NOTE","feelings":[1,"calm"]}""")

        assertEquals("c1", draft?.checkIn)
        assertNull(draft?.score)
        assertEquals(MoodStep.FACE, draft?.step)
        assertEquals(listOf("calm"), draft?.feelings)
    }
}
