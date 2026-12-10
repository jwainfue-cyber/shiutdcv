package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.AppSettingsEntity
import com.example.data.model.BrowserEntity
import com.example.data.model.PinnedLink
import com.example.data.model.TabEntity
import com.example.data.model.TabHistoryEntity
import com.example.data.model.XAccountEntity

@Database(
    entities = [
        BrowserEntity::class,
        TabEntity::class,
        TabHistoryEntity::class,
        PinnedLink::class,
        AppSettingsEntity::class,
        XAccountEntity::class
    ],
    version = 12,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun browserDao(): BrowserDao
    abstract fun pinnedLinkDao(): PinnedLinkDao
    abstract fun appSettingsDao(): AppSettingsDao
    abstract fun xAccountDao(): XAccountDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE app_settings ADD COLUMN privacyShieldEnabled INTEGER NOT NULL DEFAULT 1"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE browser_sessions ADD COLUMN identitySeed INTEGER NOT NULL DEFAULT 101"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE app_settings ADD COLUMN autoSignupEnabled INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE browser_sessions ADD COLUMN browserAppId TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE browser_sessions ADD COLUMN phoneProfileId TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN shieldEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN autoEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN utlsEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN freeIpEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN proxyEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN proxyHasCredentials INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN proxyHost TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN proxyPort INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN proxyProtocol TEXT NOT NULL DEFAULT 'HTTP'")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE browser_sessions ADD COLUMN desktopModeEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN cameraPermissionEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `x_accounts` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`username` TEXT NOT NULL, " +
                        "`email` TEXT NOT NULL, " +
                        "`password` TEXT NOT NULL, " +
                        "`cookies` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_x_accounts_createdAt` ON `x_accounts` (`createdAt`)"
                )
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE x_accounts ADD COLUMN twoFaKey TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "blast_browser_database"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
