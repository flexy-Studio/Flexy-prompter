package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.SpeechScriptEntity
import com.example.ui.LibraryUiState
import com.example.ui.theme.LexendFontFamily
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
  uiState: LibraryUiState,
  onSearchChange: (String) -> Unit,
  onSubjectSelect: (String?) -> Unit,
  onAddNew: () -> Unit,
  onEditScript: (Long) -> Unit,
  onStartTeleprompter: (Long) -> Unit,
  onDeleteScript: (Long) -> Unit,
) {
  var pendingDeleteScript by remember { mutableStateOf<SpeechScriptEntity?>(null) }
  val primaryGlow = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
  val tertiaryGlow = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)

  Scaffold(
    modifier =
      Modifier.fillMaxSize().drawBehind {
        drawRect(
          brush =
            Brush.radialGradient(
              colors = listOf(primaryGlow, Color.Transparent),
              center = Offset(size.width * 0.88f, size.height * 0.06f),
              radius = size.width * 0.85f,
            )
        )
        drawRect(
          brush =
            Brush.radialGradient(
              colors = listOf(tertiaryGlow, Color.Transparent),
              center = Offset(size.width * 0.10f, size.height * 0.30f),
              radius = size.width * 0.75f,
            )
        )
      },
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = onAddNew,
        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
        text = { Text(stringResource(R.string.new_script_label)) },
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.navigationBarsPadding().testTag("add_script_fab"),
      )
    },
  ) { innerPadding ->
    Box(
      modifier = Modifier.fillMaxSize().padding(innerPadding).statusBarsPadding(),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 760.dp),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 108.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        // Studio Header
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
              Box(
                modifier =
                  Modifier.size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                      Brush.linearGradient(
                        colors =
                          listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary,
                          )
                      )
                    ),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Filled.GraphicEq,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(24.dp),
                )
              }
              Spacer(modifier = Modifier.width(14.dp))
              Column(modifier = Modifier.padding(end = 8.dp)) {
                Text(
                  text = stringResource(R.string.app_name),
                  style = MaterialTheme.typography.headlineMedium,
                  color = MaterialTheme.colorScheme.onBackground,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = stringResource(R.string.library_subtitle),
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surfaceVariant,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.End,
              ) {
                Text(
                  text = "${uiState.scripts.size} речей",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  softWrap = false,
                )
                Text(
                  text = "${uiState.totalWords} слов",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 1,
                  softWrap = false,
                )
              }
            }
          }
        }

        // Featured Hero Card for quick 1-tap launch
        val featured = uiState.featuredScript
        if (featured != null && uiState.searchQuery.isBlank() && uiState.selectedSubject == null) {
          item {
            FeaturedHeroCard(
              script = featured,
              onStart = { onStartTeleprompter(featured.id) },
              onEdit = { onEditScript(featured.id) },
            )
          }
        }

        // Search Bar
        item {
          OutlinedTextField(
            value = uiState.searchQuery,
            onValueChange = onSearchChange,
            modifier = Modifier.fillMaxWidth().testTag("search_scripts_input"),
            placeholder = { Text(stringResource(R.string.search_scripts_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
              AnimatedVisibility(
                visible = uiState.searchQuery.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
              ) {
                IconButton(onClick = { onSearchChange("") }) {
                  Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))
                }
              }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
              ),
          )
        }

        // Subject Filter Chips
        if (uiState.availableSubjects.isNotEmpty()) {
          item {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilterChip(
                selected = uiState.selectedSubject == null,
                onClick = { onSubjectSelect(null) },
                label = { Text(stringResource(R.string.visible_lines_all)) },
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                  ),
              )
              uiState.availableSubjects.forEach { subject ->
                FilterChip(
                  selected = uiState.selectedSubject == subject,
                  onClick = { onSubjectSelect(subject) },
                  label = { Text(subject) },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                )
              }
            }
          }
        }

        // Scripts List or Empty State
        if (!uiState.isLoading && uiState.scripts.isEmpty()) {
          item { EmptyLibraryState(onAddNew = onAddNew, modifier = Modifier.padding(top = 48.dp)) }
        } else {
          items(uiState.scripts, key = { it.id }) { script ->
            ScriptCard(
              script = script,
              onStart = { onStartTeleprompter(script.id) },
              onEdit = { onEditScript(script.id) },
              onDelete = { pendingDeleteScript = script },
            )
          }
        }
      }
    }
  }

  pendingDeleteScript?.let { script ->
    AlertDialog(
      onDismissRequest = { pendingDeleteScript = null },
      title = { Text(stringResource(R.string.delete_confirm_title)) },
      text = { Text("${script.title}\n\n${stringResource(R.string.delete_confirm_message)}") },
      confirmButton = {
        Button(
          onClick = {
            onDeleteScript(script.id)
            pendingDeleteScript = null
          }
        ) {
          Text(stringResource(R.string.confirm_delete))
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeleteScript = null }) {
          Text(stringResource(R.string.cancel))
        }
      },
    )
  }
}

