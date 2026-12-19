package cloud.wafflecommons.pixelbrainreader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.mockk
import io.mockk.verifySequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Room v36 → v37 (15.0's BM): the embeddings' (fileId, lastUpdated) index, created in place. Schemas
 * aren't exported (no MigrationTestHelper), so the SQL is held to the statement Room's generated
 * database writes for a fresh install, and the device check installs the new version over the old.
 */
class EmbeddingIndexMigrationTest {

    private val statement = "CREATE INDEX IF NOT EXISTS `index_embeddings_fileId_lastUpdated` ON `embeddings` (`fileId`, `lastUpdated`)"

    private val moduleRoot: File = listOf(File("."), File("app")).first { File(it, "src/main/java").isDirectory }

    @Test
    fun `36 to 37 creates the index and touches nothing else`() {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)

        AppDatabase.MIGRATION_36_37.migrate(db)

        verifySequence { db.execSQL(statement) }
        assertEquals(36, AppDatabase.MIGRATION_36_37.startVersion)
        assertEquals(37, AppDatabase.MIGRATION_36_37.endVersion)
    }

    @Test
    fun `the migration writes the index as a fresh install creates it`() {
        val entity = File(moduleRoot, "src/main/java/cloud/wafflecommons/pixelbrainreader/data/local/entity/EmbeddingEntity.kt").readText()
        assertTrue(entity.contains("Index(value = [\"fileId\", \"lastUpdated\"])"))

        val generated = File(moduleRoot, "build/generated/ksp/debug/kotlin/cloud/wafflecommons/pixelbrainreader/data/local/AppDatabase_Impl.kt")
        assertTrue("Room's generated database is there", generated.isFile)
        assertTrue(generated.readText().contains("execSQL(\"$statement\")"))
    }
}
