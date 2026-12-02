package cloud.wafflecommons.pixelbrainreader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.mockk
import io.mockk.verifySequence
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Room v34 → v35 (13.6, SB4): the day vectors' table, added in place. Schemas aren't exported (no
 * MigrationTestHelper), so the SQL is pinned here as Room writes it for DayVectorEntity (no default
 * value, the two-column key); the device check installs 13.6 over 13.5 (a chat marker row survives).
 */
class DayVectorMigrationTest {

    @Test
    fun `34 to 35 creates the day vectors table and touches nothing else`() {
        val db = mockk<SupportSQLiteDatabase>(relaxed = true)

        AppDatabase.MIGRATION_34_35.migrate(db)

        verifySequence {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `day_vectors` (`day` TEXT NOT NULL, `variant` INTEGER NOT NULL, " +
                    "`vector` TEXT NOT NULL, `signature` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`day`, `variant`))"
            )
        }
        assertEquals(34, AppDatabase.MIGRATION_34_35.startVersion)
        assertEquals(35, AppDatabase.MIGRATION_34_35.endVersion)
    }
}