@Composable
private fun FeaturedHeroCard(
  script: SpeechScriptEntity,
  onStart: () -> Unit,
  onEdit: () -> Unit,
) {
  val durationText = formatDuration(script.wordCount)
  Surface(
    onClick = onStart,
    shape = RoundedCornerShape(26.dp),
    color = MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        width = 1.dp,
        brush =
          Brush.linearGradient(
            colors =
              listOf(
                MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f),
              )
          ),
      ),
    modifier = Modifier.fillMaxWidth().testTag("featured_hero_card"),
  ) {
    Box(
      modifier =
        Modifier.fillMaxWidth()
          .background(
            Brush.linearGradient(
              colors =
                listOf(
                  MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                  MaterialTheme.colorScheme.surface,
                )
            )
          )
          .padding(20.dp)
    ) {
      Column {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            modifier = Modifier.weight(1f, fill = false),
          ) {
            Text(
              text = "БЫСТРЫЙ СТАРТ · ${script.subject.uppercase()}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
          }
          Spacer(modifier = Modifier.weight(0.01f))
          Text(
            text = "${script.wordCount} слов · $durationText",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
          )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
          text = script.title,
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
          text = script.content,
          style = MaterialTheme.typography.bodyMedium.copy(fontFamily = LexendFontFamily),
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Button(
            onClick = onStart,
            shape = RoundedCornerShape(14.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier = Modifier.weight(1f).testTag("hero_start_button"),
          ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Выступить сейчас")
          }

          IconButton(onClick = onEdit) {
            Icon(
              imageVector = Icons.Filled.Edit,
              contentDescription = stringResource(R.string.edit_script),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ScriptCard(
  script: SpeechScriptEntity,
  onStart: () -> Unit,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
) {
  val hasAiPrep = script.phoneticAliasesJson.length > 4
  val durationText = formatDuration(script.wordCount)

  OutlinedCard(
    onClick = onStart,
    modifier = Modifier.fillMaxWidth().testTag("script_card_${script.id}"),
    shape = RoundedCornerShape(22.dp),
    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
          ) {
            Text(
              text = script.subject,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          if (hasAiPrep) {
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.tertiaryContainer,
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.Filled.AutoAwesome,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onTertiaryContainer,
                  modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = "ИИ",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
              }
            }
          }
        }

        Text(
          text = "${script.wordCount} слов · $durationText",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          softWrap = false,
        )
      }

      Spacer(modifier = Modifier.height(10.dp))

      Text(
        text = script.title,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      Spacer(modifier = Modifier.height(6.dp))

      Text(
        text = script.content,
        style =
          MaterialTheme.typography.bodyMedium.copy(
            fontFamily = LexendFontFamily,
            fontWeight = FontWeight.Normal,
          ),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      Spacer(modifier = Modifier.height(14.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Button(
          onClick = onStart,
          shape = RoundedCornerShape(14.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primaryContainer,
              contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
          modifier = Modifier.testTag("start_script_button_${script.id}"),
        ) {
          Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.start_teleprompter))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          IconButton(
            onClick = onEdit,
            modifier = Modifier.testTag("edit_script_button_${script.id}"),
          ) {
            Icon(
              imageVector = Icons.Filled.Edit,
              contentDescription = stringResource(R.string.edit_script),
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(
            onClick = onDelete,
            modifier = Modifier.testTag("delete_script_button_${script.id}"),
          ) {
            Icon(
              imageVector = Icons.Filled.DeleteOutline,
              contentDescription = stringResource(R.string.delete_script),
              tint = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun EmptyLibraryState(onAddNew: () -> Unit, modifier: Modifier = Modifier) {
  Column(
    modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Box(
      modifier =
        Modifier.size(84.dp)
          .clip(CircleShape)
          .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Outlined.Description,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(40.dp),
      )
    }
    Spacer(modifier = Modifier.height(18.dp))
    Text(
      text = stringResource(R.string.empty_library_title),
      style = MaterialTheme.typography.titleLarge,
      color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(modifier = Modifier.height(8.dp))
    Text(
      text = stringResource(R.string.empty_library_subtitle),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(20.dp))
    Button(onClick = onAddNew, shape = RoundedCornerShape(16.dp)) {
      Icon(Icons.Filled.Add, contentDescription = null)
      Spacer(modifier = Modifier.width(8.dp))
      Text(stringResource(R.string.new_script_label))
    }
  }
}

private fun formatDuration(wordCount: Int): String {
  val estimatedSeconds = ((wordCount / 125.0) * 60.0).roundToInt().coerceAtLeast(10)
  return if (estimatedSeconds >= 60) {
    val mins = estimatedSeconds / 60
    val secs = estimatedSeconds % 60
    if (secs == 0) "~$mins мин" else "~$mins мин $secs сек"
  } else {
    "~$estimatedSeconds сек"
  }
}
