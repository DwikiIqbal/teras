package id.dwiki.pusatpribadi.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DatabaseMigrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(MIGRATION_DB)
        context.deleteDatabase("pusat.db")
    }

    @After
    fun tearDown() {
        context.deleteDatabase(MIGRATION_DB)
        context.deleteDatabase("pusat.db")
    }

    private fun createV1Db(dbName: String, seed: (SupportSQLiteDatabase) -> Unit): SupportSQLiteOpenHelper {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(
                object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `outbox` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `key` TEXT NOT NULL, `pkg` TEXT NOT NULL, `title` TEXT NOT NULL, `text` TEXT NOT NULL, `bigText` TEXT, `postedAtEpochMs` INTEGER NOT NULL, `zoneId` TEXT NOT NULL, `sent` INTEGER NOT NULL, `attempts` INTEGER NOT NULL)",
                        )
                        db.execSQL(
                            "CREATE UNIQUE INDEX IF NOT EXISTS `index_outbox_pkg_key_postedAtEpochMs` ON `outbox` (`pkg`, `key`, `postedAtEpochMs`)",
                        )
                        db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
                        db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'b2dadad6ce4980e05dac7511d53e24a0')")
                        seed(db)
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                },
            )
            .build()
        return FrameworkSQLiteOpenHelperFactory().create(config).also {
            // Trigger onCreate and seed rows before closing.
            it.writableDatabase
        }
    }

    private fun seedV1Rows(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO outbox (`key`, pkg, title, text, bigText, postedAtEpochMs, zoneId, sent, attempts)
            VALUES ('k-unsent', 'id.dana', 'Pembayaran', 'Rp25.000', NULL, 1000, 'Asia/Jakarta', 0, 0)
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO outbox (`key`, pkg, title, text, bigText, postedAtEpochMs, zoneId, sent, attempts)
            VALUES ('k-sent', 'id.co.bri.brimo', 'Transfer', 'Rp50.000', 'detail', 2000, 'Asia/Jakarta', 1, 2)
            """.trimIndent(),
        )
    }

    @Test
    fun migration1To2PreservesExistingRowsAndSupportsPendingNoteInserts() = runBlocking {
        createV1Db(MIGRATION_DB, ::seedV1Rows).close()

        val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, MIGRATION_DB)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()

        try {
            val rows = roomDb.outboxDao().allForExport()
            assertEquals(2, rows.size)
            assertEquals(listOf("k-unsent", "k-sent"), rows.map { it.key })
            assertEquals(false, rows[0].sent)
            assertEquals(true, rows[1].sent)
            rows.forEach { row ->
                assertNull(row.userNote)
                assertNull(row.sentAtEpochMs)
            }

            roomDb.pendingNoteDao().upsert(
                PendingNoteEntity(
                    pkg = "id.dana",
                    key = "k-sent",
                    postedAtEpochMs = 2000L,
                    zoneId = "Asia/Jakarta",
                    userNote = "Bayar makan",
                    createdAtEpochMs = 3000L,
                ),
            )
            val notes = roomDb.pendingNoteDao().pending()
            assertEquals(1, notes.size)
            assertEquals("Bayar makan", notes.single().userNote)
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun appDatabaseCreateRegistersMigration1To2OnPusatDb() = runBlocking {
        createV1Db("pusat.db", ::seedV1Rows).close()

        val roomDb = AppDatabase.create(context)
        try {
            val rows = roomDb.outboxDao().allForExport()
            assertEquals(2, rows.size)
            assertEquals(listOf("k-unsent", "k-sent"), rows.map { it.key })
            rows.forEach { assertNull(it.userNote) }
        } finally {
            roomDb.close()
        }
    }

    @Test
    fun migration1To2DirectSqlAddsColumnsAndPendingNoteTable() {
        val helper = createV1Db(MIGRATION_DB, ::seedV1Rows)
        try {
            val sqlDb = helper.writableDatabase
            AppDatabase.MIGRATION_1_2.migrate(sqlDb)

            sqlDb.query("SELECT `key`, sent, userNote, sentAtEpochMs FROM outbox ORDER BY postedAtEpochMs ASC").use { c ->
                assertEquals(2, c.count)
                c.moveToFirst()
                assertEquals("k-unsent", c.getString(0))
                assertEquals(0, c.getInt(1))
                assertEquals(true, c.isNull(2))
                assertEquals(true, c.isNull(3))
                c.moveToNext()
                assertEquals("k-sent", c.getString(0))
                assertEquals(1, c.getInt(1))
                assertEquals(true, c.isNull(2))
                assertEquals(true, c.isNull(3))
            }

            sqlDb.execSQL(
                """
                INSERT INTO pending_note (pkg, `key`, postedAtEpochMs, zoneId, userNote, createdAtEpochMs, attempts)
                VALUES ('id.dana', 'k-sent', 2000, 'Asia/Jakarta', 'Catatan', 3000, 0)
                """.trimIndent(),
            )
            sqlDb.query("SELECT userNote FROM pending_note").use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals("Catatan", c.getString(0))
            }
        } finally {
            helper.close()
        }
    }

    private companion object {
        const val MIGRATION_DB = "migration-v1-v2-test.db"
    }
}
