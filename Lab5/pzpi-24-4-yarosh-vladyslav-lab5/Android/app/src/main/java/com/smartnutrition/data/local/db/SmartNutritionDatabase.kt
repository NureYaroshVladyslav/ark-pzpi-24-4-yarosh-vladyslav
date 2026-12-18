package com.smartnutrition.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartnutrition.data.local.dao.DiaryCacheDao
import com.smartnutrition.data.local.entity.CachedDiaryEntryEntity
import com.smartnutrition.data.local.entity.DiaryCacheStateEntity
import com.smartnutrition.data.local.dao.CatalogCacheDao
import com.smartnutrition.data.local.entity.CachedProductEntity
import com.smartnutrition.data.local.entity.CatalogCacheStateEntity
import com.smartnutrition.data.local.dao.PendingDiaryOperationDao
import com.smartnutrition.data.local.entity.PendingDiaryOperationEntity
import java.io.File

@Database(
    entities = [CachedProductEntity::class, CatalogCacheStateEntity::class,
        CachedDiaryEntryEntity::class, DiaryCacheStateEntity::class,
        PendingDiaryOperationEntity::class],
    version = 6,
    exportSchema = true
)
abstract class SmartNutritionDatabase : RoomDatabase() {
    abstract fun catalogCacheDao(): CatalogCacheDao
    abstract fun diaryCacheDao(): DiaryCacheDao
    abstract fun pendingDiaryOperationDao(): PendingDiaryOperationDao

    companion object {
        private const val DATABASE_NAME = "smartnutrition-local.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `cached_diary_entries` (
                    `ownerId` TEXT NOT NULL, `date` TEXT NOT NULL, `entryId` TEXT NOT NULL,
                    `productId` TEXT, `name` TEXT NOT NULL, `meal` TEXT NOT NULL,
                    `grams` REAL NOT NULL, `caloriesKcal` REAL NOT NULL,
                    `proteinGrams` REAL NOT NULL, `fatGrams` REAL NOT NULL,
                    `carbsGrams` REAL NOT NULL, `position` INTEGER NOT NULL,
                    PRIMARY KEY(`ownerId`, `date`, `entryId`))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS `diary_cache_state` (
                    `ownerId` TEXT NOT NULL, `date` TEXT NOT NULL, `fetchedAtMillis` INTEGER NOT NULL,
                    PRIMARY KEY(`ownerId`, `date`))""")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `pending_diary_operations` (
                    `sequence` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `ownerId` TEXT NOT NULL, `operationId` TEXT NOT NULL,
                    `method` TEXT NOT NULL, `diaryDate` TEXT NOT NULL,
                    `entryId` TEXT, `bodyJson` TEXT,
                    `createdAtMillis` INTEGER NOT NULL, `blockedReason` TEXT)""")
                db.execSQL("""CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_diary_operations_ownerId_operationId`
                    ON `pending_diary_operations` (`ownerId`, `operationId`)""")
                db.execSQL("""CREATE INDEX IF NOT EXISTS `index_pending_diary_operations_ownerId_sequence`
                    ON `pending_diary_operations` (`ownerId`, `sequence`)""")
            }
        }

        // Older snapshots do not contain a verified server version. Do not invent one.
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_diary_entries ADD COLUMN version INTEGER")
                db.execSQL("ALTER TABLE pending_diary_operations ADD COLUMN expectedVersion INTEGER")
            }
        }

        // Existing catalog snapshots have no recorded value provenance.
        // Keep all rows and the independent pending diary queue intact.
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_products ADD COLUMN valueSource TEXT NOT NULL DEFAULT 'unknown'")
            }
        }

        // Preserve existing diary rows and pending requests; old rows have no known provenance.
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_diary_entries ADD COLUMN measurementId TEXT")
                db.execSQL("ALTER TABLE cached_diary_entries ADD COLUMN measurementSource TEXT")
            }
        }

        @Volatile
        private var instance: SmartNutritionDatabase? = null

        fun getInstance(context: Context): SmartNutritionDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartNutritionDatabase::class.java,
                    File(context.applicationContext.noBackupFilesDir, DATABASE_NAME).absolutePath
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { instance = it }
            }
    }
}
