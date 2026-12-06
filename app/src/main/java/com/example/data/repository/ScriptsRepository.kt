package com.example.data.repository

import com.example.data.local.SpeechScriptDao
import com.example.data.local.SpeechScriptEntity
import com.example.speech.ScriptTokenizer
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

class ScriptsRepository(private val dao: SpeechScriptDao) {
  val allScripts: Flow<List<SpeechScriptEntity>> = dao.observeAllScripts()

  fun observeScript(id: Long): Flow<SpeechScriptEntity?> = dao.observeScriptById(id)

  suspend fun getScript(id: Long): SpeechScriptEntity? = dao.getScriptById(id)

  suspend fun saveScript(
    id: Long = 0L,
    title: String,
    subject: String,
    content: String,
  ): Long {
    val cleanedTitle = title.trim().ifEmpty { "Untitled Speech" }
    val cleanedSubject = subject.trim().ifEmpty { "English" }
    val cleanedContent = content.trim()
    val words = countWords(cleanedContent)
    val existing = if (id > 0L) dao.getScriptById(id) else null
    val keepAliases =
      if (existing != null && existing.content == cleanedContent) existing.phoneticAliasesJson
      else "{}"
    val entity =
      SpeechScriptEntity(
        id = if (id > 0L) id else 0L,
        title = cleanedTitle,
        subject = cleanedSubject,
        content = cleanedContent,
        wordCount = words,
        phoneticAliasesJson = keepAliases,
        updatedAt = System.currentTimeMillis(),
        lastPracticedAt = existing?.lastPracticedAt,
      )
    return dao.upsertScript(entity)
  }

  suspend fun updatePhoneticAliases(id: Long, aliases: Map<String, Set<String>>) {
    val json = encodeAliasesJson(aliases)
    dao.updatePhoneticAliases(id, json)
  }

  suspend fun deleteScript(id: Long) {
    dao.deleteById(id)
  }

  suspend fun markPracticed(id: Long) {
    dao.markPracticed(id, System.currentTimeMillis())
  }

  suspend fun seedInitialSamplesIfEmpty() {
    if (dao.getCount() > 0) return
    val now = System.currentTimeMillis()
    val sampleOne =
      """
      Good morning everyone. [pause] Today I would like to talk about how clean renewable energy is changing our world.
      [loud] Solar panels and wind turbines are becoming cheaper and much more efficient every single year.
      Even small schools and local communities can reduce carbon emissions by saving electricity and using smarter technology.
      [slow] Thank you for listening, and I would be happy to answer your questions.
      """
        .trimIndent()
    val sampleTwo =
      """
      Reading fiction does much more than entertain us after school. [pause]
      When we follow characters through difficult choices, we practice empathy and see the world from new perspectives.
      Research also shows that daily reading improves vocabulary, concentration, and creative writing skills.
      [loud] That is why picking up a good book for just fifteen minutes a day can make a lasting difference.
      """
        .trimIndent()

    dao.upsertScript(
      SpeechScriptEntity(
        title = "The Future of Clean Energy",
        subject = "Science & Ecology",
        content = sampleOne,
        wordCount = countWords(sampleOne),
        updatedAt = now,
      )
    )
    dao.upsertScript(
      SpeechScriptEntity(
        title = "Why Reading Fiction Matters",
        subject = "English Literature",
        content = sampleTwo,
        wordCount = countWords(sampleTwo),
        updatedAt = now - 60_000L,
      )
    )
  }

  companion object {
    fun countWords(text: String): Int {
      if (text.isBlank()) return 0
      return ScriptTokenizer.tokenize(text).size
    }

    fun encodeAliasesJson(aliases: Map<String, Set<String>>): String {
      val root = JSONObject()
      for ((key, values) in aliases) {
        val arr = JSONArray()
        values.forEach { arr.put(it) }
        root.put(key, arr)
      }
      return root.toString()
    }

    fun decodeAliasesJson(jsonString: String): Map<String, Set<String>> {
      if (jsonString.isBlank() || jsonString == "{}") return emptyMap()
      return try {
        val root = JSONObject(jsonString)
        val result = mutableMapOf<String, Set<String>>()
        val keys = root.keys()
        while (keys.hasNext()) {
          val k = keys.next()
          val arr = root.optJSONArray(k) ?: continue
          val set = mutableSetOf<String>()
          for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim().lowercase()
            if (v.isNotEmpty()) set.add(v)
          }
          if (set.isNotEmpty()) result[k] = set
        }
        result
      } catch (_: Throwable) {
        emptyMap()
      }
    }
  }
}
