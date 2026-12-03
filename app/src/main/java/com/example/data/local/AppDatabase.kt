package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ProjectEntity::class, BuildRecordEntity::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun buildRecordDao(): BuildRecordDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE builder_projects ADD COLUMN permNotifications INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `build_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `appName` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `versionName` TEXT NOT NULL,
                        `versionCode` INTEGER NOT NULL,
                        `sourceTypeName` TEXT NOT NULL,
                        `sourceLabel` TEXT NOT NULL,
                        `buildMode` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `apkFileName` TEXT NOT NULL,
                        `localApkPath` TEXT NOT NULL,
                        `savedLocationLabel` TEXT NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `iconUriString` TEXT NOT NULL,
                        `permissionsSummary` TEXT NOT NULL,
                        `targetRepoFullName` TEXT NOT NULL,
                        `releaseTag` TEXT NOT NULL,
                        `errorMessage` TEXT,
                        `configJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE builder_projects ADD COLUMN zipIsNativeAndroid INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE builder_projects ADD COLUMN zipHasPrebuiltApk INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE build_records ADD COLUMN githubRunId INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE build_records ADD COLUMN buildTarget TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "apk_forge.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
