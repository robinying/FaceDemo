package com.robin.facedemo.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PersonEntity::class, FaceSampleEntity::class],
    version = 1,
    exportSchema = false
)
abstract class FaceDatabase : RoomDatabase() {

    abstract fun faceDao(): FaceDao

    companion object {
        private const val DB_NAME = "facedemo.db"

        fun create(context: Context): FaceDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                FaceDatabase::class.java,
                DB_NAME
            ).build()
        }
    }
}
