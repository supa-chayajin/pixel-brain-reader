package cloud.wafflecommons.pixelbrainreader.data.mood

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 15.0's MW: the Mood Meter's words as the owner sets them, and the file that keeps them. */
class MeterWordsTest {

    private val words = MeterWords.BUILT_IN

    private fun done(edit: MeterWordEdit): MeterWords = (edit as MeterWordEdit.Done).words

    private fun outcome(edit: MeterWordEdit): MeterWordSave = (edit as MeterWordEdit.NoChange).outcome

    @Test
    fun `a rename keeps the key, so past check-ins show the new word, which the AI reads as typed`() {
        val renamed = done(MeterWordEdits.rename(words, "excited", " Enthousiaste "))

        assertEquals(MoodFeeling("excited", "Enthousiaste", "Enthousiaste", MoodQuadrant.CHARGED), renamed.slots[0])
        assertEquals(listOf("Enthousiaste", "Proud"), renamed.labels(listOf("excited", "proud")))
        assertEquals(listOf("Enthousiaste", "fierté"), renamed.nouns(listOf("Excited", "proud")))
        assertFalse(renamed.isBuiltIn(0))
        // Renamed back to the built-in word, it is the built-in word again, French noun included.
        val back = done(MeterWordEdits.rename(renamed, "excited", "Excited"))
        assertEquals(MeterWords.BUILT_IN, back)
        assertEquals(listOf("enthousiasme"), back.nouns(listOf("excited")))
    }

    @Test
    fun `a replace gives the new word its own key, and past check-ins keep the word they named`() {
        val replaced = done(MeterWordEdits.replace(words, "motivated", "Driven"))
        val driven = replaced.slots[1]

        assertEquals(MoodFeeling("driven", "Driven", "Driven", MoodQuadrant.CHARGED), driven)
        assertEquals(listOf("excited", "driven", "proud", "happy", "focused", "inspired"), replaced.of(MoodQuadrant.CHARGED).map { it.key })
        // A built-in word stays known without being retired.
        assertTrue(replaced.retired.isEmpty())
        assertEquals("Motivated", replaced.byKey("motivated")?.label)
        // A typed word replaced in turn is retired, so its past check-ins keep it.
        val again = done(MeterWordEdits.replace(replaced, "motivated", "Hopeful"))
        assertEquals(listOf(driven), again.retired)
        assertEquals(listOf("Driven", "Hopeful", "Motivated"), again.labels(listOf("driven", "hopeful", "motivated")))
        // A renamed built-in word, replaced, is retired under the name its check-ins show.
        val proudGone = done(MeterWordEdits.replace(done(MeterWordEdits.rename(words, "proud", "Fier")), "proud", "Grand"))
        assertEquals(listOf(MoodFeeling("proud", "Fier", "Fier", MoodQuadrant.CHARGED)), proudGone.retired)
        assertEquals("Fier", proudGone.byKey("proud")?.label)
    }

    @Test
    fun `a new word's key keeps its letters and never takes a key in use`() {
        assertEquals("épuisé", MeterWordEdits.freshKey("Épuisé", emptySet()))
        assertEquals("à-plat", MeterWordEdits.freshKey("  À   plat! ", emptySet()))
        assertEquals("word", MeterWordEdits.freshKey("🙂", emptySet()))
        assertEquals("happy-3", MeterWordEdits.freshKey("Happy", setOf("happy", "happy-2")))
        // Through replace: "Happy" is offered no more, but its built-in key still names past check-ins.
        val noHappy = done(MeterWordEdits.replace(words, "happy", "Joyful"))
        val happyAgain = done(MeterWordEdits.replace(noHappy, "melancholic", "Happy"))
        assertEquals("happy-2", happyAgain.slots[23].key)
        assertEquals(MoodQuadrant.CHARGED, happyAgain.byKey("happy")?.quadrant)
        assertEquals(MoodQuadrant.DRAINED, happyAgain.byKey("happy-2")?.quadrant)
    }

