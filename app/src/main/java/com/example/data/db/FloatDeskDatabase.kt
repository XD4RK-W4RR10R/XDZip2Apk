package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ScratchpadEntity::class, SnippetEntity::class],
    version = 1,
    exportSchema = false
)
abstract class FloatDeskDatabase : RoomDatabase() {
    abstract fun floatDeskDao(): FloatDeskDao

    companion object {
        @Volatile
        private var instance: FloatDeskDatabase? = null

        fun getInstance(context: Context): FloatDeskDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    FloatDeskDatabase::class.java,
                    "floatdesk_local.db"
                ).build().also { instance = it }
            }
        }
    }
}
