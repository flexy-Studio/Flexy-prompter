package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.ai.configureAppCheck
import com.example.ui.CueFlowViewModel
import com.example.ui.CueFlowViewModelFactory
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.TeleprompterScreen
import com.example.ui.theme.CueFlowTheme

private object Routes {
  const val LIBRARY = "library"
  const val EDITOR = "editor/{scriptId}"
  const val PROMPTER = "prompter/{scriptId}"

  fun editor(scriptId: Long = 0L) = "editor/$scriptId"
  fun prompter(scriptId: Long) = "prompter/$scriptId"
}

class MainActivity : ComponentActivity() {
  private lateinit var sharedViewModel: CueFlowViewModel

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    // Configure Firebase App Check with launch intent before rendering UI or ViewModels
    configureAppCheck(this, intent)

    sharedViewModel =
      ViewModelProvider(this, CueFlowViewModelFactory(application))[CueFlowViewModel::class.java]

    enableEdgeToEdge()
    setContent {
      CueFlowTheme {
        CueFlowApp(viewModel = sharedViewModel)
      }
    }
  }

  override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
    if (::sharedViewModel.isInitialized) {
      val hasMic =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
          PackageManager.PERMISSION_GRANTED
      when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> {
          if (sharedViewModel.onVolumeKeyPressed(isVolumeUp = true, hasMicPermission = hasMic)) {
            return true
          }
        }
        KeyEvent.KEYCODE_VOLUME_DOWN -> {
          if (sharedViewModel.onVolumeKeyPressed(isVolumeUp = false, hasMicPermission = hasMic)) {
            return true
          }
        }
      }
    }
    return super.onKeyDown(keyCode, event)
  }
}

@Composable
private fun CueFlowApp(viewModel: CueFlowViewModel) {
  val navController = rememberNavController()
  val libraryState by viewModel.libraryUiState.collectAsStateWithLifecycle()
  val teleprompterState by viewModel.teleprompterState.collectAsStateWithLifecycle()
  val aiPrepState by viewModel.aiPrepState.collectAsStateWithLifecycle()

  NavHost(navController = navController, startDestination = Routes.LIBRARY) {
    composable(Routes.LIBRARY) {
      LibraryScreen(
        uiState = libraryState,
        onSearchChange = viewModel::updateSearchQuery,
        onSubjectSelect = viewModel::selectSubjectFilter,
        onAddNew = { navController.navigate(Routes.editor(0L)) },
        onEditScript = { id -> navController.navigate(Routes.editor(id)) },
        onStartTeleprompter = { id -> navController.navigate(Routes.prompter(id)) },
        onDeleteScript = viewModel::deleteScript,
      )
    }

    composable(
      route = Routes.EDITOR,
      arguments = listOf(navArgument("scriptId") { type = NavType.LongType }),
    ) { backStackEntry ->
      val scriptId = backStackEntry.arguments?.getLong("scriptId") ?: 0L
      EditorScreen(
        scriptId = scriptId,
        aiPrepState = aiPrepState,
        loadScript = viewModel::getScriptById,
        onSave = viewModel::saveScript,
        onPrepareAi = viewModel::prepareAiAliasesForScript,
        onResetAiPrep = viewModel::resetAiPrepState,
        onNavigateBack = { navController.popBackStack() },
        onNavigateToPrompter = { savedId ->
          navController.navigate(Routes.prompter(savedId)) {
            popUpTo(Routes.LIBRARY)
          }
        },
      )
    }

    composable(
      route = Routes.PROMPTER,
      arguments = listOf(navArgument("scriptId") { type = NavType.LongType }),
    ) { backStackEntry ->
      val scriptId = backStackEntry.arguments?.getLong("scriptId") ?: 0L
      val activity = LocalContext.current as? Activity
      LaunchedEffect(scriptId) {
        if (teleprompterState.script?.id != scriptId) {
          viewModel.loadScriptForTeleprompter(scriptId)
        }
      }
      DisposableEffect(Unit) {
        onDispose {
          if (activity?.isChangingConfigurations != true) {
            viewModel.exitTeleprompterSession()
          }
        }
      }
      TeleprompterScreen(
        uiState = teleprompterState,
        onNavigateBack = {
          viewModel.exitTeleprompterSession()
          navController.popBackStack()
        },
        onToggleVoice = viewModel::toggleVoiceTracking,
        onToggleAutoScroll = viewModel::toggleAutoScroll,
        onReset = viewModel::resetTeleprompterToStart,
        onJumpToWord = viewModel::jumpToWord,
        onToggleOrientation = viewModel::toggleLandscapeMode,
        onToggleMemoryBlur = {
          viewModel.updateMemoryBlur(!teleprompterState.settings.memoryBlurEnabled)
        },
        onEnterStealth = viewModel::enterStealthAmoled,
        onExitStealth = viewModel::exitStealthAmoled,
        onStealthDoubleTap = viewModel::onStealthDoubleTap,
        onOpenSettings = viewModel::setSettingsSheetOpen,
        onOpenDiagnostics = viewModel::setDiagnosticsSheetOpen,
        onSimulatePhrase = { phrase -> viewModel.simulateSpokenInput(phrase, isFinal = true) },
        onFontSizeChange = viewModel::updateFontSize,
        onVisibleLinesChange = viewModel::updateVisibleLines,
        onUnreadOpacityChange = viewModel::updateUnreadOpacity,
        onHighlightByLetterChange = viewModel::updateHighlightByLetter,
        onFocusGuideChange = viewModel::updateFocusGuide,
        onMemoryBlurChange = viewModel::updateMemoryBlur,
        onCountdownChange = viewModel::updateCountdownEnabled,
        onVolumeKeysChange = viewModel::updateVolumeKeysEnabled,
        onAiNoiseBoostChange = viewModel::updateAiNoiseBoost,
        onTargetDurationChange = viewModel::updateTargetDurationSec,
        onFallbackWpmChange = viewModel::updateFallbackWpm,
        onSparkParticlesChange = viewModel::updateSparkParticlesEnabled,
      )
    }
  }
}
