package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodEnergy
import cloud.wafflecommons.pixelbrainreader.data.mood.MoodQuadrant
import cloud.wafflecommons.pixelbrainreader.data.utils.DailyMarkdownParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class DayDocumentTest {

    private val day = LocalDate.of(2026, 11, 12)

    private fun moment(text: String, eventId: String? = null) =
        TimelineEntryEntity(date = day, time = LocalTime.of(9, 0), content = text, googleEventId = eventId)

    private fun task(label: String, taskId: String? = null) =
        DailyTaskEntity(scheduledDate = day.toString(), label = label, googleTaskId = taskId)

    private val workNotes = setOf("sprint review")
    private val isWorkLink: (String) -> Boolean = { target ->
        target.startsWith("30_Work/") || target.lowercase() in workNotes
    }

    @Test
    fun `the note keeps the owner's writing, never Google's rows nor a line linking a work note`() {
        val parsed = DailyMarkdownParser.ParsedDaily(
            timeline = listOf(
                moment("Walk by the river"),
                moment("[Calendar] Team sync", eventId = "evt-1"),
                moment("📝 Compte rendu → [[Sprint review]]"),
                moment("Read [the plan](30_Work/Plan.md)")
            ),
            tasks = listOf(task("Water the plants"), task("Pay the bill", taskId = "gt-1"), task("Prepare [[30_Work/Deck]]")),
            ideas = "A garden bench\nSee [[30_Work/Roadmap|roadmap]]",
            notes = "Slept well",
            scraps = listOf("Call the vet"),
            gratitude = listOf("Sunny morning"),
            mantra = "Breathe"
        )

        val note = DayDocument.noteOf(parsed, isWorkLink)

        assertEquals(listOf("Walk by the river"), note.moments)
        assertEquals(listOf("Water the plants"), note.tasks)
        assertEquals("A garden bench", note.ideas)
        assertEquals("Slept well", note.notes)
        assertEquals(listOf("Call the vet"), note.scraps)
        assertEquals(listOf("Sunny morning"), note.gratitude)
    }

    @Test
    fun `a calendar row burned before the markers existed is Google's, a later one the owner's`() {
        fun parsedOn(date: LocalDate) = DailyMarkdownParser.ParsedDaily(
            timeline = listOf(
                TimelineEntryEntity(date = date, time = LocalTime.of(9, 30), content = "[Work] Sprint planning"),
                TimelineEntryEntity(date = date, time = LocalTime.of(12, 0), content = "[[Garden]] weeding"),
                TimelineEntryEntity(date = date, time = LocalTime.of(18, 0), content = "[Soup](Recipes/Soup.md) for dinner")
            ),
            tasks = emptyList(), ideas = "", notes = "", scraps = emptyList(), gratitude = emptyList()
        )

        val before = DayDocument.noteOf(parsedOn(LocalDate.of(2026, 6, 10)), isWorkLink)
        assertEquals(listOf("[[Garden]] weeding", "[Soup](Recipes/Soup.md) for dinner"), before.moments)
        // The day's line and its document follow the note: the meeting is in neither.
        assertEquals("Garden weeding", DayLine.highlight(DayFacts(LocalDate.of(2026, 6, 10), note = before), hideHealth = false))
        assertFalse(DayDocument.body(DayFacts(LocalDate.of(2026, 6, 10), note = before)).contains("Sprint planning"))

        val later = DayDocument.noteOf(parsedOn(DayDocument.MARKERS_FROM), isWorkLink)
        assertEquals("[Work] Sprint planning", later.moments.first())
    }

    @Test
    fun `the facts are words and bands, never figures nor the date`() {
        val facts = DayFacts(
            day = day,
            moodAverage = 3.8,
            moodTags = listOf("hiking", "family"),
            sleepMinutes = 7 * 60 + 20,
            steps = 13_400,
            games = listOf(DayGame("Starfall Odyssey", 95), DayGame("Pixel Farm", 40))
        )

        val header = DayDocument.header(facts)

        assertEquals(
            "Humeur de la journée : bonne. Tags : hiking, family. Sommeil : nuit correcte. " +
                "Activité : journée très active. Jeu vidéo : Starfall Odyssey, Pixel Farm (longue session).",
            header
        )
        val text = DayDocument.passages(facts).joinToString(" ")
        assertFalse(text.contains("2026"))
        assertFalse(text.contains("12"))
    }

    @Test
    fun `the facts name the day on the Mood Meter in the owner's French words (MM5, Q18)`() {
        val facts = DayFacts(
            day = day,
            moodAverage = 3.8,
            moodQuadrant = MoodQuadrant.CALM,
            moodEnergies = listOf(MoodEnergy.LOW, MoodEnergy.MEDIUM),
            // The words as the reader resolved them (15.0's MW): nouns, which agree with nothing, each once.
            moodWords = listOf("détente", "gratitude", "détente"),
            moodTags = listOf("hiking")
        )
        assertEquals(
            "Humeur de la journée : bonne. Quadrant : Calme. Énergie : basse, moyenne. " +
                "Ressentis : détente, gratitude. Tags : hiking.",
            DayDocument.header(facts)
        )
        // The Mood Meter in the facts embeds every day again, once.
        assertEquals("days-v3", DayDocument.VERSION)
    }

    @Test
    fun `the facts name six words at most, and a day off the Meter reads as before`() {
        val many = listOf("enthousiasme", "motivation", "fierté", "bonheur", "concentration", "inspiration", "détente", "contentement")
        val header = DayDocument.header(DayFacts(day = day, moodAverage = 4.6, moodQuadrant = MoodQuadrant.CHARGED, moodWords = many))
        assertTrue(header, header.contains("Ressentis : enthousiasme, motivation, fierté, bonheur, concentration, inspiration."))
        assertFalse(header.contains("détente"))
        assertEquals(
            "Humeur de la journée : bonne.",
            DayDocument.header(DayFacts(day = day, moodAverage = 3.8))
        )
    }

    @Test
    fun `mood words and bands follow the faces' thresholds`() {
        assertEquals("très mauvaise", DayDocument.moodWord(1.5))
        assertEquals("mauvaise", DayDocument.moodWord(2.0))
        assertEquals("moyenne", DayDocument.moodWord(3.0))
        assertEquals("bonne", DayDocument.moodWord(4.0))
        assertEquals("excellente", DayDocument.moodWord(4.5))
        assertEquals("nuit courte", DayDocument.sleepWords(5 * 60))
        assertEquals("longue nuit", DayDocument.sleepWords(8 * 60))
        assertEquals("journée très peu active", DayDocument.stepsWords(2_000))
        assertEquals("journée peu active", DayDocument.stepsWords(5_000))
        assertEquals("journée active", DayDocument.stepsWords(9_000))
    }

    @Test
    fun `the facts come first, then the writing in slices, four passages at most`() {
        val long = (1..120).joinToString(" ") { "moment$it" }
        val facts = DayFacts(
            day = day,
            note = DayNote(moments = listOf(long, long), notes = long),
            moodAverage = 4.0,
            moodNotes = listOf("Calm evening")
        )

        val passages = DayDocument.passages(facts)

        assertEquals(DayDocument.MAX_PASSAGES, passages.size)
        assertTrue(passages[0].startsWith("Humeur de la journée"))
        assertTrue(passages[1].startsWith("Moments : moment1 "))
        assertTrue(passages.all { it.length <= DayDocument.SLICE_CHARS })
    }

    @Test
    fun `a day without facts starts with its writing, and a day of nothing has no passage`() {
        val written = DayFacts(day = day, note = DayNote(gratitude = listOf("Tea with a friend")))
        assertEquals(listOf("Gratitude : Tea with a friend"), DayDocument.passages(written))
        assertEquals(emptyList<String>(), DayDocument.passages(DayFacts(day = day)))
    }

    @Test
    fun `a night alone is nothing to compare`() {
        assertFalse(DayDocument.hasSubstance(DayFacts(day = day, sleepMinutes = 480, steps = 900)))
        assertTrue(DayDocument.hasSubstance(DayFacts(day = day, moodAverage = 3.0)))
        assertTrue(DayDocument.hasSubstance(DayFacts(day = day, games = listOf(DayGame("Pixel Farm", 20)))))
        assertTrue(DayDocument.hasSubstance(DayFacts(day = day, note = DayNote(scraps = listOf("Buy seeds")))))
    }

    @Test
    fun `the signature follows the passages and their version`() {
        val facts = DayFacts(day = day, moodAverage = 3.0, note = DayNote(moments = listOf("Market")))
        val same = DayDocument.signature(DayDocument.passages(facts))
        assertEquals(same, DayDocument.signature(DayDocument.passages(facts.copy(moodAverage = 3.1))))
        assertNotEquals(same, DayDocument.signature(DayDocument.passages(facts.copy(moodAverage = 4.5))))
        assertNotEquals(same, DayDocument.signature(DayDocument.passages(facts.copy(note = DayNote(moments = listOf("Market", "Bakery"))))))
        assertEquals(64, same.length)
    }

    @Test
    fun `the signature carries the embedder's version, so a new model embeds every day again`() {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update(DayDocument.VERSION.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
        digest.update(cloud.wafflecommons.pixelbrainreader.data.ai.VectorSearchEngine.EMBEDDER_SCHEMA_VERSION.toByteArray(Charsets.UTF_8))
        digest.update(0.toByte())
        digest.update("Market".toByteArray(Charsets.UTF_8))
        assertEquals(java.util.HexFormat.of().formatHex(digest.digest()), DayDocument.signature(listOf("Market")))
    }

    @Test
    fun `private notes become at most two passages of their own`() {
        val text = (1..400).joinToString(" ") { "pensée$it" }
        val passages = DayDocument.privatePassages(listOf(text))
        assertEquals(DayDocument.MAX_PRIVATE_PASSAGES, passages.size)
        assertTrue(passages[0].startsWith("Notes privées : "))
        assertEquals(emptyList<String>(), DayDocument.privatePassages(listOf("  ")))
    }

    @Test
    fun `only a daily note's path names a day`() {
        assertEquals(day, DayDocument.dayOf("10_Journal/2026-11-12.md"))
        assertEquals("10_Journal/2026-11-12.md", DayDocument.notePath(day))
        assertNull(DayDocument.dayOf("10_Journal/Weekly/2026-W46.md"))
        assertNull(DayDocument.dayOf("00_Inbox/2026-11-12.md"))
        assertNull(DayDocument.dayOf("10_Journal/2026-13-40.md"))
        // DA (15.0): an archived daily note names its day too.
        assertEquals(LocalDate.of(2025, 10, 18), DayDocument.dayOf("90_Archives/91_Journal/2025/10/2025-10-18.md"))
    }

    @Test
    fun `a day's facts carry its note's real path, the live one by default`() {
        assertEquals("10_Journal/2026-11-12.md", DayFacts(day).path)
        val archived = DayFacts(day, moodAverage = 4.0, path = "90_Archives/91_Journal/2026/11/2026-11-12.md")
        assertEquals(archived.path, archived.withoutMoodAndHealth().path)
    }

    @Test
    fun `link targets are read from wiki and markdown links`() {
        assertEquals(
            listOf("Plan", "30_Work/Deck", "30_Work/My Plan.md"),
            DayDocument.linkTargets("See [[Plan#Goals]], [[30_Work/Deck|deck]] and [this](30_Work/My%20Plan.md)")
        )
    }
}
