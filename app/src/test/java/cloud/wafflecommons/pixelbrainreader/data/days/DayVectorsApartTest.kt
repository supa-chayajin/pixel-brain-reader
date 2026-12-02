package cloud.wafflecommons.pixelbrainreader.data.days

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * Days like this (13.6, SB4): the days' vectors live in a table of their own, read by Days like this
 * alone, so no note search (RAG, hybrid search, related while writing, the golden set, Connections)
 * can ever return a day. A new reader of the table is a decision: it joins this list on purpose.
 */
class DayVectorsApartTest {

    private val sourceRoot: File = listOf("src/main/java", "app/src/main/java")
        .map { File(it, "cloud/wafflecommons/pixelbrainreader") }
        .first { it.isDirectory }

    private val allowed = setOf(
        "data/days/DaysLikeRepository.kt",
        "data/days/RoomDayVectorStore.kt",
        "data/local/AppDatabase.kt",
        "data/local/dao/DayVectorDao.kt",
        "data/local/entity/DayVectorEntity.kt",
        "data/workers/IndexingWorker.kt",
        "di/DatabaseModule.kt"
    )

    private val needles = listOf("DayVectorDao", "day_vectors", "RoomDayVectorStore")

    @Test
    fun `only Days like this and the indexer touch the days' vectors`() {
        val touching = sourceRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                // Code only: a comment may name the table.
                file.readLines().map { it.trim() }
                    .filterNot { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") }
                    .any { line -> needles.any { line.contains(it) } }
            }
            .map { it.relativeTo(sourceRoot).invariantSeparatorsPath }
            .toSet()
        assertEquals(allowed, touching)
    }
}
