package com.robin.facedemo.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PersonEntity::class,
        FaceSampleEntity::class,
        RecognitionHistoryEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class FaceDatabase : RoomDatabase() {

    abstract fun faceDao(): FaceDao

    abstract fun historyDao(): HistoryDao

    companion object {
        private const val DB_NAME = "facedemo.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE persons ADD COLUMN cover_sample_id INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE face_samples ADD COLUMN quality_score REAL DEFAULT NULL")
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recognition_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `type` TEXT NOT NULL,
                        `person_id` INTEGER,
                        `person_name` TEXT,
                        `similarity` REAL,
                        `distance` REAL,
                        `threshold` REAL NOT NULL,
                        `summary` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recognition_history_created_at` ON `recognition_history` (`created_at`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recognition_history_type` ON `recognition_history` (`type`)"
                )
            }
        }

        fun create(context: Context): FaceDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                FaceDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}
