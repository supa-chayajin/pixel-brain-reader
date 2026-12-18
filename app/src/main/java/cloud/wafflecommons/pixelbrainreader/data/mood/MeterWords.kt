package cloud.wafflecommons.pixelbrainreader.data.mood

import kotlinx.serialization.Serializable
import java.util.Locale

/**
 * The Mood Meter's words as the owner set them (15.0's MW, the owner's answers of 18 December 2026).
 * Each of the 24 slots of [MoodFeelings.ALL] holds its built-in word or one the owner typed, and a
 * word no slot offers any more stays known while past check-ins name it ([retired]).
 *
 * A check-in stores a word's key. Renaming keeps the key: past check-ins show the new word and the
 * patterns count both as one. Replacing gives the slot a new key and retires the word it held: past
 * check-ins keep their word, and the new one starts its own count. An unchanged built-in word shows
 * in English and reads as its French noun for the AI; a changed one is shown and read as typed.
 */
data class MeterWords(
    /** The word each slot holds, slot for slot with [MoodFeelings.ALL]. */
    val slots: List<MoodFeeling> = MoodFeelings.ALL,
    /** Words no slot offers any more that past check-ins may name: a replaced typed or renamed word. */
    val retired: List<MoodFeeling> = emptyList()
) {
    // Offered first, then retired, then built in: a slot's word wins over an older one of its key.
    private val index: Map<String, MoodFeeling> by lazy {
        buildMap {
            MoodFeelings.ALL.forEach { put(it.key, it) }
            retired.forEach { put(it.key, it) }
            slots.forEach { put(it.key, it) }
        }
    }

    /** The word [key] names, case and surrounding spaces aside; null for one no word answers. */
    fun byKey(key: String?): MoodFeeling? = key?.let { index[key(it)] }

    /** A quadrant's six words, in their slots' order. */
    fun of(quadrant: MoodQuadrant): List<MoodFeeling> = slots.filter { it.quadrant == quadrant }

    /** The words a check-in offers: its quadrant's ([MoodMeter.quadrantOf]); none while it has none. */
    fun offered(quadrant: MoodQuadrant?): List<MoodFeeling> = quadrant?.let(::of).orEmpty()

    /**
     * What the screens show for a check-in's keys: each word's label, once (a desktop edit can write a
     * word twice, as "cozy" and "Cozy"); a key no word answers as written, so nothing vanishes.
     */
    fun labels(keys: List<String>): List<String> =
        keys.mapNotNull { key -> byKey(key)?.label ?: key.trim().takeIf { it.isNotEmpty() } }.distinct()

    /** What the AI and the vault's French notes read for a check-in's keys: known words only. */
    fun nouns(keys: List<String>): List<String> = keys.mapNotNull { byKey(it)?.noun }

    /** Whether [slot]'s word is its built-in one. */
    fun isBuiltIn(slot: Int): Boolean = slots[slot] == MoodFeelings.ALL[slot]

    companion object {
        /** The words as 14.x offered them. */
        val BUILT_IN = MeterWords()

        /** A typed word's longest length: the score words' (a watch chip holds two a row). */
        const val MAX_LENGTH = 20

        /** A word key as check-ins compare it: without the spaces around it, lowercased. */
        fun key(raw: String): String = raw.trim().lowercase(Locale.ROOT)

        /** The slot named by its built-in word's key; null for none. */
        fun slotOf(slot: String): Int? = MoodFeelings.ALL.indexOfFirst { it.key == key(slot) }.takeIf { it >= 0 }

        /** A typed word on one line, its spaces collapsed and control characters dropped; null when nothing is left. */
        fun cleanLabel(raw: String): String? =
            raw.filterNot { it.isISOControl() }.trim().split(WHITESPACE).joinToString(" ").takeIf { it.isNotEmpty() }

        /**
         * The words a file holds. A slot entry is ignored when blank, when its key is another slot's
         * built-in key or one an earlier slot took, or when it holds its own built-in word; a retired word
         * when blank, of a quadrant this version doesn't know, or offered by a slot.
         */
        fun from(file: MeterWordsFile): MeterWords {
            val builtInKeys = MoodFeelings.ALL.mapTo(HashSet()) { it.key }
            val bySlot = HashMap<String, MeterSlotEntry>()
            file.slots.forEach { bySlot.putIfAbsent(key(it.slot), it) }
            val used = HashSet<String>()
            val slots = MoodFeelings.ALL.map { builtIn ->
                val entry = bySlot[builtIn.key]
                val key = entry?.let { key(it.key) }.orEmpty()
                val label = entry?.let { cleanLabel(it.label)?.take(MAX_LENGTH)?.trim() }
                val word = when {
                    entry == null || key.isEmpty() || label == null -> builtIn
                    key in used || (key != builtIn.key && key in builtInKeys) -> builtIn
                    key == builtIn.key && label == builtIn.label -> builtIn
                    else -> MoodFeeling(key, label, label, builtIn.quadrant)
                }
                used += word.key
                word
            }
            val retired = LinkedHashMap<String, MoodFeeling>()
            file.retired.forEach { entry ->
                val key = key(entry.key)
                val label = cleanLabel(entry.label)?.take(MAX_LENGTH)?.trim() ?: return@forEach
                val quadrant = MoodQuadrant.fromKey(entry.quadrant) ?: return@forEach
                if (key.isEmpty() || key in used || key in retired) return@forEach
                retired[key] = MoodFeeling(key, label, label, quadrant)
            }
            return MeterWords(slots, retired.values.toList())
        }

        /** The file for [words]: the slots holding another word than their built-in one, and the retired words. */
        fun toFile(words: MeterWords): MeterWordsFile = MeterWordsFile(
            slots = MoodFeelings.ALL.zip(words.slots)
                .filter { (builtIn, word) -> word != builtIn }
                .map { (builtIn, word) -> MeterSlotEntry(builtIn.key, word.key, word.label) },
            retired = words.retired.map { MeterWordEntry(it.key, it.label, it.quadrant.key) }
        )

        private val WHITESPACE = Regex("\\s+")
    }
}

