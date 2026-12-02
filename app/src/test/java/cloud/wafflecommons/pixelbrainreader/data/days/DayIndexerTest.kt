package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.EmbedderUnavailableException
import cloud.wafflecommons.pixelbrainreader.data.ai.RunBudget
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DayIndexerTest {

    private val today = LocalDate.of(2026, 12, 2)
    private val yesterday = today.minusDays(1)
    private val lastWeek = today.minusDays(7)

    private class FakeSource(
        var days: List<DayFacts>,
        var switchOn: Boolean = false,
        var stamps: Map<LocalDate, String> = emptyMap(),
        /** null: the journal is locked. */
        var texts: Map<LocalDate, List<String>>? = emptyMap()
    ) : DayFactsSource {
        val privateReads = mutableListOf<LocalDate>()
        override suspend fun pastDays(today: LocalDate) = days
        override suspend fun privateSwitchOn() = switchOn
        override suspend fun privateStamps() = stamps
        override suspend fun privateTexts(day: LocalDate): List<String>? {
            privateReads += day
            return texts?.get(day).orEmpty().takeIf { texts != null }
        }
    }

    private class FakeStore : DayVectorStore {
        val rows = mutableMapOf<Pair<LocalDate, DayVariant>, Pair<FloatArray, String>>()
        override suspend fun signatures() = rows.mapValues { it.value.second }
        override suspend fun put(day: LocalDate, variant: DayVariant, vector: FloatArray, signature: String) {
            rows[day to variant] = vector to signature
        }
        override suspend fun delete(day: LocalDate, variant: DayVariant) {
            rows.remove(day to variant)
        }
        override suspend fun deleteVariant(variant: DayVariant) {
            rows.keys.removeAll { it.second == variant }
        }
    }

    private val embedded = mutableListOf<String>()
    private val embed: suspend (String) -> FloatArray = { text ->
        embedded += text
        floatArrayOf(1f, text.length.toFloat())
    }

    private fun facts(day: LocalDate, moment: String) = DayFacts(day = day, note = DayNote(moments = listOf(moment)))
    private val forever = RunBudget(Long.MAX_VALUE)

    @Test
    fun `each past day is embedded once, and again only when its document changes`() = runTest {
        val source = FakeSource(listOf(facts(yesterday, "Market"), facts(lastWeek, "Lake")))
        val store = FakeStore()
        val indexer = DayIndexer(source, store, embed)

        val first = indexer.run(today, forever)
        assertEquals(2, first.embedded)
        assertFalse(first.stopped)
        assertEquals(setOf(yesterday to DayVariant.PUBLIC, lastWeek to DayVariant.PUBLIC), store.rows.keys)

        embedded.clear()
        assertEquals(0, indexer.run(today, forever).embedded)
        assertTrue(embedded.isEmpty())

        // A late mood on yesterday: yesterday only, again.
        source.days = listOf(facts(yesterday, "Market").copy(moodAverage = 4.5), facts(lastWeek, "Lake"))
        assertEquals(1, indexer.run(today, forever).embedded)
        assertTrue(embedded.any { it.startsWith("Humeur de la journée : excellente") })
    }

    @Test
    fun `today, later days and gone days never stay stored`() = runTest {
        val store = FakeStore()
        store.rows[today to DayVariant.PUBLIC] = floatArrayOf(1f) to "x"
        store.rows[today.plusDays(3) to DayVariant.PUBLIC] = floatArrayOf(1f) to "x"
        store.rows[today.minusDays(40) to DayVariant.PUBLIC] = floatArrayOf(1f) to "x"
        // A source that (wrongly) lists today: never embedded.
        val source = FakeSource(listOf(facts(today, "Now"), facts(yesterday, "Market")))

        val tally = DayIndexer(source, store, embed).run(today, forever)

        assertEquals(setOf(yesterday to DayVariant.PUBLIC), store.rows.keys)
        assertEquals(3, tally.removed)
        assertFalse(embedded.any { it.contains("Now") })
    }

    @Test
    fun `a day that holds nothing loses its vector`() = runTest {
        val store = FakeStore()
        store.rows[yesterday to DayVariant.PUBLIC] = floatArrayOf(1f) to "old"
        DayIndexer(FakeSource(listOf(DayFacts(day = yesterday))), store, embed).run(today, forever)
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun `a spent budget stops before the next day, keeping the days already embedded`() = runTest {
        var clock = 0L
        val budget = RunBudget(limitMs = 10) { clock }
        val store = FakeStore()
        val slowEmbed: suspend (String) -> FloatArray = { clock += 10; floatArrayOf(1f, 0f) }
        val tally = DayIndexer(FakeSource(listOf(facts(yesterday, "Market"), facts(lastWeek, "Lake"))), store, slowEmbed)
            .run(today, budget)
        assertTrue(tally.stopped)
        assertEquals(setOf(yesterday to DayVariant.PUBLIC), store.rows.keys)
    }

    @Test
    fun `with the switch off every private vector goes and no private note is read`() = runTest {
        val store = FakeStore()
        store.rows[lastWeek to DayVariant.WITH_PRIVATE] = floatArrayOf(1f) to "x"
        val source = FakeSource(listOf(facts(yesterday, "Market")), switchOn = false, stamps = mapOf(yesterday to "a"))
        DayIndexer(source, store, embed).run(today, forever)
        assertTrue(store.rows.keys.none { it.second == DayVariant.WITH_PRIVATE })
        assertTrue(source.privateReads.isEmpty())
    }

    @Test
    fun `with the switch on and the journal open, a day's private notes get their own vector`() = runTest {
        val store = FakeStore()
        val source = FakeSource(
            listOf(facts(yesterday, "Market"), facts(lastWeek, "Lake")),
            switchOn = true,
            stamps = mapOf(yesterday to "2026-12-01.md.enc:120:5"),
            texts = mapOf(yesterday to listOf("Une pensée"))
        )
        DayIndexer(source, store, embed).run(today, forever)

        assertTrue((yesterday to DayVariant.WITH_PRIVATE) in store.rows)
        assertNull(store.rows[lastWeek to DayVariant.WITH_PRIVATE])
        assertTrue(embedded.contains("Notes privées : Une pensée"))
        // The public passage was embedded once for both variants.
        assertEquals(1, embedded.count { it == "Moments : Market" })

        // Unchanged: nothing read, nothing embedded.
        embedded.clear()
        source.privateReads.clear()
        DayIndexer(source, store, embed).run(today, forever)
        assertTrue(embedded.isEmpty())
        assertTrue(source.privateReads.isEmpty())
    }

    @Test
    fun `a private note changed while the journal is locked drops the day's private vector`() = runTest {
        val store = FakeStore()
        val source = FakeSource(
            listOf(facts(yesterday, "Market")),
            switchOn = true,
            stamps = mapOf(yesterday to "v1"),
            texts = mapOf(yesterday to listOf("Une pensée"))
        )
        DayIndexer(source, store, embed).run(today, forever)
        assertTrue((yesterday to DayVariant.WITH_PRIVATE) in store.rows)

        source.stamps = mapOf(yesterday to "v2")
        source.texts = null
        DayIndexer(source, store, embed).run(today, forever)
        assertNull(store.rows[yesterday to DayVariant.WITH_PRIVATE])
        assertTrue((yesterday to DayVariant.PUBLIC) in store.rows)

        // Locked but unchanged: kept.
        source.texts = mapOf(yesterday to listOf("Une pensée"))
        DayIndexer(source, store, embed).run(today, forever)
        source.texts = null
        DayIndexer(source, store, embed).run(today, forever)
        assertTrue((yesterday to DayVariant.WITH_PRIVATE) in store.rows)
    }

    @Test
    fun `a passage the model rejects is left out, and the older days still get their vector`() = runTest {
        val rejecting: suspend (String) -> FloatArray = { text ->
            if (text.contains("Broken")) throw IllegalArgumentException("the tokenizer refused it")
            embedded += text
            floatArrayOf(1f, text.length.toFloat())
        }
        val source = FakeSource(
            listOf(facts(yesterday, "Broken").copy(moodAverage = 4.0), facts(lastWeek, "Lake"))
        )
        val store = FakeStore()

        val tally = DayIndexer(source, store, rejecting).run(today, forever)

        // Yesterday keeps its facts' passage alone; last week is embedded all the same.
        assertEquals(2, tally.embedded)
        assertEquals(setOf(yesterday to DayVariant.PUBLIC, lastWeek to DayVariant.PUBLIC), store.rows.keys)
        assertTrue(embedded.none { it.contains("Broken") })
    }

    @Test(expected = EmbedderUnavailableException::class)
    fun `the model failing to start stops the run`() = runTest {
        val failing: suspend (String) -> FloatArray = { throw EmbedderUnavailableException("no model") }
        DayIndexer(FakeSource(listOf(facts(yesterday, "Market"))), FakeStore(), failing).run(today, forever)
    }
}
