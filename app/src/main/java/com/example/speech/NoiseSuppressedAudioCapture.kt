package com.example.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Captures a short hardware noise-suppressed 16kHz mono WAV clip when the primary
 * SpeechRecognizer struggles in heavy classroom noise, ensuring zero concurrent mic conflicts.
 */
object NoiseSuppressedAudioCapture {
  private const val SAMPLE_RATE = 16_000

  @SuppressLint("MissingPermission")
  suspend fun recordWavClip(durationMs: Long = 1_800L): ByteArray? =
    withContext(Dispatchers.IO) {
      val minBuf =
        AudioRecord.getMinBufferSize(
          SAMPLE_RATE,
          AudioFormat.CHANNEL_IN_MONO,
          AudioFormat.ENCODING_PCM_16BIT,
        )
      if (minBuf <= 0) return@withContext null

      val bufferSize = maxOf(minBuf * 2, SAMPLE_RATE)
      var recorder: AudioRecord? = null
      var ns: NoiseSuppressor? = null
      var aec: AcousticEchoCanceler? = null

      try {
        recorder =
          AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
          )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
          return@withContext null
        }

        val sessionId = recorder.audioSessionId
        if (NoiseSuppressor.isAvailable()) {
          ns = runCatching { NoiseSuppressor.create(sessionId)?.apply { enabled = true } }.getOrNull()
        }
        if (AcousticEchoCanceler.isAvailable()) {
          aec =
            runCatching { AcousticEchoCanceler.create(sessionId)?.apply { enabled = true } }
              .getOrNull()
        }

        val totalSamplesTarget = ((SAMPLE_RATE * durationMs) / 1000L).toInt()
        val pcmOut = ByteArrayOutputStream(totalSamplesTarget * 2)
        val chunk = ByteArray(minBuf)
        var capturedBytes = 0
        val targetBytes = totalSamplesTarget * 2
        val deadline = System.currentTimeMillis() + durationMs + 400L

        recorder.startRecording()
        while (capturedBytes < targetBytes && System.currentTimeMillis() < deadline) {
          val read = recorder.read(chunk, 0, chunk.size)
          if (read > 0) {
            pcmOut.write(chunk, 0, read)
            capturedBytes += read
          } else if (read < 0) {
            break
          }
        }

        val pcmBytes = pcmOut.toByteArray()
        if (pcmBytes.size < 3_200) return@withContext null
        wrapAsWav(pcmBytes, SAMPLE_RATE)
      } catch (_: Throwable) {
        null
      } finally {
        runCatching { recorder?.stop() }
        runCatching { ns?.release() }
        runCatching { aec?.release() }
        runCatching { recorder?.release() }
      }
    }

  private fun wrapAsWav(pcmData: ByteArray, sampleRate: Int): ByteArray {
    val totalDataLen = pcmData.size + 36
    val byteRate = sampleRate * 2
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray(Charsets.US_ASCII))
    header.putInt(totalDataLen)
    header.put("WAVE".toByteArray(Charsets.US_ASCII))
    header.put("fmt ".toByteArray(Charsets.US_ASCII))
    header.putInt(16) // PCM chunk size
    header.putShort(1) // AudioFormat = PCM
    header.putShort(1) // Channels = 1 (Mono)
    header.putInt(sampleRate)
    header.putInt(byteRate)
    header.putShort(2) // BlockAlign
    header.putShort(16) // BitsPerSample
    header.put("data".toByteArray(Charsets.US_ASCII))
    header.putInt(pcmData.size)

    return ByteArrayOutputStream(44 + pcmData.size).apply {
      write(header.array())
      write(pcmData)
    }.toByteArray()
  }
}
