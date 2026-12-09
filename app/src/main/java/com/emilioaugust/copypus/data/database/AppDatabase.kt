package com.emilioaugust.copypus.data.database

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.emilioaugust.copypus.data.entity.ClipboardItem
import com.emilioaugust.copypus.data.dao.ClipboardDao
import com.emilioaugust.copypus.data.dao.SnippetDao
import com.emilioaugust.copypus.data.entity.SnippetEntity
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

@Database(
    entities = [ClipboardItem::class, SnippetEntity::class],
    version = 12,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun clipboardDao(): ClipboardDao
    abstract fun snippetDao(): SnippetDao

    companion object {
        private const val TAG = "AppDatabase"
        private const val DB_NAME = "clipboard_database"
        private const val DB_NAME_TEMP = "clipboard_database_temp"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS clipboard_items_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        text TEXT,
                        imagePath TEXT,
                        type TEXT NOT NULL,
                        isFavorite INTEGER NOT NULL,
                        timestamp INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO clipboard_items_new (id, text, imagePath, type, isFavorite, timestamp)
                    SELECT id, text, NULL, 'TEXT', isFavorite, timestamp FROM clipboard_items
                """.trimIndent())
                db.execSQL("DROP TABLE clipboard_items")
                db.execSQL("ALTER TABLE clipboard_items_new RENAME TO clipboard_items")
                db.execSQL("""
                    CREATE UNIQUE INDEX IF NOT EXISTS index_clipboard_items_text
                    ON clipboard_items(text)
                """.trimIndent())
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS clipboard_items_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        text TEXT,
                        imagePath TEXT,
                        type TEXT NOT NULL,
                        isFavorite INTEGER NOT NULL,
                        timestamp INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO clipboard_items_new (id, text, imagePath, type, isFavorite, timestamp)
                    SELECT id, text, imagePath, type, isFavorite, timestamp FROM clipboard_items
                """.trimIndent())
                db.execSQL("DROP TABLE clipboard_items")
                db.execSQL("ALTER TABLE clipboard_items_new RENAME TO clipboard_items")
                db.execSQL("""
                    CREATE UNIQUE INDEX IF NOT EXISTS index_clipboard_items_text
                    ON clipboard_items(text)
                """.trimIndent())
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE clipboard_items ADD COLUMN imageHash TEXT")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS snippets (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        key TEXT NOT NULL,
                        value TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE UNIQUE INDEX IF NOT EXISTS index_snippets_key
                    ON snippets(key)
                """.trimIndent())
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    ALTER TABLE clipboard_items
                    ADD COLUMN isHidden INTEGER NOT NULL DEFAULT 0
                """.trimIndent())
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {}
        }

        private val ALL_MIGRATIONS = arrayOf(
            MIGRATION_6_7, MIGRATION_7_8,
            MIGRATION_8_9, MIGRATION_9_10,
            MIGRATION_10_11, MIGRATION_11_12
        )

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): AppDatabase {
            System.loadLibrary("sqlcipher")

            val passphrase = DatabaseKeyProvider.getPassphrase(context)
            val factory = SupportOpenHelperFactory(passphrase.toByteArray())

            val dbFile = context.getDatabasePath(DB_NAME)
            val needsMigration = shouldMigrateToEncrypted(dbFile)

            if (needsMigration) {
                migrateToEncrypted(context, passphrase)
                if (!dbFile.exists() || dbFile.length() == 0L) {
                    val backup = context.getDatabasePath(DB_NAME_TEMP)
                    if (backup.exists()) {
                        Log.w(TAG, "Encrypted DB missing, restoring backup")
                        backup.renameTo(dbFile)
                        restoreSidecarFiles(context.getDatabasePath(DB_NAME_TEMP), dbFile)
                    }
                }
            }

            return Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                DB_NAME
            )
                .openHelperFactory(factory)
                .addMigrations(*ALL_MIGRATIONS)
                .build()
        }

        private fun shouldMigrateToEncrypted(dbFile: File): Boolean {
            if (!dbFile.exists() || dbFile.length() < 16) return false
            return try {
                dbFile.inputStream().use { stream ->
                    val header = ByteArray(16)
                    val read = stream.read(header)
                    if (read < 16) return false
                    val sqliteHeader = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
                    header.contentEquals(sqliteHeader)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error checking DB encryption", e)
                false
            }
        }

        private fun migrateToEncrypted(context: Context, passphrase: String) {
            val dbFile = context.getDatabasePath(DB_NAME)
            val tempFile = context.getDatabasePath(DB_NAME_TEMP)

            try {
                if (dbFile.exists()) {
                    moveSidecarFiles(dbFile, tempFile)
                    if (!dbFile.renameTo(tempFile)) {
                        throw IllegalStateException("Cannot rename DB to temp file")
                    }
                }

                val oldDb = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME_TEMP
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .allowMainThreadQueries()
                    .build()

                val factory = SupportOpenHelperFactory(passphrase.toByteArray())
                val newDb = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    .openHelperFactory(factory)
                    .addMigrations(*ALL_MIGRATIONS)
                    .allowMainThreadQueries()
                    .build()

                oldDb.openHelper.writableDatabase
                newDb.openHelper.writableDatabase

                copyData(oldDb, newDb)
                oldDb.close()
                newDb.close()
                tempFile.delete()

                Log.d(TAG, "Database migration to encrypted completed successfully")
            } catch (e: Exception) {
                Log.e(TAG, "Database migration failed", e)
                if (tempFile.exists() && !dbFile.exists()) {
                    moveSidecarFiles(tempFile, dbFile)
                    tempFile.renameTo(dbFile)
                }
            }
        }

        private fun copyData(oldDb: AppDatabase, newDb: AppDatabase) {
            newDb.runInTransaction {
                oldDb.clipboardDao().getAllItemsSync().forEach {
                    newDb.clipboardDao().insertSync(it)
                }
                oldDb.snippetDao().getAllSync().forEach {
                    newDb.snippetDao().insertSync(it)
                }
            }
        }

        private val SIDECAR_SUFFIXES = listOf("-journal", "-wal", "-shm")

        private fun moveSidecarFiles(from: File, to: File) {
            SIDECAR_SUFFIXES.forEach { suffix ->
                val src = File(from.absolutePath + suffix)
                if (src.exists()) {
                    val dst = File(to.absolutePath + suffix)
                    dst.delete()
                    if (!src.renameTo(dst)) {
                        src.copyTo(dst, overwrite = true)
                        src.delete()
                    }
                }
            }
        }

        private fun restoreSidecarFiles(tempFile: File, dbFile: File) {
            moveSidecarFiles(tempFile, dbFile)
        }
    }
}