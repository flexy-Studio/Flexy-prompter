package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R
import com.example.speech.AlignmentProgress
import com.example.speech.ListeningStatus
import com.example.speech.ScriptToken
import com.example.ui.OrientationMode
import com.example.ui.TeleprompterUiState
import com.example.ui.theme.CueLoudCoral
import com.example.ui.theme.LexendFontFamily
import com.example.ui.theme.LiveListeningGreen
import com.example.ui.theme.LiveRestartingAmber
import com.example.ui.theme.PureAmoledBlack
import com.example.ui.theme.PureAmoledWhite

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeleprompterScreen(
  uiState: TeleprompterUiState,
  onNavigateBack: () -> Unit,
  onToggleVoice: () -> Unit,
  onToggleAutoScroll: () -> Unit,
  onReset: () -> Unit,
  onJumpToWord: (Int) -> Unit,
  onToggleOrientation: (Boolean) -> Unit,
  onToggleMemoryBlur: () -> Unit,
  onEnterStealth: () -> Unit,
  onExitStealth: () -> Unit,
  onStealthDoubleTap: () -> Unit,
  onOpenSettings: (Boolean) -> Unit,
  onOpenDiagnostics: (Boolean) -> Unit,
  onSimulatePhrase: (String) -> Unit,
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
  val context = LocalContext.current
  val view = LocalView.current
  val density = LocalDensity.current

  var hasMicPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    )
  }
  var permissionDeniedOnce by remember { mutableStateOf(false) }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      hasMicPermission = granted
      if (granted) {
        onToggleVoice()
      } else {
        permissionDeniedOnce = true
      }
    }

  BackHandler {
    if (uiState.isStealthAmoled) {
      onExitStealth()
    } else {
      onNavigateBack()
    }
  }

  // Keep screen awake during presentation
  DisposableEffect(view, uiState.settings.keepScreenOn) {
    val window = (context as? Activity)?.window
    if (uiState.settings.keepScreenOn) {
      window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
  }

  // Apply manual or auto orientation mode cleanly
  DisposableEffect(uiState.orientationMode) {
    val activity = context as? Activity
    if (activity != null) {
      activity.requestedOrientation =
        when (uiState.orientationMode) {
          OrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
          OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
          OrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }
    onDispose {
      (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
  }

  // Hide system bars cleanly in AMOLED stealth mode
  DisposableEffect(view, uiState.isStealthAmoled) {
    val window = (context as? Activity)?.window
    if (window != null) {
      val controller = WindowCompat.getInsetsController(window, view)
      controller.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
      if (uiState.isStealthAmoled) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
      } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
      }
    }
    onDispose {
      val w = (context as? Activity)?.window
      if (w != null) {
        WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.systemBars())
      }
    }
  }

  val isStealth = uiState.isStealthAmoled
  val containerBg by
    animateColorAsState(
      targetValue = if (isStealth) PureAmoledBlack else MaterialTheme.colorScheme.background,
      animationSpec = tween(240),
      label = "amoledBg",
    )

  val isListeningActive =
    uiState.listeningStatus is ListeningStatus.Listening ||
      uiState.listeningStatus is ListeningStatus.Restarting

  val scriptText = uiState.script?.content.orEmpty()
  val totalWords = uiState.tokens.size.coerceAtLeast(1)
  val progressFraction =
    (uiState.alignment.completedWordCount.toFloat() / totalWords.toFloat()).coerceIn(0f, 1f)

  val scrollState = rememberScrollState()
  var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
  var isProgrammaticScroll by remember { mutableStateOf(false) }
  var isUserScrollOverride by remember { mutableStateOf(false) }
  var scrollResumeTick by remember { mutableIntStateOf(0) }
  var moreMenuExpanded by remember { mutableStateOf(false) }

  val lineHeightSp = uiState.settings.fontSizeSp * 1.44f
  val lineHeightPx = with(density) { lineHeightSp.sp.toPx() }
  val lineHeightDp = with(density) { lineHeightSp.sp.toDp() }

  // Allow free manual scrolling without stopping voice/auto-scroll; auto-return after 3 seconds
  LaunchedEffect(scrollState.isScrollInProgress) {
    if (scrollState.isScrollInProgress && !isProgrammaticScroll) {
      isUserScrollOverride = true
    }
  }
  LaunchedEffect(isUserScrollOverride, scrollState.isScrollInProgress) {
    if (isUserScrollOverride && !scrollState.isScrollInProgress) {
      kotlinx.coroutines.delay(3_000L)
      isUserScrollOverride = false
      scrollResumeTick++
    }
  }

  val targetScrollPx =
    remember(
      uiState.alignment.matchedCharEndOffset,
      uiState.settings.fontSizeSp,
      uiState.settings.visibleLines,
      textLayoutResult,
      scriptText,
    ) {
      val layout = textLayoutResult ?: return@remember null
      if (scriptText.isEmpty() || layout.layoutInput.text.length != scriptText.length) {
        return@remember null
      }
      val safeOffset = uiState.alignment.matchedCharEndOffset.coerceIn(0, scriptText.length)
      val activeLine = layout.getLineForOffset(safeOffset)
      val lineTop = layout.getLineTop(activeLine)
      if (uiState.settings.visibleLines > 0) {
        val leadLines = (uiState.settings.visibleLines - 1).coerceAtLeast(1) * 0.34f
        (lineTop - lineHeightPx * leadLines).toInt().coerceAtLeast(0)
      } else {
        (lineTop - lineHeightPx * 2f).toInt().coerceAtLeast(0)
      }
    }

  // Smooth auto-scroll only when the target line actually changes (never restarts mid-line!)
  LaunchedEffect(targetScrollPx, isUserScrollOverride, scrollResumeTick) {
    if (isUserScrollOverride) return@LaunchedEffect
    val destination = targetScrollPx ?: return@LaunchedEffect
    if (kotlin.math.abs(scrollState.value - destination) <= 2) return@LaunchedEffect
    isProgrammaticScroll = true
    try {
      scrollState.animateScrollTo(
        value = destination,
        animationSpec = tween(durationMillis = 140, easing = LinearOutSlowInEasing),
      )
    } finally {
      isProgrammaticScroll = false
    }
  }

  val contentColor = if (isStealth) PureAmoledWhite else MaterialTheme.colorScheme.onBackground

  Surface(
    modifier = Modifier.fillMaxSize(),
    color = containerBg,
    contentColor = contentColor,
  ) {
    BoxWithConstraints(
      modifier =
        Modifier.fillMaxSize().then(
          if (isStealth) {
            Modifier.pointerInput(Unit) {
              detectTapGestures(onDoubleTap = { onStealthDoubleTap() })
            }
          } else {
            Modifier
          }
        )
    ) {
      val isLandscape = maxWidth > maxHeight

      Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        // Compact Single-Row Studio Top Bar (hidden in AMOLED stealth mode)
        AnimatedVisibility(
          visible = !isStealth,
          enter = fadeIn(tween(200)),
          exit = fadeOut(tween(180)),
        ) {
          Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.testTag("prompter_back_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                  contentDescription = stringResource(R.string.back_cd),
                  tint = MaterialTheme.colorScheme.onBackground,
                )
              }

            Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
              Text(
                text = uiState.script?.title?.ifBlank { "Выступление" }.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = "${uiState.alignment.completedWordCount}/${uiState.tokens.size}",
                  style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  softWrap = false,
                )
                Text(
                  text = "·",
                  style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TimerAndWpmBadge(
                  elapsedSec = uiState.elapsedSeconds,
                  targetSec = uiState.settings.targetDurationSec,
                  liveWpm = uiState.liveWpm,
                )
              }
            }

            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
              Surface(
                onClick = onEnterStealth,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("amoled_mode_button"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = Icons.Filled.Brightness2,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(12.dp),
                  )
                  Spacer(modifier = Modifier.width(3.dp))
                  Text(
                    text = "AMOLED",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                    softWrap = false,
                  )
                }
              }

              IconButton(
                onClick = { onOpenSettings(true) },
                modifier = Modifier.testTag("prompter_settings_button"),
              ) {
                Icon(
                  imageVector = Icons.Filled.Tune,
                  contentDescription = stringResource(R.string.prompter_settings),
                  tint = MaterialTheme.colorScheme.onBackground,
                )
              }

              Box {
                IconButton(
                  onClick = { moreMenuExpanded = true },
                  modifier = Modifier.testTag("prompter_more_button"),
                ) {
                  Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = "Ещё",
                    tint = MaterialTheme.colorScheme.onBackground,
                  )
                }

                DropdownMenu(
                  expanded = moreMenuExpanded,
                  onDismissRequest = { moreMenuExpanded = false },
                ) {
                  val orientationLabel =
                    when (uiState.orientationMode) {
                      OrientationMode.AUTO -> "Поворот экрана (Авто)"
                      OrientationMode.LANDSCAPE -> "Поворот: Альбомный"
                      OrientationMode.PORTRAIT -> "Поворот: Портретный"
                    }
                  DropdownMenuItem(
                    text = { Text(orientationLabel) },
                    leadingIcon = {
                      Icon(Icons.Filled.ScreenRotation, contentDescription = null)
                    },
                    onClick = {
                      moreMenuExpanded = false
                      onToggleOrientation(isLandscape)
                    },
                    modifier = Modifier.testTag("rotate_orientation_button"),
                  )
                  DropdownMenuItem(
                    text = { Text("Режим заучивания") },
                    leadingIcon = {
                      Icon(
                        imageVector =
                          if (uiState.settings.memoryBlurEnabled) Icons.Filled.VisibilityOff
                          else Icons.Filled.Visibility,
                        contentDescription = null,
                      )
                    },
                    trailingIcon = {
                      if (uiState.settings.memoryBlurEnabled) {
                        Icon(
                          imageVector = Icons.Filled.Check,
                          contentDescription = null,
                          tint = MaterialTheme.colorScheme.primary,
                        )
                      }
                    },
                    onClick = {
                      moreMenuExpanded = false
                      onToggleMemoryBlur()
                    },
                    modifier = Modifier.testTag("memory_blur_button"),
                  )
                  DropdownMenuItem(
                    text = { Text("Диагностика и симулятор") },
                    leadingIcon = {
                      Icon(Icons.Filled.MonitorHeart, contentDescription = null)
                    },
                    onClick = {
                      moreMenuExpanded = false
                      onOpenDiagnostics(true)
                    },
                    modifier = Modifier.testTag("diagnostics_button"),
                  )
                }
              }
            }
          }

          LinearProgressIndicator(
            progress = { progressFraction },
            modifier = Modifier.fillMaxWidth().height(2.dp),
          )

          if (!isLandscape) {
            Spacer(modifier = Modifier.height(6.dp))
            StudioStatusStrip(
              uiState = uiState,
              hasMicPermission = hasMicPermission,
              permissionDeniedOnce = permissionDeniedOnce,
              onRequestMic = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
              onOpenAppSettings = { openAppSettings(context) },
              onOpenDiagnostics = { onOpenDiagnostics(true) },
              modifier = Modifier.padding(horizontal = 16.dp),
            )
          }
        }
      }

      // Main Stage Row (in Landscape Studio mode, puts compact controls on a slim right rail)
      Row(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        BoxWithConstraints(
          modifier =
            Modifier.weight(1f)
              .fillMaxHeight()
              .padding(horizontal = if (isStealth) 24.dp else if (isLandscape) 28.dp else 22.dp),
          contentAlignment = Alignment.Center,
        ) {
          val maxAvailableHeight = maxHeight
          val targetWindowHeight =
            if (uiState.settings.visibleLines > 0) {
              (lineHeightDp * uiState.settings.visibleLines + 12.dp).coerceAtMost(maxAvailableHeight)
            } else {
              maxAvailableHeight
            }

          val spokenColor =
            if (isStealth) PureAmoledWhite else MaterialTheme.colorScheme.onBackground
          val unreadColor =
            if (isStealth) {
              PureAmoledWhite.copy(alpha = uiState.settings.unreadOpacity)
            } else {
              MaterialTheme.colorScheme.onBackground.copy(alpha = uiState.settings.unreadOpacity)
            }
          val blurredCharFlags =
            remember(
              scriptText.length,
              uiState.tokens,
              uiState.alignment.activeWordIndex,
              uiState.alignment.completedWordCount,
              uiState.settings.memoryBlurEnabled,
            ) {
              computeBlurredCharFlags(
                textLength = scriptText.length,
                tokens = uiState.tokens,
                alignment = uiState.alignment,
                memoryBlurEnabled = uiState.settings.memoryBlurEnabled,
              )
            }

          val primaryAccentColor = MaterialTheme.colorScheme.primary
          val activeLineTopTarget =
            remember(
              uiState.alignment.matchedCharEndOffset,
              textLayoutResult,
              scriptText,
            ) {
              val layout = textLayoutResult ?: return@remember 0f
              if (scriptText.isEmpty() || layout.layoutInput.text.length != scriptText.length) {
                return@remember 0f
              }
              val safeOffset = uiState.alignment.matchedCharEndOffset.coerceIn(0, scriptText.length)
              val activeLine = layout.getLineForOffset(safeOffset)
              layout.getLineTop(activeLine)
            }
          val animatedFocusTop by
            animateFloatAsState(
              targetValue = activeLineTopTarget,
              animationSpec = tween(durationMillis = 100, easing = LinearOutSlowInEasing),
              label = "focusBarTop",
            )

          Box(
            modifier =
              Modifier.fillMaxWidth()
                .widthIn(max = if (isLandscape) 920.dp else 720.dp)
                .heightIn(max = targetWindowHeight)
                .clip(RoundedCornerShape(10.dp))
          ) {
            Column(
              modifier =
                Modifier.fillMaxWidth()
                  .verticalScroll(scrollState)
                  .padding(vertical = 8.dp)
            ) {
              val baseTextStyle =
                TextStyle(
                  fontFamily = LexendFontFamily,
                  fontSize = uiState.settings.fontSizeSp.sp,
                  lineHeight = lineHeightSp.sp,
                  fontWeight = FontWeight.Medium,
                )
              val completedEndChar =
                if (uiState.alignment.completedWordCount > 0 && uiState.tokens.isNotEmpty()) {
                  uiState.tokens[(uiState.alignment.completedWordCount - 1).coerceAtMost(uiState.tokens.lastIndex)].endChar
                } else {
                  0
                }
              val sparkSpokenEnd =
                if (uiState.settings.highlightByLetter) {
                  maxOf(completedEndChar, uiState.alignment.matchedCharEndOffset)
                } else {
                  completedEndChar
                }

              val focusBarModifier =
                if (uiState.settings.focusGuideEnabled) {
                  Modifier.drawBehind {
                    if (scriptText.isEmpty()) return@drawBehind
                    val barColor =
                      if (isStealth) PureAmoledWhite.copy(alpha = 0.55f)
                      else primaryAccentColor.copy(alpha = 0.78f)
                    drawRoundRect(
                      color = barColor,
                      topLeft = Offset(0f, animatedFocusTop + 4.dp.toPx()),
                      size =
                        Size(
                          3.dp.toPx(),
                          (lineHeightPx - 8.dp.toPx()).coerceAtLeast(12f),
                        ),
                      cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                  }
                } else {
                  Modifier
                }

              SparkTeleprompterText(
                scriptId = uiState.script?.id ?: 0L,
                displayText = scriptText,
                tokens = uiState.tokens,
                cues = uiState.cueMarkers,
                blurredCharFlags = blurredCharFlags,
                spokenEndChar = sparkSpokenEnd,
                baseTextStyle = baseTextStyle,
                spokenColor = spokenColor,
                unreadColor = unreadColor,
                sparksEnabled = uiState.settings.sparkParticlesEnabled,
                isStealth = isStealth,
                scrollValueProvider = { scrollState.value.toFloat() },
                viewportHeightPx = with(density) { targetWindowHeight.toPx() },
                lineHeightPx = lineHeightPx,
                onTextLayout = { textLayoutResult = it },
                onJumpToWord = onJumpToWord,
                modifier =
                  focusBarModifier.padding(
                    start = if (uiState.settings.focusGuideEnabled) 10.dp else 0.dp
                  ),
              )
              Spacer(modifier = Modifier.height(targetWindowHeight * 0.55f))
            }

            // Top & bottom fade masks matching background
            val fadeBase = if (isStealth) PureAmoledBlack else MaterialTheme.colorScheme.background
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .height(16.dp)
                  .align(Alignment.TopCenter)
                  .background(Brush.verticalGradient(listOf(fadeBase, Color.Transparent)))
            )
            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .height(20.dp)
                  .align(Alignment.BottomCenter)
                  .background(Brush.verticalGradient(listOf(Color.Transparent, fadeBase)))
            )
          }
        }

        // Compact Vertical Side Rail in Landscape Studio Mode
        if (!isStealth && isLandscape) {
          LandscapeSideControlRail(
            isListeningActive = isListeningActive,
            isAutoScrollActive = uiState.isAutoScrollActive,
            rmsLevel = uiState.rmsLevel,
            onReset = onReset,
            onMicClick = {
              if (hasMicPermission) onToggleVoice()
              else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onToggleAutoScroll = onToggleAutoScroll,
          )
        }
      }

      // Portrait Bottom Control Dock (hidden in AMOLED stealth & Landscape)
      AnimatedVisibility(
        visible = !isStealth && !isLandscape,
        enter = fadeIn(tween(200)) + slideInVertically { it / 2 },
        exit = fadeOut(tween(180)) + slideOutVertically { it / 2 },
      ) {
        StudioBottomControls(
          isListeningActive = isListeningActive,
          isAutoScrollActive = uiState.isAutoScrollActive,
          onReset = onReset,
          onMicClick = {
            if (hasMicPermission) {
              onToggleVoice()
            } else {
              permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
          },
          onToggleAutoScroll = onToggleAutoScroll,
        )
      }
    }

    // 3-2-1 Countdown Overlay
    AnimatedVisibility(
      visible = uiState.countdownRemaining != null,
      enter = fadeIn() + scaleIn(initialScale = 0.7f),
      exit = fadeOut() + scaleOut(targetScale = 1.2f),
      modifier = Modifier.align(Alignment.Center),
    ) {
      Surface(
        onClick = onToggleVoice,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
        modifier = Modifier.size(116.dp).testTag("countdown_overlay"),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Text(
            text = "${uiState.countdownRemaining ?: ""}",
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 48.sp),
            color = Color.White,
          )
        }
      }
    }

    // AMOLED Stealth Floating Overlay (ONLY shown on double-tap!)
    AnimatedVisibility(
      visible = isStealth && uiState.isStealthOverlayVisible,
      enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
      exit = fadeOut(tween(180)) + slideOutVertically { it / 2 },
      modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(18.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(28.dp),
        color = Color(0xEB141824),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        modifier = Modifier.testTag("amoled_stealth_overlay"),
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            IconButton(
              onClick = onReset,
              colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
              modifier = Modifier.testTag("stealth_reset_button"),
            ) {
              Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reset_to_start))
            }

            FilledIconButton(
              onClick = {
                if (hasMicPermission) onToggleVoice()
                else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
              },
              colors =
                IconButtonDefaults.filledIconButtonColors(
                  containerColor =
                    if (isListeningActive) LiveListeningGreen
                    else MaterialTheme.colorScheme.primary,
                  contentColor = Color.White,
                ),
              modifier = Modifier.size(50.dp).testTag("stealth_mic_button"),
            ) {
              Icon(
                imageVector = if (isListeningActive) Icons.Filled.Pause else Icons.Filled.Mic,
                contentDescription = null,
              )
            }

            IconButton(
              onClick = { onToggleOrientation(isLandscape) },
              colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
              modifier = Modifier.testTag("stealth_rotate_button"),
            ) {
              Icon(Icons.Filled.ScreenRotation, contentDescription = "Поворот")
            }

            IconButton(
              onClick = { onOpenSettings(true) },
              colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
              modifier = Modifier.testTag("stealth_settings_button"),
            ) {
              Icon(Icons.Filled.Tune, contentDescription = stringResource(R.string.prompter_settings))
            }

            FilledTonalButton(
              onClick = onExitStealth,
              shape = RoundedCornerShape(18.dp),
              colors =
                ButtonDefaults.filledTonalButtonColors(
                  containerColor = Color(0xFF282E42),
                  contentColor = Color.White,
                ),
              modifier = Modifier.testTag("exit_amoled_button"),
            ) {
              Text("Выйти")
            }
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = stringResource(R.string.amoled_stealth_hint),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.65f),
          )
        }
      }
    }
    }
  }

  if (uiState.isSettingsSheetOpen) {
    ModalBottomSheet(
      onDismissRequest = { onOpenSettings(false) },
      containerColor = MaterialTheme.colorScheme.surface,
    ) {
      PrompterSettingsSheetContent(
        settings = uiState.settings,
        onFontSizeChange = onFontSizeChange,
        onVisibleLinesChange = onVisibleLinesChange,
        onUnreadOpacityChange = onUnreadOpacityChange,
        onHighlightByLetterChange = onHighlightByLetterChange,
        onFocusGuideChange = onFocusGuideChange,
        onMemoryBlurChange = onMemoryBlurChange,
        onCountdownChange = onCountdownChange,
        onVolumeKeysChange = onVolumeKeysChange,
        onAiNoiseBoostChange = onAiNoiseBoostChange,
        onTargetDurationChange = onTargetDurationChange,
        onFallbackWpmChange = onFallbackWpmChange,
        onSparkParticlesChange = onSparkParticlesChange,
      )
    }
  }

  if (uiState.isDiagnosticsSheetOpen) {
    ModalBottomSheet(
      onDismissRequest = { onOpenDiagnostics(false) },
      containerColor = MaterialTheme.colorScheme.surface,
    ) {
      DiagnosticsAndSimulatorSheetContent(
        diagnosticInfo = uiState.diagnosticInfo,
        rmsLevel = uiState.rmsLevel,
        tokens = uiState.tokens,
        currentWordIndex = uiState.alignment.completedWordCount,
        onSimulatePhrase = onSimulatePhrase,
      )
    }
  }
}

