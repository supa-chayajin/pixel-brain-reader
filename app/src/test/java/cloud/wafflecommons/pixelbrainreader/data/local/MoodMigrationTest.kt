package cloud.wafflecommons.pixelbrainreader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.mockk
import io.mockk.verifySequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Room v33 → v34 (13.5, MD5): the moods table rebuilt with its new key, in place. Schemas aren't
 * exported (no MigrationTestHelper), so the SQL is pinned here as Room writes it for MoodEntity,
 * and the device check installs 13.5 over 13.4 (a chat marker row survives).
 */
class MoodMigrationTest {

    private val sourceRoot: File = listOf("src/main/java", "app/src/main/java")
        .map { File(it, "cloud/wafflecommons/pixelbrainreader") }
        .first { it.isDirectory }

    @Test
    fun `33 to 34 rebuilds the moods table with its new key and index`() {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)

        AppDatabase.MIGRATION_33_34.migrate(db)

        verifySequence {
            db.execSQL("DROP TABLE IF EXISTS `moods`")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `moods` (`timestamp` INTEGER NOT NULL, `date` TEXT NOT NULL, " +
                    "`time` TEXT NOT NULL, `score` INTEGER NOT NULL, `label` TEXT NOT NULL, `activities` TEXT NOT NULL, " +
                    "`note` TEXT, `entryKey` TEXT NOT NULL, `entryId` TEXT, `position` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`date`, `entryKey`))"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_moods_date` ON `moods` (`date`)")
        }
        assertEquals(33, AppDatabase.MIGRATION_33_34.startVersion)
        assertEquals(34, AppDatabase.MIGRATION_33_34.endVersion)
    }

    @Test
    fun `the database registers every in-place migration and is at version 35`() {
        val database = File(sourceRoot, "data/local/AppDatabase.kt").readText()
        val module = File(sourceRoot, "di/DatabaseModule.kt").readText()

        // 13.6 (SB4): 34 → 35 adds the day vectors' table (DayVectorMigrationTest).
        assertTrue("AppDatabase is at version 35", database.contains("version = 35,"))
        val migrations = Regex("val (MIGRATION_[0-9]+_[0-9]+) = object : Migration").findAll(database).map { it.groupValues[1] }.toList()
        assertEquals(listOf("MIGRATION_31_32", "MIGRATION_32_33", "MIGRATION_33_34", "MIGRATION_34_35"), migrations)
        // Each one registered, before the destructive fallback: the chat history and the vectors stay.
        val registered = module.substringAfter(".addMigrations(").substringBefore(")")
        migrations.forEach { assertTrue("$it is registered", registered.contains("AppDatabase.$it")) }
        assertTrue(module.indexOf(".addMigrations(") < module.indexOf(".fallbackToDestructiveMigration("))
    }
}
