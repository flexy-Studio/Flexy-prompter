package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
  entities = [SpeechScriptEntity::class],
  version = 1,
  exportSchema = false,
)
abstract class CueFlowDatabase : RoomDatabase() {
  abstract fun speechScriptDao(): SpeechScriptDao

  companion object {
    @Volatile private var instance: CueFlowDatabase? = null

    fun getInstance(context: Context): CueFlowDatabase {
      return instance
        ?: synchronized(this) {
          instance
            ?: Room.databaseBuilder(
                context.applicationContext,
                CueFlowDatabase::class.java,
                "cueflow_database",
              )
              .fallbackToDestructiveMigration(dropAllTables = true)
              .build()
              .also { instance = it }
        }
    }
  }
}
