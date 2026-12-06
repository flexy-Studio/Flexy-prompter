package com.example.ai

import android.util.Log
import com.example.speech.ScriptAligner
import com.example.speech.ScriptToken
import com.example.speech.ScriptTokenizer
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

sealed interface AiResyncDecision {
  data class Advance(val nextCompletedWordIndex: Int, val confidence: Double) : AiResyncDecision
  data object Freeze : AiResyncDecision
  data class Error(val message: String) : AiResyncDecision
}

/**
 * Hybrid Gemini AI noise-resync & phonetic preparation service powered by Firebase AI Logic.
 * - Uses `gemini-3.5-flash-lite` (ThinkingLevel.MINIMAL) for ultra-fast classroom noise resync.
 * - Uses `gemini-4-hydrogen` (ThinkingLevel.LOW) with automatic fallback for pre-speech
 *   7th-grader phonetic alias preparation.
 */
class HybridAiResyncService {
  companion object {
    private const val TAG = "HybridAiResync"
    private const val RESYNC_TIMEOUT_MS = 4_500L
    private const val PREP_PRIMARY_TIMEOUT_MS = 20_000L
    private const val PREP_FALLBACK_TIMEOUT_MS = 30_000L

    private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_PHRASES =
      listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded",
      )
  }

  private val resyncSchema =
    Schema.obj(
      properties =
        mapOf(
          "action" to
            Schema.enumeration(
              values = listOf("ADVANCE", "FREEZE"),
              description =
                "ADVANCE only if >= 2 consecutive English script words are confirmed; otherwise FREEZE.",
            ),
          "nextCompletedWordIndex" to
            Schema.integer(
              description =
                "1-based index immediately after the last confirmed spoken word (tokenIndex + 1).",
            ),
          "confidence" to Schema.double(description = "Confidence score between 0.0 and 1.0"),
        )
    )

  private val aliasSchema =
    Schema.obj(
      properties =
        mapOf(
          "entries" to
            Schema.array(
              items =
                Schema.obj(
                  properties =
                    mapOf(
                      "word" to Schema.string(description = "Normalized lowercase script word"),
                      "aliases" to
                        Schema.array(
                          items = Schema.string(),
                          description =
                            "2 to 4 likely ASR mishearings/phonetic spellings for a 7th-grader in a noisy room",
                        ),
                    )
                ),
              description = "Up to 25 trickiest English words from the speech",
            )
        )
    )

  private val fastResyncModel: GenerativeModel by lazy {
    Firebase.ai.generativeModel(
      modelName = "gemini-3.5-flash-lite",
      generationConfig =
        generationConfig {
          responseMimeType = "application/json"
          responseSchema = resyncSchema
          maxOutputTokens = 512
          thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
        },
    )
  }

  private val prepPrimaryModel: GenerativeModel by lazy {
    Firebase.ai.generativeModel(
      modelName = "gemini-4-hydrogen",
      generationConfig =
        generationConfig {
          responseMimeType = "application/json"
          responseSchema = aliasSchema
          maxOutputTokens = 4096
          thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
        },
    )
  }

  private val prepFallbackModel: GenerativeModel by lazy {
    Firebase.ai.generativeModel(
      modelName = "gemini-3.5-flash-lite",
      generationConfig =
        generationConfig {
          responseMimeType = "application/json"
          responseSchema = aliasSchema
          maxOutputTokens = 4096
          thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
        },
    )
  }

  private fun isFirebaseReady(): Boolean = runCatching { FirebaseApp.getInstance() }.isSuccess

  suspend fun resyncFromNoisyHypotheses(
    tokens: List<ScriptToken>,
    anchorIndex: Int,
    recentHypotheses: List<String>,
  ): AiResyncDecision {
    if (!isFirebaseReady() || tokens.isEmpty() || anchorIndex >= tokens.size || recentHypotheses.isEmpty()) {
      return AiResyncDecision.Freeze
    }

    val windowEnd = minOf(tokens.size, anchorIndex + ScriptAligner.MAX_SKIP_WORDS + 14)
    val indexedWindow =
      (anchorIndex until windowEnd).joinToString(" ") { idx -> "[$idx:${tokens[idx].original}]" }
    val hypothesesText = recentHypotheses.take(4).joinToString(" | ")

    val prompt =
      """
      You are an ultra-strict English teleprompter aligner for a 7th-grader speaking in a noisy classroom.
      Current anchor index: $anchorIndex.
      Upcoming script words (max allowed skip is ${ScriptAligner.MAX_SKIP_WORDS} words ahead of $anchorIndex):
      $indexedWindow

      Noisy speech-to-text hypotheses heard right now:
      "$hypothesesText"

      Rules:
      1. Return action="ADVANCE" ONLY if the hypotheses clearly contain at least 2 consecutive matching words from the upcoming script (allowing minor non-native 7th-grader pronunciation or ASR mishearings).
      2. If words were forgotten, you may skip at most ${ScriptAligner.MAX_SKIP_WORDS} words ahead of $anchorIndex (so the first matched word index <= ${anchorIndex + ScriptAligner.MAX_SKIP_WORDS}), provided >= 2 consecutive words match.
      3. If the hypotheses are random off-script chatter, classroom noise, or another language (e.g. Russian), return action="FREEZE" and nextCompletedWordIndex=$anchorIndex.
      """
        .trimIndent()

    return executeResyncPrompt(prompt, tokens.size, anchorIndex)
  }

  suspend fun resyncFromAudioClip(
    wavBytes: ByteArray,
    tokens: List<ScriptToken>,
    anchorIndex: Int,
  ): AiResyncDecision {
    if (!isFirebaseReady() || wavBytes.isEmpty() || tokens.isEmpty() || anchorIndex >= tokens.size) {
      return AiResyncDecision.Freeze
    }

    val windowEnd = minOf(tokens.size, anchorIndex + ScriptAligner.MAX_SKIP_WORDS + 14)
    val indexedWindow =
      (anchorIndex until windowEnd).joinToString(" ") { idx -> "[$idx:${tokens[idx].original}]" }

    val prompt =
      content {
        inlineData(wavBytes, "audio/wav")
        text(
          """
          Listen to this short classroom audio of a 7th-grade student reading an English speech.
          Current anchor index: $anchorIndex.
          Upcoming script words:
          $indexedWindow

          Rules:
          - Ignore background classroom noise, coughs, or non-English speech.
          - If the speaker is clearly reading at least 2 consecutive English words from the upcoming window (even with a non-native accent, and skipping at most ${ScriptAligner.MAX_SKIP_WORDS} forgotten words), return action="ADVANCE" and nextCompletedWordIndex = (index of the last spoken word + 1).
          - If the speaker paused, spoke Russian/another language, or talked off-script, return action="FREEZE" and nextCompletedWordIndex=$anchorIndex.
          """
            .trimIndent()
        )
      }

    return try {
      val jsonStr =
        withTimeout(RESYNC_TIMEOUT_MS) {
          val sb = StringBuilder()
          fastResyncModel.generateContentStream(prompt).collect { chunk ->
            sb.append(chunk.text.orEmpty())
          }
          sb.toString()
        }
      parseResyncDecision(jsonStr, tokens.size, anchorIndex)
    } catch (e: TimeoutCancellationException) {
      AiResyncDecision.Error("ИИ-сверка аудио не успела ответить")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "Audio resync failed", e)
      AiResyncDecision.Error(e.localizedMessage ?: "Ошибка ИИ-сверки аудио")
    }
  }

  suspend fun preparePhoneticAliases(scriptText: String): Result<Map<String, Set<String>>> {
    if (scriptText.isBlank()) return Result.success(emptyMap())
    if (!isFirebaseReady()) {
      return Result.failure(
        IllegalStateException("ИИ-подготовка недоступна в этой сборке без Firebase; сам суфлёр работает локально.")
      )
    }
    val prompt =
      """
      Analyze this English school speech that a 7th-grade student will read aloud in a noisy classroom.
      Identify up to 25 difficult, long, or easily mispronounced English words in the text.
      For each word (normalized lowercase), list 2 to 4 likely speech-recognition mishearings or phonetic variants caused by classroom noise or a 7th-grader's accent.
      Speech text:
      ${scriptText.take(3500)}
      """
        .trimIndent()

    return try {
      val jsonStr =
        runWithPrepFallback { model ->
          val sb = StringBuilder()
          model.generateContentStream(prompt).collect { chunk ->
            sb.append(chunk.text.orEmpty())
          }
          sb.toString()
        }
      val parsed = parseAliasesJson(jsonStr)
      Result.success(parsed)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "Phonetic alias preparation failed", e)
      Result.failure(e)
    }
  }

  private suspend fun executeResyncPrompt(
    promptText: String,
    tokenCount: Int,
    anchorIndex: Int,
  ): AiResyncDecision {
    return try {
      val jsonStr =
        withTimeout(RESYNC_TIMEOUT_MS) {
          val sb = StringBuilder()
          fastResyncModel.generateContentStream(promptText).collect { chunk ->
            sb.append(chunk.text.orEmpty())
          }
          sb.toString()
        }
      parseResyncDecision(jsonStr, tokenCount, anchorIndex)
    } catch (e: TimeoutCancellationException) {
      AiResyncDecision.Error("Таймаут ИИ-сверки")
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "Hypothesis resync failed", e)
      AiResyncDecision.Error(e.localizedMessage ?: "Ошибка ИИ-сверки")
    }
  }

  private fun parseResyncDecision(
    jsonStr: String,
    tokenCount: Int,
    anchorIndex: Int,
  ): AiResyncDecision {
    if (jsonStr.isBlank()) return AiResyncDecision.Freeze
    val obj = JSONObject(jsonStr)
    val action = obj.optString("action", "FREEZE")
    val nextIdx = obj.optInt("nextCompletedWordIndex", anchorIndex)
    val confidence = obj.optDouble("confidence", 0.0)
    val maxAllowedNext = minOf(tokenCount, anchorIndex + ScriptAligner.MAX_SKIP_WORDS + 6)
    return if (
      action == "ADVANCE" &&
        confidence >= 0.65 &&
        nextIdx > anchorIndex &&
        nextIdx <= maxAllowedNext
    ) {
      AiResyncDecision.Advance(nextIdx, confidence)
    } else {
      AiResyncDecision.Freeze
    }
  }

  private fun parseAliasesJson(jsonStr: String): Map<String, Set<String>> {
    if (jsonStr.isBlank()) return emptyMap()
    val obj = JSONObject(jsonStr)
    val entries = obj.optJSONArray("entries") ?: return emptyMap()
    val result = mutableMapOf<String, Set<String>>()
    for (i in 0 until entries.length()) {
      val item = entries.optJSONObject(i) ?: continue
      val base = ScriptTokenizer.normalizeWord(item.optString("word"))
      if (base.isEmpty()) continue
      val arr = item.optJSONArray("aliases") ?: continue
      val set = mutableSetOf<String>()
      for (j in 0 until arr.length()) {
        val alias = ScriptTokenizer.normalizeWord(arr.optString(j))
        if (alias.isNotEmpty() && alias != base) {
          set.add(alias)
        }
      }
      if (set.isNotEmpty()) {
        result[base] = set
      }
    }
    return result
  }

  private suspend fun <T> runWithPrepFallback(block: suspend (GenerativeModel) -> T): T {
    try {
      return withTimeout(PREP_PRIMARY_TIMEOUT_MS) { block(prepPrimaryModel) }
    } catch (e: TimeoutCancellationException) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "Primary prep model timed out; falling back", e)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      if (!isTransientAiFailure(e)) throw e
      Log.w(TAG, "Primary prep model hit transient error; falling back", e)
    }
    return withTimeout(PREP_FALLBACK_TIMEOUT_MS) { block(prepFallbackModel) }
  }

  private fun isTransientAiFailure(e: Exception): Boolean {
    if (e is RequestTimeoutException || e is QuotaExceededException) return true
    if (e is ServerException) {
      val msg = e.message.orEmpty().lowercase()
      if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
      return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
    }
    return false
  }
}
