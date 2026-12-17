package cloud.wafflecommons.pixelbrainreader.data.days

import cloud.wafflecommons.pixelbrainreader.data.ai.EmbedderUnavailableException
import cloud.wafflecommons.pixelbrainreader.data.ai.RunBudget
import kotlinx.coroutines.CancellationException
import java.time.LocalDate

/** What the day indexer reads (Days like this, 13.6, SB4); faked in tests. */
interface DayFactsSource {
    /** Every day before [today] with a daily note, live or archived (DA, 15.0), newest first, with its facts (never a private text). */
    suspend fun pastDays(today: LocalDate): List<DayFacts>

    /** The owner's "Private notes in AI answers" switch (settled decision #20). */
    suspend fun privateSwitchOn(): Boolean

    /**
     * Each day's private notes' stamp (their names, sizes and times): it changes when one of them
     * does. Listing them needs no password.
     */
    suspend fun privateStamps(): Map<LocalDate, String>

    /** The day's private notes' text, decrypted now; null while the journal is locked or one doesn't open. */
    suspend fun privateTexts(day: LocalDate): List<String>?
}

/** Where the days' vectors are kept: Room's `day_vectors`, a map in tests. */
interface DayVectorStore {
    suspend fun signatures(): Map<Pair<LocalDate, DayVariant>, String>
    suspend fun put(day: LocalDate, variant: DayVariant, vector: FloatArray, signature: String)
    suspend fun delete(day: LocalDate, variant: DayVariant)
    suspend fun deleteVariant(variant: DayVariant)
}

/**
 * Embeds the past days (Days like this, 13.6, SB4) in the indexing worker's budgeted runs, after the
 * notes. Newest day first, each day kept as soon as it is embedded, so a run that stops loses one day
 * at most and the next run carries on; a day whose signature didn't change costs no model time.
 *
 * Today is never stored (settled decision #3). Private notes: with the switch off, every private
 * vector is dropped; with it on, a day's private variant is embedded only while the journal is
 * unlocked (settled decision #21), and dropped when its notes changed while it was locked or are gone.
 * [embed] failing with the model unavailable stops the run (the worker reports it); a passage it
 * rejects is left out (the day's vector is the mean of the others; with none, it is tried again on
 * the next run).
 */
class DayIndexer(
    private val source: DayFactsSource,
    private val store: DayVectorStore,
    private val embed: suspend (String) -> FloatArray
) {
    data class Tally(val days: Int, val embedded: Int, val removed: Int, val stopped: Boolean)

    suspend fun run(today: LocalDate, budget: RunBudget): Tally {
        val switchOn = source.privateSwitchOn()
        if (!switchOn) store.deleteVariant(DayVariant.WITH_PRIVATE)
        val days = source.pastDays(today).filter { it.day.isBefore(today) }
        val stored = store.signatures().toMutableMap()
        var removed = 0

        // Gone days, and anything dated today or later (a clock set back): out.
        val wanted = days.mapTo(HashSet()) { it.day }
        stored.keys.filter { (day, _) -> day !in wanted || !day.isBefore(today) }.forEach { key ->
            store.delete(key.first, key.second)
            stored.remove(key)
            removed++
        }

        val stamps = if (switchOn) source.privateStamps() else emptyMap()
        var embedded = 0
        for (facts in days) {
            if (budget.exhausted()) return Tally(days.size, embedded, removed, stopped = true)
            val cache = HashMap<String, FloatArray>()
            // A passage the model rejects is left out, the day averaged over the rest (as a note's
            // passage is): retried on every run, it would keep every older day out for good.
            suspend fun vectorOf(passages: List<String>): FloatArray? =
                DayRanking.meanVector(passages.mapNotNull { passage -> cache[passage] ?: embedOrSkip(passage)?.also { cache[passage] = it } })

            val passages = DayDocument.passages(facts)
            val publicKey = facts.day to DayVariant.PUBLIC
            val signature = DayDocument.signature(passages)
            if (passages.isEmpty()) {
                if (stored.remove(publicKey) != null) {
                    store.delete(facts.day, DayVariant.PUBLIC)
                    removed++
                }
            } else if (stored[publicKey] != signature) {
                vectorOf(passages)?.let { vector ->
                    store.put(facts.day, DayVariant.PUBLIC, vector, signature)
                    embedded++
                }
            }

            if (!switchOn) continue
            val privateKey = facts.day to DayVariant.WITH_PRIVATE
            val stamp = stamps[facts.day]
            val privateSignature = stamp?.let { DayDocument.signature(listOf(signature, "private", it)) }
            if (privateSignature == null) {
                if (stored.remove(privateKey) != null) {
                    store.delete(facts.day, DayVariant.WITH_PRIVATE)
                    removed++
                }
                continue
            }
            if (stored[privateKey] == privateSignature) continue
            val own = source.privateTexts(facts.day)?.let(DayDocument::privatePassages).orEmpty()
            val vector = if (own.isEmpty()) null else vectorOf(passages + own)
            if (vector != null) {
                store.put(facts.day, DayVariant.WITH_PRIVATE, vector, privateSignature)
                embedded++
            } else if (stored.remove(privateKey) != null) {
                // Locked, or the notes don't open: an outdated private vector never stays.
                store.delete(facts.day, DayVariant.WITH_PRIVATE)
                removed++
            }
        }
        return Tally(days.size, embedded, removed, stopped = false)
    }

    /** The passage's vector; null when the model rejects it. Cancellation and an unavailable model still stop. */
    private suspend fun embedOrSkip(passage: String): FloatArray? = try {
        embed(passage)
    } catch (e: CancellationException) {
        throw e
    } catch (e: EmbedderUnavailableException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
