package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.SpeechScriptEntity
import com.example.data.repository.ScriptsRepository
import com.example.ui.AiPrepUiState
import com.example.ui.theme.CueLoudCoral
import com.example.ui.theme.CuePauseAmber
import com.example.ui.theme.CueSlowMint
import com.example.ui.theme.LexendFontFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
  scriptId: Long,
  aiPrepState: AiPrepUiState,
  loadScript: suspend (Long) -> SpeechScriptEntity?,
  onSave: suspend (id: Long, title: String, subject: String, content: String) -> Long,
  onPrepareAi: (scriptId: Long, content: String) -> Unit,
  onResetAiPrep: () -> Unit,
  onNavigateBack: () -> Unit,
  onNavigateToPrompter: (Long) -> Unit,
) {
  val scope = rememberCoroutineScope()
  val clipboardManager = LocalClipboardManager.current

  var title by remember { mutableStateOf("") }
  var subject by remember { mutableStateOf("English") }
  var contentField by remember { mutableStateOf(TextFieldValue("")) }
  var currentId by remember { mutableStateOf(scriptId) }
  var isSaving by remember { mutableStateOf(false) }

  val subjectPresets = remember {
    listOf("English", "Literature", "Science & Ecology", "History", "Presentation")
  }

  LaunchedEffect(scriptId) {
    onResetAiPrep()
    if (scriptId > 0L) {
      loadScript(scriptId)?.let { loaded ->
        title = loaded.title
        subject = loaded.subject
        contentField = TextFieldValue(loaded.content, TextRange(loaded.content.length))
        currentId = loaded.id
      }
    }
  }

  val contentText = contentField.text
  val wordCount = remember(contentText) { ScriptsRepository.countWords(contentText) }
  val canSave = contentText.isNotBlank() && !isSaving

  fun insertCueAtCursor(tag: String) {
    val text = contentField.text
    val cursor = contentField.selection.start.coerceIn(0, text.length)
    val prefixSpace = if (cursor > 0 && !text[cursor - 1].isWhitespace()) " " else ""
    val suffixSpace = if (cursor < text.length && !text[cursor].isWhitespace()) " " else " "
    val insertion = "$prefixSpace$tag$suffixSpace"
    val updated = text.substring(0, cursor) + insertion + text.substring(cursor)
    val newPos = (cursor + insertion.length).coerceIn(0, updated.length)
    contentField = TextFieldValue(updated, TextRange(newPos))
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        title = {
          Text(
            if (scriptId > 0L) stringResource(R.string.editor_edit_title)
            else stringResource(R.string.editor_new_title)
          )
        },
        navigationIcon = {
          IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("editor_back_button")) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.ArrowBack,
              contentDescription = stringResource(R.string.back_cd),
            )
          }
        },
        actions = {
          IconButton(
            onClick = {
              if (!canSave) return@IconButton
              scope.launch {
                isSaving = true
                onSave(currentId, title, subject, contentText)
                isSaving = false
                onNavigateBack()
              }
            },
            enabled = canSave,
            modifier = Modifier.testTag("editor_save_top_button"),
          ) {
            Icon(Icons.Filled.Check, contentDescription = stringResource(R.string.editor_save))
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
      )
    },
    bottomBar = {
      Surface(
        tonalElevation = 4.dp,
        color = MaterialTheme.colorScheme.surface,
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .navigationBarsPadding()
              .imePadding()
              .padding(horizontal = 20.dp, vertical = 12.dp),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedButton(
            onClick = {
              if (!canSave) return@OutlinedButton
              scope.launch {
                isSaving = true
                onSave(currentId, title, subject, contentText)
                isSaving = false
                onNavigateBack()
              }
            },
            enabled = canSave,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1f).testTag("editor_save_button"),
          ) {
            Text(
              text = stringResource(R.string.editor_save),
              maxLines = 1,
              softWrap = false,
            )
          }

          Button(
            onClick = {
              if (!canSave) return@Button
              scope.launch {
                isSaving = true
                val savedId = onSave(currentId, title, subject, contentText)
                isSaving = false
                onNavigateToPrompter(savedId)
              }
            },
            enabled = canSave,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.weight(1.2f).testTag("editor_save_and_run_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.PlayArrow,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "Запустить",
              maxLines = 1,
              softWrap = false,
            )
          }
        }
      }
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier.fillMaxSize()
            .widthIn(max = 760.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text(stringResource(R.string.editor_title_label)) },
          placeholder = { Text(stringResource(R.string.editor_title_placeholder)) },
          singleLine = true,
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier.fillMaxWidth().testTag("editor_title_input"),
        )

        Column {
          Text(
            text = stringResource(R.string.editor_subject_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Spacer(modifier = Modifier.height(6.dp))
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            subjectPresets.forEach { preset ->
              FilterChip(
                selected = subject == preset,
                onClick = { subject = preset },
                label = { Text(preset) },
              )
            }
          }
        }

        // Toolbar row: word count + paste
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
          ) {
            Text(
              text = "$wordCount слов",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
          }

          FilledTonalButton(
            onClick = {
              val clip = clipboardManager.getText()?.text
              if (!clip.isNullOrBlank()) {
                val next = if (contentText.isBlank()) clip else "$contentText\n$clip"
                contentField = TextFieldValue(next, TextRange(next.length))
              }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.testTag("editor_paste_button"),
          ) {
            Icon(
              imageVector = Icons.Filled.ContentPaste,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.editor_paste_clipboard))
          }
        }

        // Quick-insert cue markers bar
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Метки:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          AssistChip(
            onClick = { insertCueAtCursor("[pause]") },
            label = { Text("+ [pause]", color = CuePauseAmber) },
            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
          )
          AssistChip(
            onClick = { insertCueAtCursor("[loud]") },
            label = { Text("+ [loud]", color = CueLoudCoral) },
            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
          )
          AssistChip(
            onClick = { insertCueAtCursor("[slow]") },
            label = { Text("+ [slow]", color = CueSlowMint) },
            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface),
          )
        }

        // English speech text area
        OutlinedTextField(
          value = contentField,
          onValueChange = { contentField = it },
          label = { Text(stringResource(R.string.editor_content_label)) },
          placeholder = { Text(stringResource(R.string.editor_content_placeholder)) },
          textStyle =
            TextStyle(
              fontFamily = LexendFontFamily,
              fontSize = 16.sp,
              lineHeight = 25.sp,
            ),
          shape = RoundedCornerShape(18.dp),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 180.dp, max = 300.dp)
              .testTag("editor_content_input"),
        )

        // AI Noise & Pronunciation Prep Card
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                  imageVector = Icons.Filled.AutoAwesome,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = stringResource(R.string.editor_ai_prep_btn),
                  style = MaterialTheme.typography.titleMedium,
                )
              }

              FilledTonalButton(
                onClick = {
                  if (contentText.isBlank()) return@FilledTonalButton
                  scope.launch {
                    val savedId = onSave(currentId, title, subject, contentText)
                    currentId = savedId
                    onPrepareAi(savedId, contentText)
                  }
                },
                enabled = contentText.isNotBlank() && aiPrepState !is AiPrepUiState.Loading,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("editor_ai_prep_button"),
              ) {
                if (aiPrepState is AiPrepUiState.Loading) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                } else {
                  Text("Подготовить")
                }
              }
            }

            when (aiPrepState) {
              is AiPrepUiState.Idle -> {
                Text(
                  text = "ИИ заранее подберёт варианты сложных английских слов для уверенного распознавания в шумном классе. Метки [pause], [loud], [slow] подсвечиваются цветом и не мешают речи.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              is AiPrepUiState.Loading -> {
                Text(
                  text = stringResource(R.string.editor_ai_prep_loading),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              is AiPrepUiState.Ready -> {
                Text(
                  text = "Готово: подготовлены подсказки произношения для ${aiPrepState.wordCount} сложных слов.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.tertiary,
                )
              }
              is AiPrepUiState.Error -> {
                Text(
                  text = aiPrepState.message,
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }

        Spacer(modifier = Modifier.height(16.dp))
      }
    }
  }
}
