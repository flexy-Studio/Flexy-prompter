package com.example.speech

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.math.log10
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Локальный потоковый (streaming) распознаватель английской речи на базе Vosk.
 *
 * Почему он быстрее системного SpeechRecognizer:
 *  - микрофон читается НЕПРЕРЫВНО маленькими кусками по 40 мс — нет перезапусков между фразами
 *    и потерянных слов в паузах;
 *  - распознавание идёт на устройстве, без сети и без очередей на стороне Google;
 *  - промежуточный результат (partial) отдаётся после каждого куска аудио.
 *
 * Публичный API полностью совпадает с [EnglishSpeechTracker], поэтому в ViewModel достаточно
 * заменить имя класса.
 *
 * Модель: положи распакованную папку vosk-model-small-en-us-0.15 в
 *   app/src/main/assets/vosk-model-en/
 * (внутри должны лежать папки am, conf, graph, ivector). При первом запуске модель копируется
 * во внутреннее хранилище приложения.
 */
class VoskSpeechTracker(
  private val context: Context,
  private val onPartialHypothesis: (List<String>) -> Unit,
  private val onFinalHypothesis: (List<String>) -> Unit,
  private val onNoMatchInNoise: (streak: Int) -> Unit = {},
  private val onSessionCycleComplete: () -> Unit = {},
) {
  private companion object {
    const val SAMPLE_RATE = 16_000
    const val CHUNK_SAMPLES = 640 // 40 мс аудио за один проход цикла
    const val MODEL_ASSET_DIR = "vosk-model-en"
    const val MODEL_LOCAL_DIR = "vosk-model-en"
    const val MODEL_VERSION = "small-en-us-0.15-v1" // поменяй, если заменишь модель
    const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    const val USE_NOISE_SUPPRESSOR = true
    const val NOISE_STREAK_MS = 2_500L

    private val modelLock = Any()

    @Volatile private var sharedModel: Model? = null
  }

  private val appContext = context.applicationContext
  private val mainHandler = Handler(Looper.getMainLooper())

  @Volatile private var isTrackingRequested = false
  @Volatile private var sessionToken = 0
  private var worker: Thread? = null

  private val _status = MutableStateFlow<ListeningStatus>(ListeningStatus.Idle)
  val status: StateFlow<ListeningStatus> = _status.asStateFlow()

  private val _rmsLevel = MutableStateFlow(0f)
  val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

  private val _diagnostics =
    MutableStateFlow(
      SpeechDiagnosticInfo(
        isSystemRecognitionAvailable = true,
        isOnDeviceAvailable = true,
        isUsingOfflineMode = true,
        lastErrorLabel = "Готов к работе (локальный Vosk, en-US)",
      )
    )
  val diagnostics: StateFlow<SpeechDiagnosticInfo> = _diagnostics.asStateFlow()

  init {
    // Прогреваем модель заранее, чтобы старт суфлёра был мгновенным.
    Thread({ runCatching { ensureModel() } }, "vosk-preload").apply {
      priority = Thread.NORM_PRIORITY
      start()
    }
  }

  fun refreshDiagnostics() {
    _diagnostics.value =
      _diagnostics.value.copy(
        isSystemRecognitionAvailable = true,
        isOnDeviceAvailable = sharedModel != null || modelAssetsPresent(),
        isUsingOfflineMode = true,
      )
  }

  fun isAvailable(): Boolean = sharedModel != null || modelAssetsPresent()

  /** В Vosk подсказки-слова не используются, метод оставлен для совместимости. */
  @Suppress("UNUSED_PARAMETER") fun updateBiasingStrings(words: List<String>) {}

  fun startTracking() {
    mainHandler.post {
      if (isTrackingRequested && worker?.isAlive == true) return@post
      val granted =
        ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.RECORD_AUDIO) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        isTrackingRequested = false
        _status.value = ListeningStatus.PermissionRequired
        _diagnostics.value = _diagnostics.value.copy(lastErrorLabel = "Нет разрешения RECORD_AUDIO")
        return@post
      }
      isTrackingRequested = true
      val token = ++sessionToken
      val previous = worker
      // Пока модель грузится — показываем Restarting (ViewModel считает это активным состоянием).
      _status.value = if (sharedModel != null) ListeningStatus.Listening else ListeningStatus.Restarting
      worker =
        Thread({
            runCatching { previous?.join(1_000L) }
            runLoop(token)
          }, "vosk-asr")
          .apply {
            priority = Thread.MAX_PRIORITY
            start()
          }
    }
  }

  fun pauseForExternalAudioCapture() {
    mainHandler.post {
      isTrackingRequested = false
      sessionToken++
      _rmsLevel.value = 0f
    }
  }

  fun stopTracking() {
    mainHandler.post {
      isTrackingRequested = false
      sessionToken++
      _rmsLevel.value = 0f
      _status.value = ListeningStatus.Idle
      onSessionCycleComplete()
    }
  }

  fun release() {
    stopTracking()
  }

  // ---------------------------------------------------------------------------------------------
  // Основной цикл: микрофон -> Vosk -> гипотезы
  // ---------------------------------------------------------------------------------------------

  @SuppressLint("MissingPermission")
  private fun runLoop(token: Int) {
    fun alive() = isTrackingRequested && token == sessionToken

    val model =
      try {
        ensureModel()
      } catch (t: Throwable) {
        postFailure("Не удалось загрузить модель Vosk: ${t.localizedMessage ?: "unknown"}")
        return
      }
    if (model == null) {
      postFailure("Модель распознавания недоступна")
      return
    }
    if (!alive()) return

    val minBuf =
      AudioRecord.getMinBufferSize(
        SAMPLE_RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
      )
    if (minBuf <= 0) {
      postFailure("Микрофон недоступен (getMinBufferSize=$minBuf)")
      return
    }

    var recorder: AudioRecord? = null
    var ns: NoiseSuppressor? = null
    var aec: AcousticEchoCanceler? = null
    var recognizer: Recognizer? = null

    try {
      recorder =
        AudioRecord(
          MediaRecorder.AudioSource.VOICE_RECOGNITION,
          SAMPLE_RATE,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
          maxOf(minBuf * 2, CHUNK_SAMPLES * 2 * 4),
        )
      if (recorder.state != AudioRecord.STATE_INITIALIZED) {
        postFailure("AudioRecord не инициализировался (занят микрофон или нет прав)")
        return
      }
      if (USE_NOISE_SUPPRESSOR) {
        val sid = recorder.audioSessionId
        if (NoiseSuppressor.isAvailable()) {
          ns = runCatching { NoiseSuppressor.create(sid)?.apply { enabled = true } }.getOrNull()
        }
        if (AcousticEchoCanceler.isAvailable()) {
          aec = runCatching { AcousticEchoCanceler.create(sid)?.apply { enabled = true } }.getOrNull()
        }
      }

      recognizer = Recognizer(model, SAMPLE_RATE.toFloat())

      recorder.startRecording()
      postStatus(ListeningStatus.Listening, "Vosk: слушаю (локально)")

      val buffer = ShortArray(CHUNK_SAMPLES)
      var lastPartial = ""
      var noiseFloorDb = -55.0
      var loudSinceMs = 0L
      var noiseStreak = 0

      while (alive()) {
        val read = recorder.read(buffer, 0, buffer.size)
        if (read < 0) {
          postFailure("Ошибка чтения микрофона ($read)")
          break
        }
        if (read == 0) continue

        // --- уровень голоса (для индикатора и предиктора) ---
        var sumSq = 0.0
        for (i in 0 until read) {
          val s = buffer[i].toDouble()
          sumSq += s * s
        }
        val rms = sqrt(sumSq / read) / 32768.0
        val db = if (rms > 1e-6) 20.0 * log10(rms) else -100.0
        noiseFloorDb =
          if (db < noiseFloorDb) db else minOf(noiseFloorDb + 0.004, db)
        noiseFloorDb = noiseFloorDb.coerceIn(-65.0, -38.0)
        val level = ((db - noiseFloorDb - 5.0) / 25.0).coerceIn(0.0, 1.0).toFloat()
        _rmsLevel.value = level

        // --- распознавание ---
        val endpoint = recognizer.acceptWaveForm(buffer, read)
        if (endpoint) {
          val text = cleanHypothesis(parseJson(recognizer.result, "text"))
          lastPartial = ""
          if (text.isNotEmpty()) {
            loudSinceMs = 0L
            noiseStreak = 0
            postFinal(text)
          }
          mainHandler.post { onSessionCycleComplete() }
        } else {
          val partial = cleanHypothesis(parseJson(recognizer.partialResult, "partial"))
          if (partial.isNotEmpty() && partial != lastPartial) {
            lastPartial = partial
            loudSinceMs = 0L
            noiseStreak = 0
            postPartial(partial)
          }
        }

        // --- «громко, но ничего не распознано» (шум) ---
        if (level >= 0.5f && lastPartial.isEmpty()) {
          val now = System.currentTimeMillis()
          if (loudSinceMs == 0L) loudSinceMs = now
          if (now - loudSinceMs >= NOISE_STREAK_MS) {
            noiseStreak++
            loudSinceMs = now
            val streak = noiseStreak
            mainHandler.post { if (isTrackingRequested) onNoMatchInNoise(streak) }
          }
        } else if (level < 0.3f) {
          loudSinceMs = 0L
        }
      }
    } catch (t: Throwable) {
      postFailure("Ошибка распознавания: ${t.localizedMessage ?: t.javaClass.simpleName}")
    } finally {
      runCatching { recorder?.stop() }
      runCatching { ns?.release() }
      runCatching { aec?.release() }
      runCatching { recorder?.release() }
      runCatching { recognizer?.close() }
      if (token == sessionToken) {
        mainHandler.post { _rmsLevel.value = 0f }
      }
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Вспомогательное
  // ---------------------------------------------------------------------------------------------

  private fun postPartial(text: String) {
    mainHandler.post {
      if (!isTrackingRequested) return@post
      _diagnostics.value = _diagnostics.value.copy(lastHeardText = text, lastErrorCode = null)
      onPartialHypothesis(listOf(text))
    }
  }

  private fun postFinal(text: String) {
    mainHandler.post {
      if (!isTrackingRequested) return@post
      _diagnostics.value = _diagnostics.value.copy(lastHeardText = text, lastErrorCode = null)
      onFinalHypothesis(listOf(text))
    }
  }

  private fun postStatus(status: ListeningStatus, label: String) {
    mainHandler.post {
      if (!isTrackingRequested) return@post
      _status.value = status
      _diagnostics.value = _diagnostics.value.copy(lastErrorCode = null, lastErrorLabel = label)
    }
  }

  private fun postFailure(label: String) {
    mainHandler.post {
      isTrackingRequested = false
      _rmsLevel.value = 0f
      _status.value = ListeningStatus.Unavailable
      _diagnostics.value = _diagnostics.value.copy(lastErrorCode = -1, lastErrorLabel = label)
    }
  }

  private fun parseJson(json: String?, key: String): String =
    try {
      if (json.isNullOrBlank()) "" else JSONObject(json).optString(key, "")
    } catch (_: Throwable) {
      ""
    }

  /** Убирает служебный токен [unk] и лишние пробелы. */
  private fun cleanHypothesis(raw: String): String =
    raw.replace("[unk]", " ").replace(Regex("\\s+"), " ").trim()

  private fun modelAssetsPresent(): Boolean =
    runCatching { appContext.assets.list(MODEL_ASSET_DIR)?.isNotEmpty() == true }.getOrDefault(false)

  /** Загружает модель один раз на весь процесс; при первом запуске копирует её из assets. */
  private fun ensureModel(): Model? {
    sharedModel?.let { return it }
    synchronized(modelLock) {
      sharedModel?.let { return it }
      val dir = File(appContext.filesDir, MODEL_LOCAL_DIR)
      val marker = File(dir, ".ready")
      val ready = marker.exists() && runCatching { marker.readText() }.getOrNull() == MODEL_VERSION
      if (!ready) {
        if (modelAssetsPresent()) {
          postModelLabel("Копирую модель распознавания…")
          dir.deleteRecursively()
          copyAssetDir(MODEL_ASSET_DIR, dir)
        } else {
          // Модели нет в сборке — скачиваем при первом запуске (один раз, ~40 МБ).
          downloadModel(dir)
        }
        marker.writeText(MODEL_VERSION)
      }
      LibVosk.setLogLevel(LogLevel.WARNINGS)
      val model = Model(dir.absolutePath)
      sharedModel = model
      return model
    }
  }

  private fun postModelLabel(label: String) {
    mainHandler.post { _diagnostics.value = _diagnostics.value.copy(lastErrorLabel = label) }
  }

  /** Скачивает zip с моделью и распаковывает во внутреннее хранилище (без верхней папки). */
  private fun downloadModel(dir: File) {
    val tmp = File(appContext.cacheDir, "vosk-model.zip")
    var conn: HttpURLConnection? = null
    try {
      postModelLabel("Скачиваю модель распознавания… 0%")
      conn = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
      }
      conn.connect()
      if (conn.responseCode != HttpURLConnection.HTTP_OK) {
        throw IOException("HTTP ${conn.responseCode}")
      }
      val total = conn.contentLengthLong
      var done = 0L
      var lastPct = -1
      conn.inputStream.use { input ->
        tmp.outputStream().use { output ->
          val buf = ByteArray(64 * 1024)
          while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            done += n
            if (total > 0) {
              val pct = (done * 100 / total).toInt()
              if (pct != lastPct && pct % 5 == 0) {
                lastPct = pct
                postModelLabel("Скачиваю модель распознавания… $pct%")
              }
            }
          }
        }
      }

      postModelLabel("Распаковываю модель…")
      dir.deleteRecursively()
      dir.mkdirs()
      val rootPath = dir.canonicalPath
      ZipInputStream(tmp.inputStream().buffered()).use { zin ->
        var entry = zin.nextEntry
        while (entry != null) {
          val relative = entry.name.substringAfter('/', "")
          if (relative.isNotEmpty()) {
            val out = File(dir, relative)
            if (!out.canonicalPath.startsWith(rootPath)) throw IOException("bad zip entry")
            if (entry.isDirectory) {
              out.mkdirs()
            } else {
              out.parentFile?.mkdirs()
              out.outputStream().use { zin.copyTo(it) }
            }
          }
          zin.closeEntry()
          entry = zin.nextEntry
        }
      }
      if (!File(dir, "am").exists()) throw IOException("в архиве нет папки am")
    } catch (t: Throwable) {
      dir.deleteRecursively()
      throw IOException(
        "не удалось скачать модель (нужен интернет при первом запуске): ${t.localizedMessage ?: t.javaClass.simpleName}",
        t,
      )
    } finally {
      runCatching { conn?.disconnect() }
      runCatching { tmp.delete() }
    }
  }

  private fun copyAssetDir(assetPath: String, target: File) {
    val assets = appContext.assets
    val children = assets.list(assetPath) ?: emptyArray()
    if (children.isEmpty()) {
      try {
        target.parentFile?.mkdirs()
        assets.open(assetPath).use { input -> target.outputStream().use { input.copyTo(it) } }
      } catch (_: IOException) {
        // пустая папка — пропускаем
      }
    } else {
      target.mkdirs()
      for (child in children) {
        copyAssetDir("$assetPath/$child", File(target, child))
      }
    }
  }
}