@Composable
private fun TimerAndWpmBadge(elapsedSec: Int, targetSec: Int, liveWpm: Int) {
  val mins = elapsedSec / 60
  val secs = elapsedSec % 60
  val tMins = targetSec / 60
  val tSecs = targetSec % 60
  val formatted = "%d:%02d/%d:%02d".format(mins, secs, tMins, tSecs)
  val timerColor =
    when {
      elapsedSec > targetSec -> CueLoudCoral
      elapsedSec >= (targetSec * 0.85f).toInt() -> LiveRestartingAmber
      else -> MaterialTheme.colorScheme.primary
    }

  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Text(
      text = formatted,
      style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
      color = timerColor,
      maxLines = 1,
      softWrap = false,
    )
    if (liveWpm > 0) {
      Text(
        text = "· $liveWpm сл/м",
        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
        color = MaterialTheme.colorScheme.tertiary,
        maxLines = 1,
        softWrap = false,
      )
    }
  }
}

@Composable
private fun StudioStatusStrip(
  uiState: TeleprompterUiState,
  hasMicPermission: Boolean,
  permissionDeniedOnce: Boolean,
  onRequestMic: () -> Unit,
  onOpenAppSettings: () -> Unit,
  onOpenDiagnostics: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (!hasMicPermission) {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = stringResource(R.string.mic_permission_needed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
          )
          Spacer(modifier = Modifier.width(8.dp))
          TextButton(onClick = if (permissionDeniedOnce) onOpenAppSettings else onRequestMic) {
            Text(
              if (permissionDeniedOnce) stringResource(R.string.open_settings)
              else stringResource(R.string.grant_mic_permission)
            )
          }
        }
      }
    } else if (uiState.listeningStatus is ListeningStatus.Unavailable) {
      Surface(
        onClick = onOpenDiagnostics,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = "Распознавание речи недоступно: ${uiState.diagnosticInfo.lastErrorLabel}. Нажмите для теста без микрофона или включите автопрокрутку.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
      }
    } else {
      val (barColor, statusText) =
        when {
          uiState.isAiResyncing ->
            MaterialTheme.colorScheme.primary to stringResource(R.string.mic_ai_resync)
          uiState.isOffScriptFrozen &&
            (uiState.listeningStatus is ListeningStatus.Listening ||
              uiState.listeningStatus is ListeningStatus.Restarting) ->
            LiveRestartingAmber to stringResource(R.string.mic_frozen)
          uiState.listeningStatus is ListeningStatus.Listening ->
            LiveListeningGreen to stringResource(R.string.mic_listening)
          uiState.listeningStatus is ListeningStatus.Restarting ->
            LiveRestartingAmber to stringResource(R.string.mic_restarting)
          uiState.isAutoScrollActive ->
            MaterialTheme.colorScheme.tertiary to stringResource(R.string.mic_autoscroll)
          else ->
            MaterialTheme.colorScheme.onSurfaceVariant to stringResource(R.string.mic_paused)
        }

      Surface(
        onClick = onOpenDiagnostics,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.align(Alignment.CenterHorizontally),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          AudioEqualizerBars(
            rmsLevel = uiState.rmsLevel,
            isActive =
              uiState.listeningStatus is ListeningStatus.Listening || uiState.isAiResyncing,
            barColor = barColor,
          )
          Text(
            text = statusText,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          if (uiState.settings.aiNoiseBoostEnabled) {
            Icon(
              imageVector = Icons.Filled.AutoAwesome,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(15.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun LandscapeSideControlRail(
  isListeningActive: Boolean,
  isAutoScrollActive: Boolean,
  rmsLevel: Float,
  onReset: () -> Unit,
  onMicClick: () -> Unit,
  onToggleAutoScroll: () -> Unit,
) {
  Surface(
    tonalElevation = 4.dp,
    color = MaterialTheme.colorScheme.surface,
    shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxHeight().padding(vertical = 10.dp).navigationBarsPadding(),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.SpaceEvenly,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      AudioEqualizerBars(
        rmsLevel = rmsLevel,
        isActive = isListeningActive,
        barColor = if (isListeningActive) LiveListeningGreen else MaterialTheme.colorScheme.onSurfaceVariant,
      )

      FilledTonalIconButton(onClick = onReset, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reset_to_start))
      }

      FilledIconButton(
        onClick = onMicClick,
        colors =
          IconButtonDefaults.filledIconButtonColors(
            containerColor =
              if (isListeningActive) LiveListeningGreen else MaterialTheme.colorScheme.primary,
            contentColor = Color.White,
          ),
        modifier = Modifier.size(58.dp).testTag("landscape_mic_button"),
      ) {
        Icon(
          imageVector = if (isListeningActive) Icons.Filled.Pause else Icons.Filled.Mic,
          contentDescription = null,
        )
      }

      FilledTonalIconButton(
        onClick = onToggleAutoScroll,
        colors =
          IconButtonDefaults.filledTonalIconButtonColors(
            containerColor =
              if (isAutoScrollActive) MaterialTheme.colorScheme.tertiaryContainer
              else MaterialTheme.colorScheme.surfaceVariant
          ),
        modifier = Modifier.size(48.dp),
      ) {
        Icon(
          imageVector =
            if (isAutoScrollActive) Icons.Filled.Pause else Icons.Filled.SlowMotionVideo,
          contentDescription = stringResource(R.string.mic_autoscroll),
        )
      }
    }
  }
}

@Composable
private fun StudioBottomControls(
  isListeningActive: Boolean,
  isAutoScrollActive: Boolean,
  onReset: () -> Unit,
  onMicClick: () -> Unit,
  onToggleAutoScroll: () -> Unit,
) {
  Surface(
    tonalElevation = 4.dp,
    color = MaterialTheme.colorScheme.surface,
  ) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .padding(horizontal = 24.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
      FilledTonalIconButton(
        onClick = onReset,
        modifier = Modifier.size(48.dp).testTag("reset_prompter_button"),
      ) {
        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.reset_to_start))
      }

      Button(
        onClick = onMicClick,
        shape = RoundedCornerShape(24.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor =
              if (isListeningActive) LiveListeningGreen else MaterialTheme.colorScheme.primary,
            contentColor = Color.White,
          ),
        modifier = Modifier.height(52.dp).widthIn(min = 160.dp).testTag("mic_toggle_button"),
      ) {
        Icon(
          imageVector = if (isListeningActive) Icons.Filled.Pause else Icons.Filled.Mic,
          contentDescription = null,
          modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = if (isListeningActive) "Пауза" else "Старт (EN)",
          style = MaterialTheme.typography.titleMedium,
          maxLines = 1,
          softWrap = false,
        )
      }

      FilledTonalIconButton(
        onClick = onToggleAutoScroll,
        colors =
          IconButtonDefaults.filledTonalIconButtonColors(
            containerColor =
              if (isAutoScrollActive) MaterialTheme.colorScheme.tertiaryContainer
              else MaterialTheme.colorScheme.surfaceVariant
          ),
        modifier = Modifier.size(48.dp).testTag("autoscroll_toggle_button"),
      ) {
        Icon(
          imageVector =
            if (isAutoScrollActive) Icons.Filled.Pause else Icons.Filled.SlowMotionVideo,
          contentDescription = stringResource(R.string.mic_autoscroll),
        )
      }
    }
  }
}

private fun computeBlurredCharFlags(
  textLength: Int,
  tokens: List<ScriptToken>,
  alignment: AlignmentProgress,
  memoryBlurEnabled: Boolean,
): BooleanArray {
  if (!memoryBlurEnabled || tokens.isEmpty() || textLength <= 0) return BooleanArray(0)
  val hideFromIndex = (alignment.activeWordIndex + 1).coerceAtLeast(alignment.completedWordCount)
  val flags = BooleanArray(textLength)
  for (t in tokens) {
    if (t.index >= hideFromIndex && t.original.length >= 3 && t.index % 3 != 0) {
      val start = t.startChar.coerceIn(0, textLength)
      val end = t.endChar.coerceIn(0, textLength)
      for (cIdx in start until end) {
        flags[cIdx] = true
      }
    }
  }
  return flags
}

private fun openAppSettings(context: Context) {
  val intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
      data = Uri.fromParts("package", context.packageName, null)
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  runCatching { context.startActivity(intent) }
}
