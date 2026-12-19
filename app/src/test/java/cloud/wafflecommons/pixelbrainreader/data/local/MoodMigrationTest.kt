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
    fun `35 to 36 adds the Mood Meter's three columns in place, with the entity's defaults`() {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)

        AppDatabase.MIGRATION_35_36.migrate(db)

        // ADD COLUMN only: nothing dropped, every row kept; '' as MoodEntity's @ColumnInfo(defaultValue = "").
        verifySequence {
            db.execSQL("ALTER TABLE `moods` ADD COLUMN `energy` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `moods` ADD COLUMN `quadrant` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `moods` ADD COLUMN `feelings` TEXT NOT NULL DEFAULT ''")
        }
        assertEquals(35, AppDatabase.MIGRATION_35_36.startVersion)
        assertEquals(36, AppDatabase.MIGRATION_35_36.endVersion)
        val entity = File(sourceRoot, "data/local/entity/MoodEntity.kt").readText()
        listOf("energy", "quadrant", "feelings").forEach { column ->
            assertTrue(column, entity.contains("@ColumnInfo(defaultValue = \"\") val $column: String = \"\""))
        }
    }

    @Test
    fun `the database registers every in-place migration and is at version 38`() {
        val database = File(sourceRoot, "data/local/AppDatabase.kt").readText()
        val module = File(sourceRoot, "di/DatabaseModule.kt").readText()

        // 13.6 (SB4): 34 → 35 adds the day vectors' table (DayVectorMigrationTest); v14 (MM1): 35 → 36 the Mood Meter;
        // 15.0 (BM): 36 → 37 the embeddings' (fileId, lastUpdated) index (EmbeddingIndexMigrationTest);
        // 15.0 (EC): 37 → 38 the day's places on the daily board (DayPlacesMigrationTest).
        assertTrue("AppDatabase is at version 38", database.contains("version = 38,"))
        val migrations = Regex("val (MIGRATION_[0-9]+_[0-9]+) = object : Migration").findAll(database).map { it.groupValues[1] }.toList()
        assertEquals(listOf("MIGRATION_31_32", "MIGRATION_32_33", "MIGRATION_33_34", "MIGRATION_34_35", "MIGRATION_35_36", "MIGRATION_36_37", "MIGRATION_37_38"), migrations)
        // Each one registered, before the destructive fallback: the chat history and the vectors stay.
        val registered = module.substringAfter(".addMigrations(").substringBefore(")")
        migrations.forEach { assertTrue("$it is registered", registered.contains("AppDatabase.$it")) }
        assertTrue(module.indexOf(".addMigrations(") < module.indexOf(".fallbackToDestructiveMigration("))
    }
}
