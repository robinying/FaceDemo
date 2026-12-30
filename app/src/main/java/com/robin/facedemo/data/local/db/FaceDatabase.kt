package com.robin.facedemo.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PersonEntity::class, FaceSampleEntity::class],
    version = 2,
    exportSchema = true
)
abstract class FaceDatabase : RoomDatabase() {

    abstract fun faceDao(): FaceDao

    companion object {
        private const val DB_NAME = "facedemo.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE persons ADD COLUMN cover_sample_id INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE face_samples ADD COLUMN quality_score REAL DEFAULT NULL")
            }
        }

        fun create(context: Context): FaceDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                FaceDatabase::class.java,
                DB_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