/**
 * `10_Journal/data/config/mood_meter_words.json` (15.0's MW), beside `mood_tags.json`: only what
 * differs from the built-in words, so a phone that never changed one writes no file.
 */
@Serializable
data class MeterWordsFile(
    val slots: List<MeterSlotEntry> = emptyList(),
    val retired: List<MeterWordEntry> = emptyList()
)

/** A slot holding another word than its built-in one: [slot] is the built-in word's key, [key] and [label] the word it holds. */
@Serializable
data class MeterSlotEntry(val slot: String = "", val key: String = "", val label: String = "")

/** A retired word: its key, its label and the quadrant it was offered in. */
@Serializable
data class MeterWordEntry(val key: String = "", val label: String = "", val quadrant: String = "")

/** What a change of the Mood Meter's words came to (15.0's MW). */
enum class MeterWordSave { SAVED, UNCHANGED, BLANK, TOO_LONG, TAKEN, REFUSED }

/** An edit's result: the words it gives, or why it gives none. */
sealed interface MeterWordEdit {
    data class Done(val words: MeterWords) : MeterWordEdit
    data class NoChange(val outcome: MeterWordSave) : MeterWordEdit
}

/** The changes Settings › Moods offers on a slot of the Mood Meter (15.0's MW), pure. */
object MeterWordEdits {

