package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SpeechScriptDao {
  @Query("SELECT * FROM speech_scripts ORDER BY updatedAt DESC")
  fun observeAllScripts(): Flow<List<SpeechScriptEntity>>

  @Query("SELECT * FROM speech_scripts WHERE id = :id LIMIT 1")
  fun observeScriptById(id: Long): Flow<SpeechScriptEntity?>

  @Query("SELECT * FROM speech_scripts WHERE id = :id LIMIT 1")
  suspend fun getScriptById(id: Long): SpeechScriptEntity?

  @Query("SELECT COUNT(*) FROM speech_scripts")
  suspend fun getCount(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertScript(script: SpeechScriptEntity): Long

  @Query("DELETE FROM speech_scripts WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("UPDATE speech_scripts SET lastPracticedAt = :timestamp WHERE id = :id")
  suspend fun markPracticed(id: Long, timestamp: Long)

  @Query("UPDATE speech_scripts SET phoneticAliasesJson = :aliasesJson WHERE id = :id")
  suspend fun updatePhoneticAliases(id: Long, aliasesJson: String)
}
