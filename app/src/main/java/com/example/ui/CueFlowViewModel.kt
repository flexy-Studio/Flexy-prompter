package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.ai.AiResyncDecision
import com.example.ai.HybridAiResyncService
import com.example.data.local.CueFlowDatabase
import com.example.data.local.PrompterSettings
import com.example.data.local.SettingsRepository
import com.example.data.local.SpeechScriptEntity
import com.example.data.repository.ScriptsRepository
import com.example.speech.AlignmentProgress
import com.example.speech.CueMarker
import com.example.speech.EnglishSpeechTracker
import com.example.speech.ListeningStatus
import com.example.speech.NoiseSuppressedAudioCapture
import com.example.speech.ScriptAligner
import com.example.speech.ScriptToken
import com.example.speech.ScriptTokenizer
import com.example.speech.SpeechDiagnosticInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OrientationMode {
  AUTO,
  LANDSCAPE,
  PORTRAIT,
}

data class LibraryUiState(
  val scripts: List<SpeechScriptEntity> = emptyList(),
  val featuredScript: SpeechScriptEntity? = null,
  val totalWords: Int = 0,
  val searchQuery: String = "",
  val selectedSubject: String? = null,
  val availableSubjects: List<String> = emptyList(),
  val isLoading: Boolean = true,
)

sealed interface AiPrepUiState {
  data object Idle : AiPrepUiState
  data object Loading : AiPrepUiState
  data class Ready(val wordCount: Int) : AiPrepUiState
  data class Error(val message: String) : AiPrepUiState
}

data class TeleprompterUiState(
  val script: SpeechScriptEntity? = null,
  val tokens: List<ScriptToken> = emptyList(),
  val cueMarkers: List<CueMarker> = emptyList(),
  val phoneticAliases: Map<String, Set<String>> = emptyMap(),
  val alignment: AlignmentProgress = AlignmentProgress(0, 0, 0f, 0),
  val settings: PrompterSettings = PrompterSettings(),
  val listeningStatus: ListeningStatus = ListeningStatus.Idle,
  val diagnosticInfo: SpeechDiagnosticInfo = SpeechDiagnosticInfo(),
  val rmsLevel: Float = 0f,
  val isStealthAmoled: Boolean = false,
  val isStealthOverlayVisible: Boolean = false,
  val isAutoScrollActive: Boolean = false,
  val isSettingsSheetOpen: Boolean = false,
  val isDiagnosticsSheetOpen: Boolean = false,
  val isAiResyncing: Boolean = false,
  val isOffScriptFrozen: Boolean = false,
  val aiNotice: String? = null,
  val countdownRemaining: Int? = null,
  val elapsedSeconds: Int = 0,
  val liveWpm: Int = 0,
  val orientationMode: OrientationMode = OrientationMode.AUTO,
)