    /** [slot]'s word takes [text] and keeps its key: past check-ins show the new word. */
    fun rename(words: MeterWords, slot: String, text: String): MeterWordEdit {
        val i = MeterWords.slotOf(slot) ?: return MeterWordEdit.NoChange(MeterWordSave.REFUSED)
        val label = MeterWords.cleanLabel(text) ?: return MeterWordEdit.NoChange(MeterWordSave.BLANK)
        refusal(words, i, label)?.let { return MeterWordEdit.NoChange(it) }
        val current = words.slots[i]
        val builtIn = MoodFeelings.ALL[i]
        if (label == current.label) return MeterWordEdit.NoChange(MeterWordSave.UNCHANGED)
        val word = if (current.key == builtIn.key && label == builtIn.label) builtIn else MoodFeeling(current.key, label, label, builtIn.quadrant)
        return MeterWordEdit.Done(words.copy(slots = words.slots.replacedAt(i, word)))
    }

    /** [slot] takes [text] as a new word with a key of its own; the word it held is retired unless it was the built-in one. */
    fun replace(words: MeterWords, slot: String, text: String): MeterWordEdit {
        val i = MeterWords.slotOf(slot) ?: return MeterWordEdit.NoChange(MeterWordSave.REFUSED)
        val label = MeterWords.cleanLabel(text) ?: return MeterWordEdit.NoChange(MeterWordSave.BLANK)
        refusal(words, i, label)?.let { return MeterWordEdit.NoChange(it) }
        val current = words.slots[i]
        val builtIn = MoodFeelings.ALL[i]
        if (label == current.label) return MeterWordEdit.NoChange(MeterWordSave.UNCHANGED)
        val taken = buildSet {
            MoodFeelings.ALL.forEach { add(it.key) }
            words.slots.forEach { add(it.key) }
            words.retired.forEach { add(it.key) }
        }
        val word = MoodFeeling(freshKey(label, taken), label, label, builtIn.quadrant)
        val retired = if (current == builtIn) words.retired else words.retired.filterNot { it.key == current.key } + current
        return MeterWordEdit.Done(MeterWords(words.slots.replacedAt(i, word), retired))
    }

    /**
     * [slot] holds its built-in word again: a renamed one takes back its name (past check-ins follow, as
     * a rename does), a replacement is retired (past check-ins keep it).
     */
    fun restore(words: MeterWords, slot: String): MeterWordEdit {
        val i = MeterWords.slotOf(slot) ?: return MeterWordEdit.NoChange(MeterWordSave.REFUSED)
        val current = words.slots[i]
        val builtIn = MoodFeelings.ALL[i]
        if (current == builtIn) return MeterWordEdit.NoChange(MeterWordSave.UNCHANGED)
        val retired = (if (current.key == builtIn.key) words.retired else words.retired.filterNot { it.key == current.key } + current)
            .filterNot { it.key == builtIn.key }
        return MeterWordEdit.Done(MeterWords(words.slots.replacedAt(i, builtIn), retired))
    }

    /** A key for a new word: its letters and digits, words joined by "-", then "-2", "-3"… past any key in [taken]. */
    fun freshKey(label: String, taken: Set<String>): String {
        val base = slug(label).ifEmpty { "word" }
        if (base !in taken) return base
        var n = 2
        while ("$base-$n" in taken) n++
        return "$base-$n"
    }

    private fun slug(label: String): String {
        val out = StringBuilder()
        label.lowercase(Locale.ROOT).forEach { c ->
            when {
                c.isLetterOrDigit() -> out.append(c)
                (c.isWhitespace() || c == '-' || c == '_') && out.isNotEmpty() && out.last() != '-' -> out.append('-')
            }
        }
        return out.toString().trimEnd('-')
    }

    /** Why [label] can't be slot [i]'s word: too long, or already another slot's word (any case); null when it can. */
    private fun refusal(words: MeterWords, i: Int, label: String): MeterWordSave? = when {
        label.length > MeterWords.MAX_LENGTH -> MeterWordSave.TOO_LONG
        words.slots.withIndex().any { (j, word) -> j != i && word.label.equals(label, ignoreCase = true) } -> MeterWordSave.TAKEN
        else -> null
    }

    private fun List<MoodFeeling>.replacedAt(i: Int, word: MoodFeeling): List<MoodFeeling> =
        toMutableList().also { it[i] = word }
}
