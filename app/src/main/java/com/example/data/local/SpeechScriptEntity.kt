package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "speech_scripts")
data class SpeechScriptEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val title: String,
  val subject: String,
  val content: String,
  val wordCount: Int,
  val phoneticAliasesJson: String = "{}",
  val updatedAt: Long = System.currentTimeMillis(),
  val lastPracticedAt: Long? = null,
)
