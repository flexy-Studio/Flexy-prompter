package com.example.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface ListeningStatus {
  data object Idle : ListeningStatus
  data object Listening : ListeningStatus
  data object Restarting : ListeningStatus
  data object PermissionRequired : ListeningStatus
  data object Unavailable : ListeningStatus
}

data class SpeechDiagnosticInfo(
  val isSystemRecognitionAvailable: Boolean = false,
  val isOnDeviceAvailable: Boolean = false,
  val isUsingOfflineMode: Boolean = true,
  val lastErrorCode: Int? = null,
  val lastErrorLabel: String = "Готов к работе",
  val lastHeardText: String = "",
)

/**
 * Resilient streaming English (`en-US`) SpeechRecognizer wrapper.
 * Automatically falls back from strict on-device/offline recognition to standard system
 * recognition on error 12/13 (missing offline pack), syncs anchor on every session end,
 * and exposes live diagnostics.
 */
class EnglishSpeechTracker(
  private val context: Context,
  private val onPartialHypothesis: (List<String>) -> Unit,
  private val onFinalHypothesis: (List<String>) -> Unit,
  private val onNoMatchInNoise: (streak: Int) -> Unit = {},
  private val onSessionCycleComplete: () -> Unit = {},
) {
  private val mainHandler = Handler(Looper.getMainLooper())
  private var recognizer: SpeechRecognizer? = null
  private var isTrackingRequested = false
  private var isListeningSessionActive = false
  private var consecutiveErrors = 0
  private var noMatchStreak = 0
  private var sawSpeechEnergyInSession = false
  // false = обычный (онлайн) распознаватель Google: partial-результаты приходят заметно быстрее.
  // Офлайн включается автоматически только если сети/сервиса нет (см. onError).
  private var allowOnDeviceAndOffline = false
  private var biasingStrings: ArrayList<String> = arrayListOf()

  private val _status = MutableStateFlow<ListeningStatus>(ListeningStatus.Idle)
  val status: StateFlow<ListeningStatus> = _status.asStateFlow()

  private val _rmsLevel = MutableStateFlow(0f)
  val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

  private val _diagnostics = MutableStateFlow(refreshInitialDiagnostics())
  val diagnostics: StateFlow<SpeechDiagnosticInfo> = _diagnostics.asStateFlow()

  private val restartRunnable = Runnable {
    if (isTrackingRequested) {
      startSessionInternal()
    }
  }

  private fun refreshInitialDiagnostics(): SpeechDiagnosticInfo {
    val sysAvail = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    val onDeviceAvail =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
      } else {
        false
      }
    return SpeechDiagnosticInfo(
      isSystemRecognitionAvailable = sysAvail,
      isOnDeviceAvailable = onDeviceAvail,
      isUsingOfflineMode = allowOnDeviceAndOffline,
      lastErrorLabel =
        if (!sysAvail && !onDeviceAvail) {
          "Сервис распознавания речи не найден на устройстве/эмуляторе"
        } else {
          "Готов к работе (en-US)"
        },
    )
  }

  fun refreshDiagnostics() {
    val current = _diagnostics.value
    val sysAvail = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)
    val onDeviceAvail =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
      } else {
        false
      }
    _diagnostics.value =
      current.copy(
        isSystemRecognitionAvailable = sysAvail,
        isOnDeviceAvailable = onDeviceAvail,
        isUsingOfflineMode = allowOnDeviceAndOffline,
      )
  }

  fun isAvailable(): Boolean {
    return SpeechRecognizer.isRecognitionAvailable(context) ||
      (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
  }

  fun updateBiasingStrings(words: List<String>) {
    val clean =
      words
        .asSequence()
        .map { it.trim() }
        .filter { it.length >= 2 }
        .distinct()
        .take(50)
        .toList()
    mainHandler.post {
      biasingStrings = ArrayList(clean)
    }
  }

  fun startTracking() {
    mainHandler.post {
      refreshDiagnostics()
      if (!isAvailable()) {
        isTrackingRequested = false
        _status.value = ListeningStatus.Unavailable
        _diagnostics.value =
          _diagnostics.value.copy(
            lastErrorCode = -1,
            lastErrorLabel = "Google Speech Service недоступен (нет микрофона/сервиса в эмуляторе)",
          )
        return@post
      }
      if (isTrackingRequested && isListeningSessionActive) return@post
      isTrackingRequested = true
      consecutiveErrors = 0
      noMatchStreak = 0
      startSessionInternal()
    }
  }

  fun pauseForExternalAudioCapture() {
    mainHandler.post {
      isTrackingRequested = false
      isListeningSessionActive = false
      mainHandler.removeCallbacks(restartRunnable)
      _rmsLevel.value = 0f
      destroyRecognizerSafely()
    }
  }

  fun stopTracking() {
    mainHandler.post {
      isTrackingRequested = false
      isListeningSessionActive = false
      mainHandler.removeCallbacks(restartRunnable)
      _rmsLevel.value = 0f
      _status.value = ListeningStatus.Idle
      destroyRecognizerSafely()
      onSessionCycleComplete()
    }
  }

  fun release() {
    stopTracking()
  }

  private fun startSessionInternal() {
    if (!isTrackingRequested) return
    mainHandler.removeCallbacks(restartRunnable)
    sawSpeechEnergyInSession = false

    if (recognizer == null) {
      recognizer = createBestRecognizer()
      if (recognizer == null) {
        isTrackingRequested = false
        _status.value = ListeningStatus.Unavailable
        _diagnostics.value =
          _diagnostics.value.copy(lastErrorLabel = "Не удалось инициализировать SpeechRecognizer")
        return
      }
      recognizer?.setRecognitionListener(listener)
    }

    val intent =
      Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 200L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 600L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && biasingStrings.isNotEmpty()) {
          putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(biasingStrings))
          putExtra(RecognizerIntent.EXTRA_ENABLE_BIASING_DEVICE_CONTEXT, true)
        }
        if (allowOnDeviceAndOffline) {
          putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
      }

    try {
      isListeningSessionActive = true
      _status.value = ListeningStatus.Listening
      _diagnostics.value =
        _diagnostics.value.copy(
          isUsingOfflineMode = allowOnDeviceAndOffline,
          lastErrorCode = null,
          lastErrorLabel = if (allowOnDeviceAndOffline) "Поток (Offline-приоритет)" else "Поток (Стандартный ASR)",
        )
      recognizer?.startListening(intent)
    } catch (_: SecurityException) {
      isTrackingRequested = false
      isListeningSessionActive = false
      _status.value = ListeningStatus.PermissionRequired
      _diagnostics.value =
        _diagnostics.value.copy(lastErrorLabel = "Нет разрешения RECORD_AUDIO")
    } catch (e: Throwable) {
      isListeningSessionActive = false
      _diagnostics.value =
        _diagnostics.value.copy(lastErrorLabel = "Ошибка запуска: ${e.localizedMessage ?: "unknown"}")
      scheduleRestart(delayMs = 250L, rebuildRecognizer = true)
    }
  }

  private fun createBestRecognizer(): SpeechRecognizer? {
    return try {
      if (
        allowOnDeviceAndOffline &&
          Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
          SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
      ) {
        SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
      } else if (SpeechRecognizer.isRecognitionAvailable(context)) {
        SpeechRecognizer.createSpeechRecognizer(context)
      } else {
        null
      }
    } catch (_: Throwable) {
      try {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
          SpeechRecognizer.createSpeechRecognizer(context)
        } else {
          null
        }
      } catch (_: Throwable) {
        null
      }
    }
  }

  private fun destroyRecognizerSafely() {
    try {
      recognizer?.cancel()
    } catch (_: Throwable) {}
    try {
      recognizer?.destroy()
    } catch (_: Throwable) {}
    recognizer = null
  }

  private fun scheduleRestart(
    delayMs: Long,
    rebuildRecognizer: Boolean = false,
    keepListeningStatus: Boolean = false,
  ) {
    if (!isTrackingRequested) return
    isListeningSessionActive = false
    if (!keepListeningStatus) {
      _rmsLevel.value = 0f
      _status.value = ListeningStatus.Restarting
    }
    if (rebuildRecognizer) {
      destroyRecognizerSafely()
    }
    mainHandler.removeCallbacks(restartRunnable)
    mainHandler.postDelayed(restartRunnable, delayMs)
  }

  private val listener =
    object : RecognitionListener {
      override fun onReadyForSpeech(params: Bundle?) {
        consecutiveErrors = 0
        if (isTrackingRequested) {
          _status.value = ListeningStatus.Listening
        }
      }

      override fun onBeginningOfSpeech() {
        consecutiveErrors = 0
        sawSpeechEnergyInSession = true
      }

      override fun onRmsChanged(rmsdB: Float) {
        if (!isTrackingRequested) return
        val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        if (normalized > 0.28f) {
          sawSpeechEnergyInSession = true
        }
        _rmsLevel.value = normalized
      }

      override fun onBufferReceived(buffer: ByteArray?) {}

      override fun onEndOfSpeech() {
        _rmsLevel.value = 0f
      }

      override fun onError(error: Int) {
        isListeningSessionActive = false
        _rmsLevel.value = 0f
        onSessionCycleComplete()
        if (!isTrackingRequested) return

        val label = errorCodeToLabel(error)
        _diagnostics.value =
          _diagnostics.value.copy(lastErrorCode = error, lastErrorLabel = label)

        when (error) {
          SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
            isTrackingRequested = false
            _status.value = ListeningStatus.PermissionRequired
          }
          SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
          SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
            // Fallback off on-device/offline pack so online/system ASR can run cleanly
            if (allowOnDeviceAndOffline) {
              allowOnDeviceAndOffline = false
              scheduleRestart(delayMs = 100L, rebuildRecognizer = true)
            } else {
              isTrackingRequested = false
              _status.value = ListeningStatus.Unavailable
            }
          }
          SpeechRecognizer.ERROR_NETWORK,
          SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
          SpeechRecognizer.ERROR_SERVER -> {
            // Нет сети — переключаемся на офлайн-распознавание
            if (!allowOnDeviceAndOffline) {
              allowOnDeviceAndOffline = true
            }
            consecutiveErrors++
            scheduleRestart(delayMs = 60L, rebuildRecognizer = true, keepListeningStatus = true)
          }
          SpeechRecognizer.ERROR_AUDIO -> {
            if (allowOnDeviceAndOffline) {
              allowOnDeviceAndOffline = false
            }
            consecutiveErrors++
            if (consecutiveErrors >= 5) {
              isTrackingRequested = false
              _status.value = ListeningStatus.Unavailable
            } else {
              scheduleRestart(delayMs = 300L, rebuildRecognizer = true)
            }
          }
          SpeechRecognizer.ERROR_NO_MATCH,
          SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
            consecutiveErrors = 0
            if (error == SpeechRecognizer.ERROR_NO_MATCH && sawSpeechEnergyInSession) {
              noMatchStreak++
              onNoMatchInNoise(noMatchStreak)
            }
            if (isTrackingRequested) {
              scheduleRestart(delayMs = 20L, rebuildRecognizer = false, keepListeningStatus = true)
            }
          }
          SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
          SpeechRecognizer.ERROR_CLIENT -> {
            consecutiveErrors++
            val delay = (140L * consecutiveErrors.coerceAtMost(4))
            scheduleRestart(
              delayMs = delay,
              rebuildRecognizer = true,
              keepListeningStatus = consecutiveErrors < 2,
            )
          }
          else -> {
            consecutiveErrors++
            val delay = (180L * consecutiveErrors.coerceAtMost(5))
            scheduleRestart(
              delayMs = delay,
              rebuildRecognizer = true,
              keepListeningStatus = consecutiveErrors < 2,
            )
          }
        }
      }

      override fun onResults(results: Bundle?) {
        isListeningSessionActive = false
        noMatchStreak = 0
        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        if (matches.isNotEmpty()) {
          _diagnostics.value =
            _diagnostics.value.copy(
              lastHeardText = matches.firstOrNull().orEmpty(),
              lastErrorCode = null,
            )
          onFinalHypothesis(matches)
        }
        onSessionCycleComplete()
        if (isTrackingRequested) {
          scheduleRestart(delayMs = 20L, rebuildRecognizer = false, keepListeningStatus = true)
        }
      }

      override fun onPartialResults(partialResults: Bundle?) {
        if (!isTrackingRequested) return
        noMatchStreak = 0
        val matches =
          partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
        if (matches.isNotEmpty()) {
          _diagnostics.value =
            _diagnostics.value.copy(
              lastHeardText = matches.firstOrNull().orEmpty(),
              lastErrorCode = null,
            )
          onPartialHypothesis(matches)
        }
      }

      override fun onEvent(eventType: Int, params: Bundle?) {}
    }

  private fun errorCodeToLabel(error: Int): String =
    when (error) {
      SpeechRecognizer.ERROR_AUDIO -> "Ошибка аудиовхода (ERROR_AUDIO — нет микрофона?)"
      SpeechRecognizer.ERROR_CLIENT -> "Внутренний сброс клиента (ERROR_CLIENT)"
      SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет прав на микрофон"
      SpeechRecognizer.ERROR_NETWORK -> "Сетевая ошибка ASR"
      SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Таймаут сети ASR"
      SpeechRecognizer.ERROR_NO_MATCH -> "Тишина / не распознано"
      SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Распознаватель занят"
      SpeechRecognizer.ERROR_SERVER -> "Сервер распознавания недоступен"
      SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Таймаут ожидания речи"
      12 -> "Офлайн-пакет en-US не установлен — переключение"
      13 -> "Язык временно недоступен — переключение"
      else -> "Код статуса: $error"
    }
}