    @Test
    fun `put back brings the built-in word back, a replacement retired and a rename undone`() {
        val back = done(MeterWordEdits.restore(done(MeterWordEdits.replace(words, "cozy", "Snug")), "cozy"))
        assertEquals(MoodFeelings.ALL, back.slots)
        assertEquals(listOf(MoodFeeling("snug", "Snug", "Snug", MoodQuadrant.CALM)), back.retired)

        val renamed = done(MeterWordEdits.rename(words, "cozy", "Douillet"))
        assertEquals(MeterWords.BUILT_IN, done(MeterWordEdits.restore(renamed, "cozy")))
        // A rename replaced, then put back: the built-in word under its own name, its key no longer retired.
        val replaced = done(MeterWordEdits.replace(renamed, "cozy", "Snug"))
        assertEquals("Douillet", replaced.byKey("cozy")?.label)
        val restored = done(MeterWordEdits.restore(replaced, "cozy"))
        assertEquals("Cozy", restored.byKey("cozy")?.label)
        assertEquals(listOf("snug"), restored.retired.map { it.key })
        assertEquals(MeterWordSave.UNCHANGED, outcome(MeterWordEdits.restore(words, "cozy")))
    }

    @Test
    fun `a word is refused blank, too long, or when another slot offers it`() {
        assertEquals(MeterWordSave.BLANK, outcome(MeterWordEdits.rename(words, "down", "   ")))
        assertEquals(MeterWordSave.TOO_LONG, outcome(MeterWordEdits.replace(words, "down", "a".repeat(MeterWords.MAX_LENGTH + 1))))
        assertEquals(MeterWordSave.TAKEN, outcome(MeterWordEdits.rename(words, "down", "proud")))
        assertEquals(MeterWordSave.UNCHANGED, outcome(MeterWordEdits.replace(words, "down", " Down ")))
        assertEquals(MeterWordSave.REFUSED, outcome(MeterWordEdits.rename(words, "zesty", "Zesty")))
        // Its own word in another case is a rename, not a clash; a line break and tabs are dropped.
        assertEquals("DOWN", done(MeterWordEdits.rename(words, "down", "DOWN")).slots[19].label)
        assertEquals("Tired out", MeterWords.cleanLabel(" Tired \t  out\n"))
    }

    @Test
    fun `the file keeps only what differs, and reads back the same words`() {
        val irritated = done(MeterWordEdits.replace(words, "angry", "Irritated"))
        val changed = done(MeterWordEdits.rename(done(MeterWordEdits.replace(irritated, "angry", "Furious")), "excited", "Pumped"))

        val file = MeterWords.toFile(changed)

        assertEquals(listOf(MeterSlotEntry("excited", "excited", "Pumped"), MeterSlotEntry("angry", "furious", "Furious")), file.slots)
        assertEquals(listOf(MeterWordEntry("irritated", "Irritated", "tense")), file.retired)
        assertEquals(changed, MeterWords.from(file))
        assertEquals(MeterWordsFile(), MeterWords.toFile(MeterWords.BUILT_IN))
    }

    @Test
    fun `a file edited by hand reads safely`() {
        val read = MeterWords.from(
            MeterWordsFile(
                slots = listOf(
                    MeterSlotEntry("Excited", " Pumped ", "Pumped"),
                    MeterSlotEntry("excited", "other", "A second entry for the slot"),
                    MeterSlotEntry("proud", "happy", "Another slot's built-in key"),
                    MeterSlotEntry("focused", "pumped", "A key taken"),
                    MeterSlotEntry("relaxed", "relaxed", "Relaxed"),
                    MeterSlotEntry("calm", "x", "Not a slot"),
                    MeterSlotEntry("down", "", "No key")
                ),
                retired = listOf(
                    MeterWordEntry("pumped", "Offered", "charged"),
                    MeterWordEntry("gone", "Gone", "sideways"),
                    MeterWordEntry("bygone", "Bygone", "calm"),
                    MeterWordEntry("bygone", "Twice", "calm")
                )
            )
        )

        assertEquals(MoodFeeling("pumped", "Pumped", "Pumped", MoodQuadrant.CHARGED), read.slots[0])
        assertEquals(MoodFeelings.ALL.drop(1), read.slots.drop(1))
        assertEquals(listOf(MoodFeeling("bygone", "Bygone", "Bygone", MoodQuadrant.CALM)), read.retired)
    }
}
