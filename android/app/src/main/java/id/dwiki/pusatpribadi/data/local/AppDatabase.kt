package id.dwiki.pusatpribadi.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [RawNotificationEntity::class, PendingNoteEntity::class, PendingChoiceEntity::class,
        PendingScanEntity::class],
    version = 4,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun outboxDao(): OutboxDao
    abstract fun pendingNoteDao(): PendingNoteDao
    abstract fun pendingChoiceDao(): PendingChoiceDao
    abstract fun pendingScanDao(): PendingScanDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE outbox ADD COLUMN userNote TEXT")
                db.execSQL("ALTER TABLE outbox ADD COLUMN sentAtEpochMs INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_note` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `pkg` TEXT NOT NULL,
                        `key` TEXT NOT NULL,
                        `postedAtEpochMs` INTEGER NOT NULL,
                        `zoneId` TEXT NOT NULL,
                        `userNote` TEXT NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `attempts` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_note_pkg_key_postedAtEpochMs`
                    ON `pending_note` (`pkg`, `key`, `postedAtEpochMs`)
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_choice` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `pkg` TEXT NOT NULL,
                        `key` TEXT NOT NULL,
                        `postedAtEpochMs` INTEGER NOT NULL,
                        `zoneId` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `note` TEXT,
                        `category` TEXT,
                        `targetWallet` TEXT,
                        `amountIdr` INTEGER,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `attempts` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_choice_pkg_key_postedAtEpochMs`
                    ON `pending_choice` (`pkg`, `key`, `postedAtEpochMs`)
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_scan` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `clientId` TEXT NOT NULL,
                        `folder` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `pages` INTEGER NOT NULL,
                        `pdfPath` TEXT NOT NULL,
                        `thumbPath` TEXT,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        `attempts` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_scan_clientId` ON `pending_scan` (`clientId`)")
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "pusat.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
