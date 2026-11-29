package cloud.wafflecommons.pixelbrainreader.data.mood

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The owner's words for the five scores (MD14, default 15), score 1 to 5. Kept on the device with
 * the faces (`GamificationPreferences`, `mood_score_words`), so a read-only device can change them.
 */
data class MoodScoreWords(val words: List<String>) {

    init {
        require(words.size == MoodEmojiSet.SCORES) { "Mood score words come in ${MoodEmojiSet.SCORES}, not ${words.size}" }
    }

    fun of(score: Int): String = words[score.coerceIn(1, MoodEmojiSet.SCORES) - 1]

    companion object {

        const val MAX_LENGTH = 20

        val DEFAULT = MoodScoreWords(listOf("Awful", "Bad", "Okay", "Good", "Great"))

        private val json = Json { ignoreUnknownKeys = true }
        private val serializer = ListSerializer(String.serializer())

        /**
         * The stored JSON array. Absent or unreadable, or a size other than 5: DEFAULT. Each word is
         * trimmed and cut at MAX_LENGTH; a blank one takes its default word.
         */
        fun decode(raw: String?): MoodScoreWords {
            if (raw.isNullOrBlank()) return DEFAULT
            val words = try {
                json.decodeFromString(serializer, raw)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return DEFAULT
            }
            return cleaned(words)
        }

        fun encode(words: MoodScoreWords): String = json.encodeToString(serializer, words.words)

        /** What the Settings dialog saves: typed words cleaned like decode. */
        fun cleaned(typed: List<String>): MoodScoreWords {
            if (typed.size != MoodEmojiSet.SCORES) return DEFAULT
            return MoodScoreWords(typed.mapIndexed { index, word -> cut(word.trim()).ifBlank { DEFAULT.words[index] } })
        }

        /** At most MAX_LENGTH characters, never splitting a face or a letter written as two chars. */
        private fun cut(word: String): String {
            if (word.length <= MAX_LENGTH) return word
            val end = if (word[MAX_LENGTH - 1].isHighSurrogate()) MAX_LENGTH - 1 else MAX_LENGTH
            return word.substring(0, end).trim()
        }
    }
}
