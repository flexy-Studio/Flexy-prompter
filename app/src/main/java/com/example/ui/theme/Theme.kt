package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val DarkColorScheme =
  darkColorScheme(
    primary = IndigoPrimaryDark,
    onPrimary = OnIndigoPrimaryDark,
    primaryContainer = IndigoContainerDark,
    onPrimaryContainer = OnIndigoContainerDark,
    secondary = SlateSecondaryDark,
    secondaryContainer = SlateContainerDark,
    tertiary = MintTertiaryDark,
    tertiaryContainer = MintContainerDark,
    background = StudioDarkBg,
    surface = StudioDarkSurface,
    surfaceVariant = StudioDarkSurfaceVar,
    outlineVariant = StudioOutline,
  )

private val LightColorScheme =
  lightColorScheme(
    primary = IndigoPrimary,
    onPrimary = OnIndigoPrimary,
    primaryContainer = IndigoContainer,
    onPrimaryContainer = OnIndigoContainer,
    secondary = SlateSecondary,
    secondaryContainer = SlateContainer,
    tertiary = MintTertiary,
    tertiaryContainer = MintContainer,
    background = StudioLightBg,
    surface = StudioLightSurface,
    surfaceVariant = StudioLightSurfaceVar,
  )

val CueFlowShapes =
  Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
  )

@Composable
fun CueFlowTheme(
  darkTheme: Boolean = true,
  dynamicColor: Boolean = true,
  content: @Composable () -> Unit,
) {
  val colorScheme =
    when {
      dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
        val context = LocalContext.current
        if (darkTheme) {
          dynamicDarkColorScheme(context).copy(
            background = StudioDarkBg,
            surface = StudioDarkSurface,
            surfaceVariant = StudioDarkSurfaceVar,
            outlineVariant = StudioOutline,
          )
        } else {
          dynamicLightColorScheme(context)
        }
      }
      darkTheme -> DarkColorScheme
      else -> LightColorScheme
    }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = CueFlowShapes,
    content = content,
  )
}
