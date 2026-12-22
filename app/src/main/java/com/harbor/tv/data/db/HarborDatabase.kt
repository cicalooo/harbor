package com.harbor.tv.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Database(
    entities = [
        MediaSourceEntity::class,
        MediaItemEntity::class,
        MediaItemFts::class,
        MetadataEntity::class,
        PlaybackStateEntity::class,
        PlaylistEntity::class,
        PlaylistEntryEntity::class,
        ViewPreferenceEntity::class,
        LibraryFolderEntity::class,
        TrackRuleOverrideEntity::class,
        ExcludedLibraryItemEntity::class,
        SyncBaseEntity::class,
    ],
    version = HarborDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
abstract class HarborDatabase : RoomDatabase() {
    abstract fun mediaSourceDao(): MediaSourceDao
    abstract fun mediaItemDao(): MediaItemDao
    abstract fun metadataDao(): MetadataDao
    abstract fun playbackStateDao(): PlaybackStateDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun viewPreferenceDao(): ViewPreferenceDao
    abstract fun libraryFolderDao(): LibraryFolderDao
    abstract fun trackRuleOverrideDao(): TrackRuleOverrideDao
    abstract fun excludedLibraryItemDao(): ExcludedLibraryItemDao
    abstract fun syncBaseDao(): SyncBaseDao

    companion object {
        const val DB_NAME = "harbor.db"
        const val SCHEMA_VERSION = 7

        @Volatile
        private var instance: HarborDatabase? = null

        private val _dbEpoch = MutableStateFlow(0L)
        val dbEpoch: StateFlow<Long> = _dbEpoch.asStateFlow()

        fun getInstance(context: Context): HarborDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext).also { instance = it }
            }
        }

        fun closeAndReset() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        fun notifyRestored() {
            _dbEpoch.update { it + 1L }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `library_folders` (
                        `sourceId` TEXT NOT NULL,
                        `folderId` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `folderPath` TEXT NOT NULL,
                        `contentType` TEXT NOT NULL,
                        `lastScannedEpoch` INTEGER NOT NULL,
                        PRIMARY KEY(`sourceId`, `folderId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_folders_contentType` ON `library_folders` (`contentType`)",
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_sources` ADD COLUMN `macAddress` TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `track_rule_overrides` (
                        `scopeKey` TEXT NOT NULL,
                        `audioLanguage` TEXT,
                        `subtitleLanguage` TEXT,
                        `subtitlesDisabled` INTEGER,
                        `subtitleOffsetMs` INTEGER,
                        `audioOffsetMs` INTEGER,
                        `updatedAtEpoch` INTEGER NOT NULL,
                        PRIMARY KEY(`scopeKey`)
                    )
                    """.trimIndent(),
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_sources` ADD COLUMN `rootPath` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `metadata` ADD COLUMN `tmdbShowId` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `metadata` ADD COLUMN `customTitle` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `metadata` ADD COLUMN `customEpisodeTitle` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `metadata` ADD COLUMN `isTitleLocked` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `metadata` ADD COLUMN `userRating` REAL")
                db.execSQL("ALTER TABLE `metadata` ADD COLUMN `showRating` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `metadata` ADD COLUMN `showUserRating` REAL")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `excluded_library_items` (
                        `fingerprint` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `relativePath` TEXT NOT NULL,
                        `displayTitle` TEXT NOT NULL,
                        `mediaType` TEXT NOT NULL,
                        `excludedAtEpoch` INTEGER NOT NULL,
                        PRIMARY KEY(`fingerprint`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_excluded_library_items_sourceId_relativePath` ON `excluded_library_items` (`sourceId`, `relativePath`)",
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `media_items` ADD COLUMN `scrapeAttemptEpoch` INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_base` (
                        `kind` TEXT NOT NULL,
                        `key` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        PRIMARY KEY(`kind`, `key`)
                    )
                    """.trimIndent(),
                )
            }
        }

        internal val ALL_MIGRATIONS =
            arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)

        private fun buildDatabase(appContext: Context): HarborDatabase {
            return Room.databaseBuilder(
                appContext,
                HarborDatabase::class.java,
                DB_NAME,
            )
                .addMigrations(*ALL_MIGRATIONS)
                // Only an app downgrade may wipe data; a missing upgrade migration must fail loudly in testing.
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
        }
    }
}
