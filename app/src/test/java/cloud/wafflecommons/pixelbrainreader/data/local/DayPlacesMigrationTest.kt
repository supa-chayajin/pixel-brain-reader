package cloud.wafflecommons.pixelbrainreader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.mockk
import io.mockk.verifySequence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Room v37 → v38 (15.0's EC): the day's places on the daily board, a column added in place. Schemas
 * aren't exported (no MigrationTestHelper), so the SQL is pinned here against the entity's default,
 * and the device check installs the build over the previous one (the boards and vectors kept).
 */
class DayPlacesMigrationTest {

    private val sourceRoot: File = listOf("src/main/java", "app/src/main/java")
        .map { File(it, "cloud/wafflecommons/pixelbrainreader") }
        .first { it.isDirectory }

    @Test
    fun `37 to 38 adds the places column in place, with the entity's default`() {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)

        AppDatabase.MIGRATION_37_38.migrate(db)

        // ADD COLUMN only: nothing dropped, today's Room-only board kept; '' as @ColumnInfo(defaultValue = "").
        verifySequence {
            db.execSQL("ALTER TABLE `daily_dashboard` ADD COLUMN `places` TEXT NOT NULL DEFAULT ''")
        }
        assertEquals(37, AppDatabase.MIGRATION_37_38.startVersion)
        assertEquals(38, AppDatabase.MIGRATION_37_38.endVersion)
        val entity = File(sourceRoot, "data/local/entity/DailyDashboardEntity.kt").readText()
        assertTrue(entity.contains("@ColumnInfo(defaultValue = \"\") val places: String = \"\""))
    }
}
