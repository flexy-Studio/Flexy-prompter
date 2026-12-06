package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.prompterDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "cueflow_prompter_settings")

data class PrompterSettings(
  val fontSizeSp: Float = 32f,
  val visibleLines: Int = 5, // 0 means unlimited lines
  val unreadOpacity: Float = 0.30f,
  val fallbackWpm: Int = 130,
  val keepScreenOn: Boolean = true,
  val highlightByLetter: Boolean = true,
  val aiNoiseBoostEnabled: Boolean = true,
  val focusGuideEnabled: Boolean = true,
  val memoryBlurEnabled: Boolean = false,
  val countdownEnabled: Boolean = true,
  val volumeKeysEnabled: Boolean = true,
  val targetDurationSec: Int = 120,
  val sparkParticlesEnabled: Boolean = true,
)

class SettingsRepository(private val context: Context) {
  private object Keys {
    val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
    val VISIBLE_LINES = intPreferencesKey("visible_lines")
    val UNREAD_OPACITY = floatPreferencesKey("unread_opacity")
    val FALLBACK_WPM = intPreferencesKey("fallback_wpm")
    val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
    val HIGHLIGHT_BY_LETTER = booleanPreferencesKey("highlight_by_letter")
    val AI_NOISE_BOOST = booleanPreferencesKey("ai_noise_boost")
    val FOCUS_GUIDE = booleanPreferencesKey("focus_guide")
    val MEMORY_BLUR = booleanPreferencesKey("memory_blur")
    val COUNTDOWN_ENABLED = booleanPreferencesKey("countdown_enabled")
    val VOLUME_KEYS = booleanPreferencesKey("volume_keys")
    val TARGET_DURATION_SEC = intPreferencesKey("target_duration_sec")
    val SPARK_PARTICLES = booleanPreferencesKey("spark_particles_enabled")
  }

  val settings: Flow<PrompterSettings> =
    context.prompterDataStore.data
      .catch { exception ->
        if (exception is IOException) {
          emit(androidx.datastore.preferences.core.emptyPreferences())
        } else {
          throw exception
        }
      }
      .map { prefs ->
        PrompterSettings(
          fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 32f).coerceIn(18f, 56f),
          visibleLines = (prefs[Keys.VISIBLE_LINES] ?: 5).coerceIn(0, 10),
          unreadOpacity = (prefs[Keys.UNREAD_OPACITY] ?: 0.30f).coerceIn(0.12f, 0.60f),
          fallbackWpm = (prefs[Keys.FALLBACK_WPM] ?: 130).coerceIn(60, 240),
          keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
          highlightByLetter = prefs[Keys.HIGHLIGHT_BY_LETTER] ?: true,
          aiNoiseBoostEnabled = prefs[Keys.AI_NOISE_BOOST] ?: true,
          focusGuideEnabled = prefs[Keys.FOCUS_GUIDE] ?: true,
          memoryBlurEnabled = prefs[Keys.MEMORY_BLUR] ?: false,
          countdownEnabled = prefs[Keys.COUNTDOWN_ENABLED] ?: true,
          volumeKeysEnabled = prefs[Keys.VOLUME_KEYS] ?: true,
          targetDurationSec = (prefs[Keys.TARGET_DURATION_SEC] ?: 120).coerceIn(30, 600),
          sparkParticlesEnabled = prefs[Keys.SPARK_PARTICLES] ?: true,
        )
      }

  suspend fun updateFontSize(sizeSp: Float) {
    context.prompterDataStore.edit { it[Keys.FONT_SIZE_SP] = sizeSp.coerceIn(18f, 56f) }
  }

  suspend fun updateVisibleLines(lines: Int) {
    context.prompterDataStore.edit { it[Keys.VISIBLE_LINES] = lines.coerceIn(0, 10) }
  }

  suspend fun updateUnreadOpacity(opacity: Float) {
    context.prompterDataStore.edit { it[Keys.UNREAD_OPACITY] = opacity.coerceIn(0.12f, 0.60f) }
  }

  suspend fun updateFallbackWpm(wpm: Int) {
    context.prompterDataStore.edit { it[Keys.FALLBACK_WPM] = wpm.coerceIn(60, 240) }
  }

  suspend fun updateHighlightByLetter(enabled: Boolean) {
    context.prompterDataStore.edit { it[Keys.HIGHLIGHT_BY_LETTER] = enabled }
  }

  suspend fun updateAiNoiseBoost(enabled: Boolean) {
    context.prompterDataStore.edit { it[Keys.AI_NOISE_BOOST] = enabled }
  }

  suspend fun updateFocusGuide(enabled: Boolean) {
    context.prompterDataStore.edit { it[Keys.FOCUS_GUIDE] = enabled }
  }

  suspend fun updateMemoryBlur(enabled: Boolean) {
    context.prompterDataStore.edit { it[Keys.MEMORY_BLUR] = enabled }
  }

  suspend fun updateCountdownEnabled(enabled: Boolean) {
    context.prompterDataStore.edit { it[Keys.COUNTDOWN_ENABLED] = enabled }
  }

  suspend fun updateVolumeKeysEnabled(enabled: Boolean) {
    context.prompterDataStore.edit { it[Keys.VOLUME_KEYS] = enabled }
  }

  suspend fun updateTargetDurationSec(seconds: Int) {
    context.prompterDataStore.edit { it[Keys.TARGET_DURATION_SEC] = seconds.coerceIn(30, 600) }
  }

  suspend fun updateSparkParticlesEnabled(enabled: Boolean) {
    context.prompterDataStore.edit { it[Keys.SPARK_PARTICLES] = enabled }
  }
}