class CueFlowViewModel(
  application: Application,
  private val scriptsRepository: ScriptsRepository,
  private val settingsRepository: SettingsRepository,
) : AndroidViewModel(application) {

  private val aligner = ScriptAligner()
  private val aiService = HybridAiResyncService()

  private var utteranceAnchorWordIndex = 0
  private var currentTokens: List<ScriptToken> = emptyList()
  private var currentAliases: Map<String, Set<String>> = emptyMap()
  private var autoScrollJob: Job? = null
  private var aiResyncJob: Job? = null
  private var countdownJob: Job? = null
  private var timerJob: Job? = null
  private var loadScriptJob: Job? = null
  private var predictorJob: Job? = null
  private var confirmedAlignment = AlignmentProgress(0, 0, 0f, 0)
  private var lastAiResyncAttemptMs = 0L
  private var lastMatchTimestampMs = 0L
  private var lastVoiceEnergyMs = 0L
  private var recentNoisyHypotheses = mutableListOf<String>()

  // Rolling word timestamps for live WPM calculation
  private val wordAdvanceTimestamps = ArrayDeque<Pair<Long, Int>>()

  private val searchQuery = MutableStateFlow("")
  private val selectedSubject = MutableStateFlow<String?>(null)

  private val _aiPrepState = MutableStateFlow<AiPrepUiState>(AiPrepUiState.Idle)
  val aiPrepState: StateFlow<AiPrepUiState> = _aiPrepState.asStateFlow()

  val libraryUiState: StateFlow<LibraryUiState> =
    combine(scriptsRepository.allScripts, searchQuery, selectedSubject) { scripts, query, subject ->
        val subjects = scripts.map { it.subject }.distinct().sorted()
        val featured =
          scripts.maxByOrNull { it.lastPracticedAt ?: it.updatedAt }
        val filtered =
          scripts.filter { item ->
            val matchesSubject = subject == null || item.subject == subject
            val matchesQuery =
              query.isBlank() ||
                item.title.contains(query, ignoreCase = true) ||
                item.content.contains(query, ignoreCase = true) ||
                item.subject.contains(query, ignoreCase = true)
            matchesSubject && matchesQuery
          }
        LibraryUiState(
          scripts = filtered,
          featuredScript = featured,
          totalWords = scripts.sumOf { it.wordCount },
          searchQuery = query,
          selectedSubject = subject,
          availableSubjects = subjects,
          isLoading = false,
        )
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(isLoading = true),
      )

  private val _teleprompterState = MutableStateFlow(TeleprompterUiState())
  val teleprompterState: StateFlow<TeleprompterUiState> = _teleprompterState.asStateFlow()

  private val speechTracker =
    EnglishSpeechTracker(
      context = application.applicationContext,
      onPartialHypothesis = { candidates -> handleHypothesis(candidates, isFinal = false) },
      onFinalHypothesis = { candidates -> handleHypothesis(candidates, isFinal = true) },
      onNoMatchInNoise = { streak -> handleNoMatchInNoise(streak) },
      onSessionCycleComplete = { syncAnchorToCurrentProgress() },
    )

  init {
    viewModelScope.launch { scriptsRepository.seedInitialSamplesIfEmpty() }
    viewModelScope.launch {
      settingsRepository.settings.collect { prefs ->
        _teleprompterState.update { it.copy(settings = prefs) }
      }
    }
    viewModelScope.launch {
      speechTracker.status.collect { status ->
        _teleprompterState.update { it.copy(listeningStatus = status) }
      }
    }
    viewModelScope.launch {
      speechTracker.rmsLevel.collect { rms ->
        if (rms >= 0.22f) {
          lastVoiceEnergyMs = System.currentTimeMillis()
        }
        _teleprompterState.update { it.copy(rmsLevel = rms) }
      }
    }
    viewModelScope.launch {
      speechTracker.diagnostics.collect { diag ->
        _teleprompterState.update { it.copy(diagnosticInfo = diag) }
      }
    }
  }

  fun updateSearchQuery(query: String) {
    searchQuery.value = query
  }

  fun selectSubjectFilter(subject: String?) {
    selectedSubject.value = if (selectedSubject.value == subject) null else subject
  }

  suspend fun getScriptById(id: Long): SpeechScriptEntity? {
    return scriptsRepository.getScript(id)
  }

  suspend fun saveScript(id: Long, title: String, subject: String, content: String): Long {
    return scriptsRepository.saveScript(id = id, title = title, subject = subject, content = content)
  }

  fun prepareAiAliasesForScript(scriptId: Long, content: String) {
    if (content.isBlank()) return
    viewModelScope.launch {
      _aiPrepState.value = AiPrepUiState.Loading
      val result = aiService.preparePhoneticAliases(content)
      result.fold(
        onSuccess = { aliases ->
          scriptsRepository.updatePhoneticAliases(scriptId, aliases)
          if (_teleprompterState.value.script?.id == scriptId) {
            currentAliases = aliases
            _teleprompterState.update { it.copy(phoneticAliases = aliases) }
          }
          _aiPrepState.value = AiPrepUiState.Ready(aliases.size)
        },
        onFailure = { err ->
          _aiPrepState.value =
            AiPrepUiState.Error(err.localizedMessage ?: "Не удалось подготовить ИИ-словарь")
        },
      )
    }
  }

  fun resetAiPrepState() {
    _aiPrepState.value = AiPrepUiState.Idle
  }

  fun deleteScript(id: Long) {
    viewModelScope.launch { scriptsRepository.deleteScript(id) }
  }

  fun loadScriptForTeleprompter(scriptId: Long) {
    loadScriptJob?.cancel()
    stopAllPlayback()
    loadScriptJob =
      viewModelScope.launch {
        val script = scriptsRepository.getScript(scriptId) ?: return@launch
        scriptsRepository.markPracticed(scriptId)
        val (parsed, aliases) =
          withContext(Dispatchers.Default) {
            ScriptTokenizer.parse(script.content) to
              ScriptsRepository.decodeAliasesJson(script.phoneticAliasesJson)
          }
        currentTokens = parsed.tokens
        currentAliases = aliases
        utteranceAnchorWordIndex = 0
        confirmedAlignment = AlignmentProgress(0, 0, 0f, 0)
        lastMatchTimestampMs = System.currentTimeMillis()
        lastVoiceEnergyMs = 0L
        recentNoisyHypotheses.clear()
        wordAdvanceTimestamps.clear()
        speechTracker.refreshDiagnostics()
        pushUpcomingBiasingWords(0)
        _teleprompterState.update {
          it.copy(
            script = script,
            tokens = parsed.tokens,
            cueMarkers = parsed.cueMarkers,
            phoneticAliases = aliases,
            alignment = AlignmentProgress(0, 0, 0f, 0),
            isStealthAmoled = false,
            isStealthOverlayVisible = false,
            isAutoScrollActive = false,
            isSettingsSheetOpen = false,
            isDiagnosticsSheetOpen = false,
            isAiResyncing = false,
            isOffScriptFrozen = false,
            aiNotice = null,
            countdownRemaining = null,
            elapsedSeconds = 0,
            liveWpm = 0,
            orientationMode = OrientationMode.AUTO,
          )
        }
        if (aliases.isEmpty() && _teleprompterState.value.settings.aiNoiseBoostEnabled) {
          prepareAiAliasesForScript(scriptId, script.content)
        }
      }
  }

  fun startVoiceTracking() {
    stopAutoScroll()
    countdownJob?.cancel()
    lastMatchTimestampMs = System.currentTimeMillis()
    pushUpcomingBiasingWords(utteranceAnchorWordIndex)
    _teleprompterState.update {
      it.copy(isOffScriptFrozen = false, aiNotice = null, countdownRemaining = null)
    }
    startSpeechTimer()
    speechTracker.startTracking()
    startAcousticPredictorLoop()
  }

  fun pauseVoiceTracking() {
    countdownJob?.cancel()
    aiResyncJob?.cancel()
    stopAcousticPredictorLoop()
    pauseSpeechTimer()
    speechTracker.stopTracking()
    syncAnchorToCurrentProgress()
    _teleprompterState.update { it.copy(isAiResyncing = false, countdownRemaining = null) }
  }

  fun toggleVoiceTracking() {
    val state = _teleprompterState.value
    if (state.countdownRemaining != null) {
      countdownJob?.cancel()
      _teleprompterState.update { it.copy(countdownRemaining = null) }
      return
    }
    val status = state.listeningStatus
    if (status is ListeningStatus.Listening || status is ListeningStatus.Restarting) {
      pauseVoiceTracking()
    } else if (state.settings.countdownEnabled && state.alignment.completedWordCount == 0) {
      startWithCountdown { startVoiceTracking() }
    } else {
      startVoiceTracking()
    }
  }

  fun toggleAutoScroll() {
    val state = _teleprompterState.value
    if (state.isAutoScrollActive) {
      stopAutoScroll()
    } else {
      pauseVoiceTracking()
      if (state.settings.countdownEnabled && state.alignment.completedWordCount == 0) {
        startWithCountdown { startAutoScroll() }
      } else {
        startAutoScroll()
      }
    }
  }

  private fun startWithCountdown(onComplete: () -> Unit) {
    countdownJob?.cancel()
    countdownJob =
      viewModelScope.launch {
        for (sec in 3 downTo 1) {
          _teleprompterState.update { it.copy(countdownRemaining = sec) }
          delay(750L)
        }
        _teleprompterState.update { it.copy(countdownRemaining = null) }
        onComplete()
      }
  }

  private fun startSpeechTimer() {
    if (timerJob?.isActive == true) return
    timerJob =
      viewModelScope.launch {
        while (isActive) {
          delay(1_000L)
          _teleprompterState.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
        }
      }
  }

  private fun pauseSpeechTimer() {
    timerJob?.cancel()
    timerJob = null
  }

  private fun startAutoScroll() {
    autoScrollJob?.cancel()
    startSpeechTimer()
    _teleprompterState.update {
      it.copy(isAutoScrollActive = true, isOffScriptFrozen = false, countdownRemaining = null)
    }
    autoScrollJob =
      viewModelScope.launch {
        while (isActive) {
          val state = _teleprompterState.value
          val tokens = state.tokens
          if (tokens.isEmpty()) break
          val currentWord = state.alignment.completedWordCount
          if (currentWord >= tokens.size) {
            _teleprompterState.update { it.copy(isAutoScrollActive = false) }
            pauseSpeechTimer()
            break
          }
          val wpm = state.settings.fallbackWpm.coerceIn(60, 240)
          val msPerWord = (60_000L / wpm).coerceAtLeast(180L)
          val steps = 4
          val stepDelay = msPerWord / steps
          for (step in 1..steps) {
            if (!isActive || !_teleprompterState.value.isAutoScrollActive) break
            val frac = step.toFloat() / steps.toFloat()
            val token = tokens[currentWord]
            val charLimit =
              (token.original.length * frac).toInt().coerceIn(1, token.original.length)
            val newAlignment =
              if (step == steps) {
                val nextCompleted = currentWord + 1
                utteranceAnchorWordIndex = nextCompleted
                recordWordProgressForWpm(nextCompleted)
                AlignmentProgress(
                  completedWordCount = nextCompleted,
                  activeWordIndex = nextCompleted,
                  activeWordCharFraction = 0f,
                  matchedCharEndOffset = token.endChar,
                  didMatchInThisHypothesis = true,
                )
              } else {
                AlignmentProgress(
                  completedWordCount = currentWord,
                  activeWordIndex = currentWord,
                  activeWordCharFraction = frac,
                  matchedCharEndOffset = token.startChar + charLimit,
                  didMatchInThisHypothesis = true,
                )
              }
            _teleprompterState.update { it.copy(alignment = newAlignment) }
            delay(stepDelay)
          }
        }
      }
  }

  private fun stopAutoScroll() {
    autoScrollJob?.cancel()
    autoScrollJob = null
    pauseSpeechTimer()
    _teleprompterState.update { it.copy(isAutoScrollActive = false) }
  }

  fun resetTeleprompterToStart() {
    stopAutoScroll()
    countdownJob?.cancel()
    aiResyncJob?.cancel()
    stopAcousticPredictorLoop()
    pauseSpeechTimer()
    utteranceAnchorWordIndex = 0
    confirmedAlignment = AlignmentProgress(0, 0, 0f, 0)
    lastVoiceEnergyMs = 0L
    recentNoisyHypotheses.clear()
    wordAdvanceTimestamps.clear()
    pushUpcomingBiasingWords(0)
    _teleprompterState.update {
      it.copy(
        alignment = AlignmentProgress(0, 0, 0f, 0),
        isOffScriptFrozen = false,
        isAiResyncing = false,
        countdownRemaining = null,
        elapsedSeconds = 0,
        liveWpm = 0,
      )
    }
  }

  fun jumpToWord(wordIndex: Int) {
    if (currentTokens.isEmpty()) return
    val clamped = wordIndex.coerceIn(0, currentTokens.size)
    utteranceAnchorWordIndex = clamped
    lastMatchTimestampMs = System.currentTimeMillis()
    recentNoisyHypotheses.clear()
    pushUpcomingBiasingWords(clamped)
    val endOffset =
      if (clamped > 0) currentTokens[(clamped - 1).coerceAtMost(currentTokens.lastIndex)].endChar
      else 0
    val jumped =
      AlignmentProgress(
        completedWordCount = clamped,
        activeWordIndex = clamped,
        activeWordCharFraction = 0f,
        matchedCharEndOffset = endOffset,
      )
    confirmedAlignment = jumped
    _teleprompterState.update {
      it.copy(
        alignment = jumped,
        isOffScriptFrozen = false,
      )
    }
  }

  /** Hardware volume key control when teleprompter is active. */
  fun onVolumeKeyPressed(isVolumeUp: Boolean, hasMicPermission: Boolean): Boolean {
    val state = _teleprompterState.value
    if (state.script == null || !state.settings.volumeKeysEnabled) return false
    if (isVolumeUp) {
      if (hasMicPermission) {
        toggleVoiceTracking()
      } else {
        toggleAutoScroll()
      }
    } else {
      val stepBack = (state.alignment.completedWordCount - 3).coerceAtLeast(0)
      jumpToWord(stepBack)
    }
    return true
  }

  /** Rehearsal simulator to verify live forced alignment, 8-word skip & freeze without a mic. */
  fun simulateSpokenInput(text: String, isFinal: Boolean = true) {
    if (text.isBlank()) return
    _teleprompterState.update {
      it.copy(
        diagnosticInfo =
          it.diagnosticInfo.copy(lastHeardText = "[Тест] $text", lastErrorLabel = "Симуляция речи")
      )
    }
    handleHypothesis(listOf(text), isFinal = isFinal)
    if (isFinal) {
      syncAnchorToCurrentProgress()
    }
  }

  fun toggleLandscapeMode(currentlyLandscape: Boolean) {
    _teleprompterState.update { state ->
      val next =
        when (state.orientationMode) {
          OrientationMode.AUTO ->
            if (currentlyLandscape) OrientationMode.PORTRAIT else OrientationMode.LANDSCAPE
          OrientationMode.LANDSCAPE -> OrientationMode.PORTRAIT
          OrientationMode.PORTRAIT -> OrientationMode.LANDSCAPE
        }
      state.copy(orientationMode = next)
    }
  }

  fun enterStealthAmoled() {
    _teleprompterState.update {
      it.copy(
        isStealthAmoled = true,
        isStealthOverlayVisible = false,
        isSettingsSheetOpen = false,
        isDiagnosticsSheetOpen = false,
      )
    }
  }

  fun exitStealthAmoled() {
    _teleprompterState.update {
      it.copy(isStealthAmoled = false, isStealthOverlayVisible = false)
    }
  }

  fun onStealthDoubleTap() {
    _teleprompterState.update { state ->
      if (!state.isStealthAmoled) state
      else state.copy(isStealthOverlayVisible = !state.isStealthOverlayVisible)
    }
  }

  fun setSettingsSheetOpen(open: Boolean) {
    _teleprompterState.update { it.copy(isSettingsSheetOpen = open) }
  }

  fun setDiagnosticsSheetOpen(open: Boolean) {
    if (open) speechTracker.refreshDiagnostics()
    _teleprompterState.update { it.copy(isDiagnosticsSheetOpen = open) }
  }

  fun updateFontSize(sizeSp: Float) {
    viewModelScope.launch { settingsRepository.updateFontSize(sizeSp) }
  }

  fun updateVisibleLines(lines: Int) {
    viewModelScope.launch { settingsRepository.updateVisibleLines(lines) }
  }

  fun updateUnreadOpacity(opacity: Float) {
    viewModelScope.launch { settingsRepository.updateUnreadOpacity(opacity) }
  }

  fun updateFallbackWpm(wpm: Int) {
    viewModelScope.launch { settingsRepository.updateFallbackWpm(wpm) }
  }

  fun updateHighlightByLetter(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.updateHighlightByLetter(enabled) }
  }

  fun updateAiNoiseBoost(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.updateAiNoiseBoost(enabled) }
  }

  fun updateFocusGuide(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.updateFocusGuide(enabled) }
  }

  fun updateMemoryBlur(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.updateMemoryBlur(enabled) }
  }

  fun updateCountdownEnabled(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.updateCountdownEnabled(enabled) }
  }

  fun updateVolumeKeysEnabled(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.updateVolumeKeysEnabled(enabled) }
  }

  fun updateTargetDurationSec(seconds: Int) {
    viewModelScope.launch { settingsRepository.updateTargetDurationSec(seconds) }
  }

  fun updateSparkParticlesEnabled(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.updateSparkParticlesEnabled(enabled) }
  }

  fun stopAllPlayback() {
    stopAutoScroll()
    stopAcousticPredictorLoop()
    countdownJob?.cancel()
    aiResyncJob?.cancel()
    pauseSpeechTimer()
    speechTracker.stopTracking()
    _teleprompterState.update {
      it.copy(isAiResyncing = false, countdownRemaining = null, orientationMode = OrientationMode.AUTO)
    }
  }

  fun exitTeleprompterSession() {
    loadScriptJob?.cancel()
    stopAllPlayback()
    currentTokens = emptyList()
    currentAliases = emptyMap()
    confirmedAlignment = AlignmentProgress(0, 0, 0f, 0)
    _teleprompterState.update { it.copy(script = null) }
  }

  private fun pushUpcomingBiasingWords(fromWordIndex: Int) {
    val tokens = currentTokens
    if (tokens.isEmpty()) return
    val start = (fromWordIndex - 2).coerceIn(0, tokens.lastIndex)
    val end = (start + 55).coerceAtMost(tokens.size)
    speechTracker.updateBiasingStrings(tokens.subList(start, end).map { it.original })
  }

  private fun startAcousticPredictorLoop() {
    predictorJob?.cancel()
    predictorJob =
      viewModelScope.launch {
        var lastTickMs = System.currentTimeMillis()
        while (isActive) {
          delay(50L)
          val now = System.currentTimeMillis()
          val dtMs = (now - lastTickMs).coerceIn(20L, 120L)
          lastTickMs = now

          val state = _teleprompterState.value
          val tokens = currentTokens
          if (
            tokens.isEmpty() ||
              state.isAutoScrollActive ||
              state.isOffScriptFrozen ||
              state.isAiResyncing ||
              (state.listeningStatus !is ListeningStatus.Listening &&
                state.listeningStatus !is ListeningStatus.Restarting)
          ) {
            continue
          }

          val voiceActive = state.rmsLevel >= 0.22f || (now - lastVoiceEnergyMs) <= 210L
          if (!voiceActive) continue
          if (now - lastMatchTimestampMs < 165L) continue

          val baseIdx =
            maxOf(utteranceAnchorWordIndex, confirmedAlignment.completedWordCount)
              .coerceIn(0, tokens.size)
          if (baseIdx >= tokens.size) continue

          val leadWordIdx = (baseIdx + 1).coerceAtMost(tokens.lastIndex)
          val maxLeadCharEnd = tokens[leadWordIdx].endChar
          val curAlignment = state.alignment
          val baseOffset =
            maxOf(curAlignment.matchedCharEndOffset, confirmedAlignment.matchedCharEndOffset)
          if (baseOffset >= maxLeadCharEnd) continue

          val wpm =
            (if (state.liveWpm >= 80) state.liveWpm else state.settings.fallbackWpm)
              .coerceIn(105, 185)
          val charsPerSec = (wpm * 5.6f) / 60f
          val boost = if (state.rmsLevel > 0.48f) 1.15f else 1.0f
          val deltaChars = (charsPerSec * boost * (dtMs / 1000f)).toInt().coerceAtLeast(1)
          val nextOffset = (baseOffset + deltaChars).coerceAtMost(maxLeadCharEnd)

          val activeToken =
            tokens.firstOrNull { nextOffset <= it.endChar } ?: tokens.last()
          val span = (activeToken.endChar - activeToken.startChar).coerceAtLeast(1)
          val frac =
            ((nextOffset - activeToken.startChar).toFloat() / span.toFloat()).coerceIn(0f, 1f)
          val completedWords =
            if (nextOffset >= activeToken.endChar) activeToken.index + 1 else activeToken.index

          _teleprompterState.update { latest ->
            if (latest.isOffScriptFrozen || nextOffset <= latest.alignment.matchedCharEndOffset) {
              latest
            } else {
              latest.copy(
                alignment =
                  latest.alignment.copy(
                    completedWordCount =
                      maxOf(confirmedAlignment.completedWordCount, completedWords),
                    activeWordIndex = activeToken.index,
                    activeWordCharFraction = frac,
                    matchedCharEndOffset = nextOffset,
                  )
              )
            }
          }
        }
      }
  }

  private fun stopAcousticPredictorLoop() {
    predictorJob?.cancel()
    predictorJob = null
  }

  private fun syncAnchorToCurrentProgress() {
    utteranceAnchorWordIndex =
      maxOf(utteranceAnchorWordIndex, confirmedAlignment.completedWordCount)
    pushUpcomingBiasingWords(utteranceAnchorWordIndex)
  }

  private fun recordWordProgressForWpm(completedWordCount: Int) {
    val now = System.currentTimeMillis()
    wordAdvanceTimestamps.addLast(now to completedWordCount)
    while (wordAdvanceTimestamps.size > 1 && now - wordAdvanceTimestamps.first().first > 12_000L) {
      wordAdvanceTimestamps.removeFirst()
    }
    val wpm =
      if (wordAdvanceTimestamps.size >= 2) {
        val (firstTime, firstWord) = wordAdvanceTimestamps.first()
        val dtSec = ((now - firstTime) / 1000.0).coerceAtLeast(1.5)
        val deltaWords = (completedWordCount - firstWord).coerceAtLeast(0)
        ((deltaWords / dtSec) * 60.0).toInt().coerceIn(0, 260)
      } else {
        _teleprompterState.value.liveWpm
      }
    _teleprompterState.update { it.copy(liveWpm = wpm) }
  }

  private fun handleHypothesis(candidates: List<String>, isFinal: Boolean) {
    val tokens = currentTokens
    if (tokens.isEmpty()) return

    val anchor = utteranceAnchorWordIndex
    var bestAlignment: AlignmentProgress? = null
    for (hypothesis in candidates.take(4)) {
      val candidateResult =
        aligner.align(
          tokens = tokens,
          anchorIndex = anchor,
          recognizedText = hypothesis,
          isFinal = isFinal,
          phoneticAliases = currentAliases,
        )
      if (
        bestAlignment == null ||
          candidateResult.matchedCharEndOffset > bestAlignment.matchedCharEndOffset
      ) {
        bestAlignment = candidateResult
      }
    }

    val chosen = bestAlignment ?: return
    val now = System.currentTimeMillis()
    val prevConfirmedOffset = confirmedAlignment.matchedCharEndOffset
    val confirmedAdvanced = chosen.matchedCharEndOffset > prevConfirmedOffset

    if (chosen.didMatchInThisHypothesis || confirmedAdvanced) {
      lastMatchTimestampMs = now
      recentNoisyHypotheses.clear()
      if (confirmedAdvanced) {
        confirmedAlignment = chosen
      }
      if (chosen.completedWordCount > _teleprompterState.value.alignment.completedWordCount) {
        recordWordProgressForWpm(chosen.completedWordCount)
      }
      pushUpcomingBiasingWords(chosen.completedWordCount)
      _teleprompterState.update { state ->
        val displayOffset = state.alignment.matchedCharEndOffset
        val next =
          when {
            chosen.matchedCharEndOffset >= displayOffset -> chosen
            confirmedAdvanced ->
              chosen.copy(
                matchedCharEndOffset = displayOffset,
                activeWordIndex = maxOf(chosen.activeWordIndex, state.alignment.activeWordIndex),
              )
            else -> state.alignment.copy(isOffScriptFrozen = false)
          }
        state.copy(alignment = next, isOffScriptFrozen = false, aiNotice = null)
      }
      if (isFinal) {
        syncAnchorToCurrentProgress()
      }
    } else {
      _teleprompterState.update { state ->
        val nextAlignment =
          if (chosen.isOffScriptFrozen) confirmedAlignment.copy(isOffScriptFrozen = true)
          else state.alignment
        state.copy(alignment = nextAlignment, isOffScriptFrozen = chosen.isOffScriptFrozen)
      }
      val primary = candidates.firstOrNull().orEmpty().trim()
      if (primary.isNotEmpty() && !primary.contains(Regex("[\\p{IsCyrillic}]"))) {
        if (recentNoisyHypotheses.lastOrNull() != primary) {
          recentNoisyHypotheses.add(primary)
          if (recentNoisyHypotheses.size > 4) recentNoisyHypotheses.removeAt(0)
        }
        maybeTriggerHypothesisAiResync(now)
      }
    }
  }

  private fun maybeTriggerHypothesisAiResync(now: Long) {
    val state = _teleprompterState.value
    if (!state.settings.aiNoiseBoostEnabled) return
    if (aiResyncJob?.isActive == true) return
    if (now - lastMatchTimestampMs < 1_300L) return
    if (now - lastAiResyncAttemptMs < 2_400L) return
    if (recentNoisyHypotheses.isEmpty()) return

    val anchorSnapshot = utteranceAnchorWordIndex
    val hypothesesSnapshot = recentNoisyHypotheses.toList()
    val tokensSnapshot = currentTokens
    lastAiResyncAttemptMs = now

    aiResyncJob =
      viewModelScope.launch {
        _teleprompterState.update { it.copy(isAiResyncing = true) }
        val decision =
          aiService.resyncFromNoisyHypotheses(tokensSnapshot, anchorSnapshot, hypothesesSnapshot)
        applyAiDecision(decision)
      }
  }

  private fun handleNoMatchInNoise(streak: Int) {
    val state = _teleprompterState.value
    if (!state.settings.aiNoiseBoostEnabled) return
    if (streak < 2) return
    val now = System.currentTimeMillis()
    if (aiResyncJob?.isActive == true) return
    if (now - lastAiResyncAttemptMs < 5_000L) return

    val anchorSnapshot = utteranceAnchorWordIndex
    val tokensSnapshot = currentTokens
    lastAiResyncAttemptMs = now

    aiResyncJob =
      viewModelScope.launch {
        _teleprompterState.update { it.copy(isAiResyncing = true) }
        speechTracker.pauseForExternalAudioCapture()
        val wavClip = NoiseSuppressedAudioCapture.recordWavClip(durationMs = 1_800L)
        if (_teleprompterState.value.script != null && !_teleprompterState.value.isAutoScrollActive) {
          speechTracker.startTracking()
        }
        if (wavClip != null) {
          val decision = aiService.resyncFromAudioClip(wavClip, tokensSnapshot, anchorSnapshot)
          applyAiDecision(decision)
        } else {
          _teleprompterState.update { it.copy(isAiResyncing = false) }
        }
      }
  }

  private fun applyAiDecision(decision: AiResyncDecision) {
    when (decision) {
      is AiResyncDecision.Advance -> {
        val tokens = currentTokens
        val newCompleted =
          decision.nextCompletedWordIndex.coerceIn(utteranceAnchorWordIndex, tokens.size)
        if (newCompleted > _teleprompterState.value.alignment.completedWordCount) {
          utteranceAnchorWordIndex = newCompleted
          lastMatchTimestampMs = System.currentTimeMillis()
          recentNoisyHypotheses.clear()
          recordWordProgressForWpm(newCompleted)
          val endOffset =
            if (newCompleted > 0 && tokens.isNotEmpty()) {
              tokens[(newCompleted - 1).coerceAtMost(tokens.lastIndex)].endChar
            } else {
              0
            }
          val nextAlignment =
            AlignmentProgress(
              completedWordCount = newCompleted,
              activeWordIndex = newCompleted,
              activeWordCharFraction = 0f,
              matchedCharEndOffset = endOffset,
              didMatchInThisHypothesis = true,
            )
          confirmedAlignment = nextAlignment
          pushUpcomingBiasingWords(newCompleted)
          _teleprompterState.update {
            it.copy(
              alignment = nextAlignment,
              isOffScriptFrozen = false,
              isAiResyncing = false,
              aiNotice = null,
            )
          }
        } else {
          _teleprompterState.update { it.copy(isAiResyncing = false) }
        }
      }
      is AiResyncDecision.Freeze -> {
        _teleprompterState.update {
          it.copy(isOffScriptFrozen = true, isAiResyncing = false)
        }
      }
      is AiResyncDecision.Error -> {
        _teleprompterState.update {
          it.copy(isAiResyncing = false, aiNotice = decision.message)
        }
      }
    }
  }

  override fun onCleared() {
    super.onCleared()
    stopAllPlayback()
    speechTracker.release()
  }
}

class CueFlowViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(CueFlowViewModel::class.java)) {
      val db = CueFlowDatabase.getInstance(application)
      val scriptsRepo = ScriptsRepository(db.speechScriptDao())
      val settingsRepo = SettingsRepository(application)
      return CueFlowViewModel(application, scriptsRepo, settingsRepo) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
  }
}
