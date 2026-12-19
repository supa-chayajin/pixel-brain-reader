package cloud.wafflecommons.pixelbrainreader.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.migration.Migration
import androidx.room.Database
import androidx.room.RoomDatabase
import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.SyncMetadataDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.FileEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.SyncMetadataEntity

import cloud.wafflecommons.pixelbrainreader.data.local.dao.FileContentDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.FileContentEntity
import cloud.wafflecommons.pixelbrainreader.data.local.entity.EmbeddingEntity
import cloud.wafflecommons.pixelbrainreader.data.local.dao.EmbeddingDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.NewsArticleEntity
import cloud.wafflecommons.pixelbrainreader.data.local.dao.NewsDao
import cloud.wafflecommons.pixelbrainreader.data.local.dao.ChoreDao
import cloud.wafflecommons.pixelbrainreader.data.local.entity.ChoreEntity

@Database(
    entities = [
        FileEntity::class, 
        SyncMetadataEntity::class, 
        FileContentEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.FileContentFtsEntity::class, // v11 full-text index
        cloud.wafflecommons.pixelbrainreader.data.local.entity.LinkEntity::class, // v11 links index
        EmbeddingEntity::class, // V4.0 Neural Vault
        cloud.wafflecommons.pixelbrainreader.data.local.entity.NewsArticleEntity::class, // V4.2 Neural Briefing
        cloud.wafflecommons.pixelbrainreader.data.local.entity.MoodEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.HabitConfigEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.HabitLogEntity::class,
        // V5.0 Cortex Buffer / Autonomous Dashboard
        cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyDashboardEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.TimelineEntryEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyTaskEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.ScratchNoteEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.DailyBriefingEntity::class,
        cloud.wafflecommons.pixelbrainreader.data.local.entity.GratitudeEntity::class, // RFC-009
        cloud.wafflecommons.pixelbrainreader.data.local.entity.HomeRoomEntity::class, // V4.6.1 Home Config
        ChoreEntity::class, // V4.6 Home OS
        cloud.wafflecommons.pixelbrainreader.data.local.entity.ChatMessageEntity::class, // Nano chat memory (RAG + CREATIVE)
        cloud.wafflecommons.pixelbrainreader.data.local.entity.DayVectorEntity::class // 13.6 Days like this
    ],
    version = 38, // the day's places on the daily board (MIGRATION_37_38)
    exportSchema = false
)
@androidx.room.TypeConverters(RoomTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun fileDao(): FileDao
    abstract fun metadataDao(): SyncMetadataDao
    abstract fun fileContentDao(): FileContentDao
    abstract fun fileSearchDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.FileSearchDao
    abstract fun linkDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.LinkDao
    abstract fun embeddingDao(): EmbeddingDao
    abstract fun newsDao(): NewsDao
    abstract fun moodDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.MoodDao
    abstract fun habitDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.HabitDao
    abstract fun dailyDashboardDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyDashboardDao
    abstract fun scratchDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.ScratchDao
    abstract fun dailyBriefingDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.DailyBriefingDao
    abstract fun gratitudeDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.GratitudeDao
    abstract fun taskDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.TaskDao
    abstract fun choreDao(): ChoreDao
    abstract fun homeRoomDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.HomeRoomDao
    abstract fun chatDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.ChatDao
    abstract fun dayVectorDao(): cloud.wafflecommons.pixelbrainreader.data.local.dao.DayVectorDao

    companion object {
        /**
         * 31 → 32: the habit's custody "Days" column, added in place. The destructive fallback would
         * also drop the chat history (Room-only) and every vector (a full re-index on the phone).
         */
        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE habit_configs ADD COLUMN custody TEXT NOT NULL DEFAULT ''")
            }
        }

        /** 32 → 33: a chore's minutes (E16, 12.20), added in place like 31 → 32. */
        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chores ADD COLUMN minutes INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * 33 → 34 (13.5, MD5): the moods table keyed by date + entry instead of date + minute. Its
         * primary key changes, which SQLite can't ALTER: the table is dropped and created again empty,
         * and the next start's reconcile refills it from the vault (PixelBrainApplication.runStartupReconcile
         * → SyncOrchestrator.reconcileVaultIntoRoom → MoodRepository.syncWithFileSystem). Every other
         * table stays: the chat history and the vectors are untouched; the destructive fallback never runs.
         */
        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `moods`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `moods` (`timestamp` INTEGER NOT NULL, `date` TEXT NOT NULL, " +
                        "`time` TEXT NOT NULL, `score` INTEGER NOT NULL, `label` TEXT NOT NULL, `activities` TEXT NOT NULL, " +
                        "`note` TEXT, `entryKey` TEXT NOT NULL, `entryId` TEXT, `position` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`date`, `entryKey`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_moods_date` ON `moods` (`date`)")
            }
        }

        /**
         * 34 → 35 (13.6, SB4): the past days' vectors for Days like this, a table of their own. Added in
         * place: the chat history and the notes' vectors stay; the new table starts empty and the next
         * indexing run fills it.
         */
        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `day_vectors` (`day` TEXT NOT NULL, `variant` INTEGER NOT NULL, " +
                        "`vector` TEXT NOT NULL, `signature` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`day`, `variant`))"
                )
            }
        }

        /**
         * 35 → 36 (v14, MM1): each check-in's Mood Meter part (its energy, the quadrant picked in
         * between, its feelings words), three columns added to `moods` in place with the defaults
         * MoodEntity declares: every table keeps its rows, and the reconcile fills the columns from the
         * vault's day files.
         */
        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `moods` ADD COLUMN `energy` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `moods` ADD COLUMN `quadrant` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `moods` ADD COLUMN `feelings` TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * 36 → 37 (15.0's BM): an index on the embeddings' (fileId, lastUpdated), created in place as
         * EmbeddingEntity declares it, every row kept. The table's signature (each search and each look
         * at the brain map), the indexer's candidates (each run) and a note's oldest passage then read
         * the index alone instead of every row's overflow page.
         */
        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_embeddings_fileId_lastUpdated` ON `embeddings` (`fileId`, `lastUpdated`)")
            }
        }

        /**
         * 37 → 38 (15.0's EC): the day's places on the daily board, a column added in place with
         * DailyDashboardEntity's default, every board kept (today's included, which only Room holds
         * until its burn).
         */
        val MIGRATION_37_38 = object : Migration(37, 38) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `daily_dashboard` ADD COLUMN `places` TEXT NOT NULL DEFAULT ''")
            }
        }
    }
}
