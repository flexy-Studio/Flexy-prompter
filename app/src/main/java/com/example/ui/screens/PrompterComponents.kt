package com.example.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.PrompterSettings
import com.example.speech.ScriptToken
import com.example.speech.SpeechDiagnosticInfo
import com.example.ui.theme.LiveListeningGreen
import com.example.ui.theme.LiveRestartingAmber
import kotlin.math.roundToInt

@Composable
fun AudioEqualizerBars(
  rmsLevel: Float,
  isActive: Boolean,
  barColor: Color,
  modifier: Modifier = Modifier,
) {
  val weights = remember { listOf(0.55f, 0.95f, 1.0f, 0.80f, 0.50f) }
  Row(
    modifier = modifier.height(18.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(2.5.dp),
  ) {
    weights.forEach { weight ->
      val targetHeight =
        if (!isActive) 4.dp
        else (4f + (rmsLevel.coerceIn(0.08f, 1f) * 14f * weight)).dp
      val animatedHeight by
        animateDpAsState(
          targetValue = targetHeight,
          animationSpec = tween(durationMillis = 85),
          label = "eqBar",
        )
      Box(
        modifier =
          Modifier.width(3.dp)
            .height(animatedHeight)
            .clip(RoundedCornerShape(999.dp))
            .background(barColor)
      )
    }
  }
}

@Composable
fun PrompterSettingsSheetContent(
  settings: PrompterSettings,
  onFontSizeChange: (Float) -> Unit,
  onVisibleLinesChange: (Int) -> Unit,
  onUnreadOpacityChange: (Float) -> Unit,
  onHighlightByLetterChange: (Boolean) -> Unit,
  onFocusGuideChange: (Boolean) -> Unit,
  onMemoryBlurChange: (Boolean) -> Unit,
  onCountdownChange: (Boolean) -> Unit,
  onVolumeKeysChange: (Boolean) -> Unit,
  onAiNoiseBoostChange: (Boolean) -> Unit,
  onTargetDurationChange: (Int) -> Unit,
  onFallbackWpmChange: (Int) -> Unit,
  onSparkParticlesChange: (Boolean) -> Unit,
) {
  val lineOptions = remember { listOf(2, 3, 4, 5, 6, 8, 0) }
  val durationOptions = remember { listOf(60, 90, 120, 180, 300) }

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text(
      text = stringResource(R.string.prompter_settings),
      style = MaterialTheme.typography.titleLarge,
    )

    // Font Size Slider
    Column {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(stringResource(R.string.font_size_label), style = MaterialTheme.typography.labelLarge)
        Text(
          text = "${settings.fontSizeSp.roundToInt()} sp",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Slider(
        value = settings.fontSizeSp,
        onValueChange = onFontSizeChange,
        valueRange = 18f..56f,
        modifier = Modifier.testTag("font_size_slider"),
      )
    }

    // Visible Lines Selector
    Column {
      Text(stringResource(R.string.visible_lines_label), style = MaterialTheme.typography.labelLarge)
      Spacer(modifier = Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        lineOptions.forEach { count ->
          FilterChip(
            selected = settings.visibleLines == count,
            onClick = { onVisibleLinesChange(count) },
            label = {
              Text(if (count == 0) stringResource(R.string.visible_lines_all) else "$count")
            },
            modifier = Modifier.testTag("visible_lines_chip_$count"),
          )
        }
      }
    }

    // Target Speech Timer Selector
    Column {
      Text("Лимит таймера выступления", style = MaterialTheme.typography.labelLarge)
      Spacer(modifier = Modifier.height(8.dp))
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        durationOptions.forEach { sec ->
          val label = if (sec >= 60 && sec % 60 == 0) "${sec / 60} мин" else "${sec} сек"
          FilterChip(
            selected = settings.targetDurationSec == sec,
            onClick = { onTargetDurationChange(sec) },
            label = { Text(label) },
          )
        }
      }
    }

    // Unread Brightness Slider
    Column {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(stringResource(R.string.unread_dim_label), style = MaterialTheme.typography.labelLarge)
        Text(
          text = "${(settings.unreadOpacity * 100).roundToInt()}%",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Slider(
        value = settings.unreadOpacity,
        onValueChange = onUnreadOpacityChange,
        valueRange = 0.12f..0.60f,
      )
    }

    // Feature Toggles
    SettingsSwitchRow(
      title = "Искры при чтении",
      subtitle = "Лёгкие осыпающиеся частицы от произнесённых слов",
      checked = settings.sparkParticlesEnabled,
      onCheckedChange = onSparkParticlesChange,
    )
    SettingsSwitchRow(
      title = stringResource(R.string.highlight_by_letter_label),
      checked = settings.highlightByLetter,
      onCheckedChange = onHighlightByLetterChange,
    )
    SettingsSwitchRow(
      title = "Направляющая строка (Focus Guide)",
      subtitle = "Выделяет текущую зону чтения мягкой рамкой",
      checked = settings.focusGuideEnabled,
      onCheckedChange = onFocusGuideChange,
    )
    SettingsSwitchRow(
      title = "Режим заучивания (Memory Blur)",
      subtitle = "Плотно размывает будущие слова для тренировки наизусть",
      checked = settings.memoryBlurEnabled,
      onCheckedChange = onMemoryBlurChange,
    )
    SettingsSwitchRow(
      title = "Отложенный старт (3-2-1)",
      subtitle = "Обратный отсчёт перед началом распознавания",
      checked = settings.countdownEnabled,
      onCheckedChange = onCountdownChange,
    )
    SettingsSwitchRow(
      title = "Кнопки громкости",
      subtitle = "Громкость + (Пауза/Старт), Громкость − (Назад на 3 слова)",
      checked = settings.volumeKeysEnabled,
      onCheckedChange = onVolumeKeysChange,
    )
    SettingsSwitchRow(
      title = stringResource(R.string.ai_noise_boost_label),
      subtitle = stringResource(R.string.ai_noise_boost_desc),
      checked = settings.aiNoiseBoostEnabled,
      onCheckedChange = onAiNoiseBoostChange,
    )

    // Fallback WPM
    Column {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(stringResource(R.string.fallback_speed_label), style = MaterialTheme.typography.labelLarge)
        Text(
          text = "${settings.fallbackWpm}",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      Slider(
        value = settings.fallbackWpm.toFloat(),
        onValueChange = { onFallbackWpmChange(it.roundToInt()) },
        valueRange = 60f..220f,
      )
    }
  }
}

@Composable
private fun SettingsSwitchRow(
  title: String,
  subtitle: String? = null,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(text = title, style = MaterialTheme.typography.bodyLarge)
      if (!subtitle.isNullOrBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}

@Composable
fun DiagnosticsAndSimulatorSheetContent(
  diagnosticInfo: SpeechDiagnosticInfo,
  rmsLevel: Float,
  tokens: List<ScriptToken>,
  currentWordIndex: Int,
  onSimulatePhrase: (String) -> Unit,
) {
  var customPhrase by remember { mutableStateOf("") }

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .navigationBarsPadding()
        .padding(horizontal = 24.dp)
        .padding(bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.RecordVoiceOver,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
      )
      Spacer(modifier = Modifier.width(10.dp))
      Text(
        text = "Диагностика микрофона и тест синхронизации",
        style = MaterialTheme.typography.titleMedium,
      )
    }

    Surface(
      shape = RoundedCornerShape(16.dp),
      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        DiagnosticRow(
          label = "Системный ASR:",
          value = if (diagnosticInfo.isSystemRecognitionAvailable) "Доступен" else "Не найден",
          ok = diagnosticInfo.isSystemRecognitionAvailable,
        )
        DiagnosticRow(
          label = "Офлайн en-US:",
          value = if (diagnosticInfo.isOnDeviceAvailable) "Доступен" else "Нет (авто-откат)",
          ok = diagnosticInfo.isOnDeviceAvailable,
        )
        DiagnosticRow(
          label = "Статус движка:",
          value = diagnosticInfo.lastErrorLabel,
          ok = diagnosticInfo.lastErrorCode == null,
        )
        if (diagnosticInfo.lastHeardText.isNotBlank()) {
          Text(
            text = "Последнее услышанное: \"${diagnosticInfo.lastHeardText}\"",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text("Уровень сигнала (RMS):", style = MaterialTheme.typography.labelMedium)
        LinearProgressIndicator(
          progress = { rmsLevel.coerceIn(0f, 1f) },
          modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)),
        )
      }
    }

    Text(
      text = "Симулятор речи (проверка без микрофона / в эмуляторе)",
      style = MaterialTheme.typography.titleMedium,
    )
    Text(
      text = "Нажмите кнопку, чтобы проверить мгновенную подсветку, перескок через забытые слова или заморозку на русской речи:",
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      FilledTonalButton(
        onClick = {
          val phrase =
            tokens.drop(currentWordIndex).take(2).joinToString(" ") { it.original }
          if (phrase.isNotBlank()) onSimulatePhrase(phrase)
        },
        enabled = currentWordIndex < tokens.size,
        modifier = Modifier.testTag("sim_next_2_words"),
      ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text("Следующие 2 слова")
      }

      FilledTonalButton(
        onClick = {
          // Skip 4 words ahead and speak 2 consecutive words to verify 8-word skip rule
          val phrase =
            tokens.drop(currentWordIndex + 4).take(2).joinToString(" ") { it.original }
          if (phrase.isNotBlank()) onSimulatePhrase(phrase)
        },
        enabled = currentWordIndex + 5 < tokens.size,
        modifier = Modifier.testTag("sim_skip_4_words"),
      ) {
        Text("Пропуск 4 слов")
      }

      FilledTonalButton(
        onClick = { onSimulatePhrase("подождите я забыл текст") },
        modifier = Modifier.testTag("sim_russian_freeze"),
      ) {
        Text("Русская речь (Стоп)")
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedTextField(
        value = customPhrase,
        onValueChange = { customPhrase = it },
        placeholder = { Text("Введите английскую фразу…") },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.weight(1f).testTag("sim_custom_input"),
      )
      Button(
        onClick = {
          if (customPhrase.isNotBlank()) {
            onSimulatePhrase(customPhrase.trim())
            customPhrase = ""
          }
        },
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.testTag("sim_custom_send"),
      ) {
        Text("Тест")
      }
    }
  }
}

@Composable
private fun DiagnosticRow(label: String, value: String, ok: Boolean) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = MaterialTheme.typography.labelLarge,
      color = if (ok) LiveListeningGreen else LiveRestartingAmber,
    )
  }
}
