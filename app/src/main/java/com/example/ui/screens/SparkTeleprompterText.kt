package com.example.ui.screens

import android.graphics.BlurMaskFilter
import android.graphics.Typeface
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.util.lerp
import com.example.speech.CueMarker
import com.example.speech.CueMarkerType
import com.example.speech.ScriptToken
import com.example.ui.theme.CueLoudCoral
import com.example.ui.theme.CuePauseAmber
import com.example.ui.theme.CueSlowMint
import com.example.ui.theme.PureAmoledWhite
import kotlin.math.pow
import kotlin.random.Random

private const val MAX_ACTIVE_SPARKS = 90
private const val ILLUMINATION_TRANSITION_MS = 120L
private const val UNREAD_TEXT_SCALE = 0.92f
private const val SPOKEN_TEXT_SCALE = 1.06f

private data class SparkParticle(
  val startX: Float,
  val startY: Float,
  val vxPxPerSec: Float,
  val vyPxPerSec: Float,
  val radiusPx: Float,
  val initialAlpha: Float,
  val createdMs: Long,
  val lifetimeMs: Long,
  val color: Color,
)

@Composable
fun SparkTeleprompterText(
  scriptId: Long,
  displayText: String,
  tokens: List<ScriptToken>,
  cues: List<CueMarker>,
  blurredCharIndices: Set<Int>,
  spokenEndChar: Int,
  baseTextStyle: TextStyle,
  spokenColor: Color,
  unreadColor: Color,
  sparksEnabled: Boolean,
  isStealth: Boolean,
  scrollValuePx: Float,
  viewportHeightPx: Float,
  lineHeightPx: Float,
  onTextLayout: (TextLayoutResult) -> Unit,
  onJumpToWord: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val textMeasurer = rememberTextMeasurer()
  val fontFamilyResolver = LocalFontFamilyResolver.current
  var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

  // Fixed slightly airy letter spacing prevents layout reflow and keeps 1.06x spoken glyphs crisp
  val lockedLayoutStyle =
    remember(baseTextStyle) {
      baseTextStyle.copy(
        color = Color.Transparent,
        letterSpacing = 0.02.em,
      )
    }

  val resolvedTypefaceState =
    remember(lockedLayoutStyle.fontFamily, lockedLayoutStyle.fontWeight) {
      fontFamilyResolver.resolve(
        fontFamily = lockedLayoutStyle.fontFamily,
        fontWeight = lockedLayoutStyle.fontWeight ?: FontWeight.Medium,
      )
    }
  val resolvedTypeface = resolvedTypefaceState.value as? Typeface

  val fontSizePx = with(density) { lockedLayoutStyle.fontSize.toPx() }
  val blurPaint =
    remember(fontSizePx, resolvedTypeface) {
      val blurRadius = (fontSizePx * 0.48f).coerceIn(14f, 44f)
      android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resolvedTypeface
        textSize = fontSizePx * UNREAD_TEXT_SCALE
        maskFilter = BlurMaskFilter(blurRadius, BlurMaskFilter.Blur.NORMAL)
      }
    }

  val glyphCache =
    remember(lockedLayoutStyle.fontSize, lockedLayoutStyle.fontWeight, lockedLayoutStyle.letterSpacing) {
      HashMap<Char, TextLayoutResult>(96)
    }

  var prevSpokenEnd by remember(scriptId, displayText.length) { mutableIntStateOf(0) }
  val charLitAtMs = remember(scriptId, displayText.length) { mutableStateMapOf<Int, Long>() }
  val particles = remember(scriptId) { mutableStateListOf<SparkParticle>() }
  var frameNowMs by remember { mutableLongStateOf(0L) }
  var isTickerRunning by remember { mutableStateOf(false) }

  val gravityPx = with(density) { 145.dp.toPx() }
  val minRadiusPx = with(density) { 1.3.dp.toPx() }
  val maxRadiusPx = with(density) { 2.7.dp.toPx() }
  val maxVxPx = with(density) { 26.dp.toPx() }
  val minVyPx = with(density) { 12.dp.toPx() }
  val maxVyPx = with(density) { 46.dp.toPx() }

  LaunchedEffect(spokenEndChar, sparksEnabled) {
    val safeEnd = spokenEndChar.coerceIn(0, displayText.length)
    val now = System.nanoTime() / 1_000_000L

    if (safeEnd < prevSpokenEnd) {
      particles.clear()
      val keysToRemove = charLitAtMs.keys.filter { it >= safeEnd }
      keysToRemove.forEach { charLitAtMs.remove(it) }
      prevSpokenEnd = safeEnd
      return@LaunchedEffect
    }

    if (safeEnd > prevSpokenEnd) {
      for (idx in prevSpokenEnd until safeEnd) {
        if (idx < displayText.length && !displayText[idx].isWhitespace()) {
          charLitAtMs[idx] = now
        }
      }

      val layout = layoutResult
      if (
        sparksEnabled &&
          layout != null &&
          layout.layoutInput.text.length == displayText.length
      ) {
        val rng = Random(now xor safeEnd.toLong())
        val nonSpaceIndices =
          (prevSpokenEnd until safeEnd).filter { idx ->
            idx < displayText.length && !displayText[idx].isWhitespace()
          }
        val sampled =
          if (nonSpaceIndices.size > 10) {
            nonSpaceIndices.filterIndexed { i, _ -> i % 2 == 0 }.take(10)
          } else {
            nonSpaceIndices
          }
        val sparkColor = if (isStealth) PureAmoledWhite else Color(0xFFF3F6FF)
        for (charIdx in sampled) {
          val box = layout.getBoundingBox(charIdx)
          val count = if (sampled.size <= 3) 3 else 2
          repeat(count) {
            if (particles.size >= MAX_ACTIVE_SPARKS) {
              particles.removeAt(0)
            }
            val spawnX = box.left + rng.nextFloat() * box.width.coerceAtLeast(4f)
            val spawnY = box.bottom - box.height * (0.12f + rng.nextFloat() * 0.25f)
            particles.add(
              SparkParticle(
                startX = spawnX,
                startY = spawnY,
                vxPxPerSec = (rng.nextFloat() * 2f - 1f) * maxVxPx,
                vyPxPerSec = minVyPx + rng.nextFloat() * (maxVyPx - minVyPx),
                radiusPx = minRadiusPx + rng.nextFloat() * (maxRadiusPx - minRadiusPx),
                initialAlpha = 0.65f + rng.nextFloat() * 0.35f,
                createdMs = now,
                lifetimeMs = 520L + rng.nextLong(320L),
                color = sparkColor,
              )
            )
          }
        }
      }

      frameNowMs = now
      isTickerRunning = true
    }
    prevSpokenEnd = safeEnd
  }

  LaunchedEffect(isTickerRunning) {
    if (!isTickerRunning) return@LaunchedEffect
    while (true) {
      withFrameMillis {
        val now = System.nanoTime() / 1_000_000L
        frameNowMs = now
        particles.removeAll { now - it.createdMs >= it.lifetimeMs }
        val hasActiveCharAnim =
          charLitAtMs.values.any { litAt -> now - litAt < ILLUMINATION_TRANSITION_MS }
        if (particles.isEmpty() && !hasActiveCharAnim) {
          isTickerRunning = false
        }
      }
      if (!isTickerRunning) break
    }
  }

  Text(
    text = displayText,
    style = lockedLayoutStyle,
    onTextLayout = { result ->
      layoutResult = result
      onTextLayout(result)
    },
    modifier =
      modifier
        .fillMaxWidth()
        .testTag("teleprompter_text")
        .then(
          if (!isStealth) {
            Modifier.pointerInput(tokens) {
              detectTapGestures { tapOffset ->
                val layout = layoutResult ?: return@detectTapGestures
                val charOffset = layout.getOffsetForPosition(tapOffset)
                val matched = findNearestTokenIndex(tokens, charOffset)
                if (matched != null) onJumpToWord(matched)
              }
            }
          } else {
            Modifier
          }
        )
        .drawWithContent {
          val layout = layoutResult ?: return@drawWithContent
          if (layout.layoutInput.text.length != displayText.length || displayText.isEmpty()) {
            return@drawWithContent
          }

          val now = frameNowMs
          val topBound = (scrollValuePx - lineHeightPx * 1.4f).coerceAtLeast(0f)
          val bottomBound = scrollValuePx + viewportHeightPx + lineHeightPx * 1.4f
          val blurJitterX = fontSizePx * 0.16f
          val blurJitterY = fontSizePx * 0.08f
          val frostedHazeColor = spokenColor.copy(alpha = 0.09f)

          for (line in 0 until layout.lineCount) {
            val lineTop = layout.getLineTop(line)
            val lineBottom = layout.getLineBottom(line)
            if (lineBottom < topBound) continue
            if (lineTop > bottomBound) break

            val lineBaseline = layout.getLineBaseline(line)
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line, visibleEnd = true).coerceAtMost(displayText.length)

            for (i in lineStart until lineEnd) {
              val ch = displayText[i]
              if (ch.isWhitespace()) continue

              val box = layout.getBoundingBox(i)
              val isBlurred = i >= spokenEndChar && i in blurredCharIndices

              if (isBlurred) {
                // Multi-pass Gaussian smear + subtle frosted haze renders letters completely unreadable
                drawRect(
                  color = frostedHazeColor,
                  topLeft = Offset(box.left - 1f, box.top + box.height * 0.12f),
                  size = androidx.compose.ui.geometry.Size(box.width + 2f, box.height * 0.78f),
                )
                val glyphStr = ch.toString()
                blurPaint.color = spokenColor.copy(alpha = 0.34f).toArgb()
                drawIntoCanvas { canvas ->
                  val nc = canvas.nativeCanvas
                  nc.drawText(glyphStr, box.left - blurJitterX, lineBaseline - blurJitterY, blurPaint)
                  nc.drawText(glyphStr, box.left + blurJitterX, lineBaseline + blurJitterY, blurPaint)
                  nc.drawText(glyphStr, box.left + blurJitterX * 0.6f, lineBaseline - blurJitterY, blurPaint)
                  nc.drawText(glyphStr, box.left - blurJitterX * 0.6f, lineBaseline + blurJitterY, blurPaint)
                }
                continue
              }

              val charLayout =
                glyphCache.getOrPut(ch) {
                  textMeasurer.measure(
                    text = ch.toString(),
                    style = lockedLayoutStyle,
                    maxLines = 1,
                    softWrap = false,
                  )
                }

              val drawX = box.left + (box.width - charLayout.size.width) * 0.5f
              val drawY = lineBaseline - charLayout.firstBaseline
              val pivot =
                Offset(
                  x = drawX + charLayout.size.width * 0.5f,
                  y = drawY + charLayout.firstBaseline * 0.68f,
                )

              val p =
                if (i < spokenEndChar) {
                  val litAt = charLitAtMs[i]
                  if (litAt == null) {
                    1f
                  } else {
                    val rawT = ((now - litAt).toFloat() / ILLUMINATION_TRANSITION_MS).coerceIn(0f, 1f)
                    1f - (1f - rawT) * (1f - rawT) * (1f - rawT)
                  }
                } else {
                  0f
                }

              val scale = lerp(UNREAD_TEXT_SCALE, SPOKEN_TEXT_SCALE, p)
              val cueMatch = cues.firstOrNull { i in it.startChar until it.endChar }
              val targetGlyphColor =
                when (cueMatch?.type) {
                  CueMarkerType.PAUSE -> CuePauseAmber
                  CueMarkerType.LOUD -> CueLoudCoral
                  CueMarkerType.SLOW -> CueSlowMint
                  null -> spokenColor
                }
              val baseUnreadGlyphColor =
                when (cueMatch?.type) {
                  CueMarkerType.PAUSE -> CuePauseAmber.copy(alpha = 0.72f)
                  CueMarkerType.LOUD -> CueLoudCoral.copy(alpha = 0.72f)
                  CueMarkerType.SLOW -> CueSlowMint.copy(alpha = 0.72f)
                  null -> unreadColor
                }
              val glyphColor = lerp(baseUnreadGlyphColor, targetGlyphColor, p)

              withTransform({
                scale(scaleX = scale, scaleY = scale, pivot = pivot)
              }) {
                drawText(
                  textLayoutResult = charLayout,
                  color = glyphColor,
                  topLeft = Offset(drawX, drawY),
                )
              }
            }
          }

          if (sparksEnabled && particles.isNotEmpty()) {
            for (idx in 0 until particles.size) {
              val particle = particles[idx]
              val elapsedMs = now - particle.createdMs
              if (elapsedMs < 0L || elapsedMs >= particle.lifetimeMs) continue
              val t = (elapsedMs.toFloat() / particle.lifetimeMs.toFloat()).coerceIn(0f, 1f)
              val elapsedSec = elapsedMs / 1000f

              val x = particle.startX + particle.vxPxPerSec * elapsedSec
              val y =
                particle.startY +
                  particle.vyPxPerSec * elapsedSec +
                  0.5f * gravityPx * elapsedSec * elapsedSec
              val radius = (particle.radiusPx * (1f - t * 0.6f)).coerceAtLeast(0.6f)
              val alpha = particle.initialAlpha * (1f - t).pow(1.4f)

              drawCircle(
                color = particle.color.copy(alpha = alpha * 0.25f),
                radius = radius * 2.2f,
                center = Offset(x, y),
              )
              drawCircle(
                color = particle.color.copy(alpha = alpha),
                radius = radius,
                center = Offset(x, y),
              )
            }
          }
        },
  )
}

private fun findNearestTokenIndex(tokens: List<ScriptToken>, charOffset: Int): Int? {
  if (tokens.isEmpty()) return null
  val exact = tokens.firstOrNull { charOffset in it.startChar..it.endChar }
  if (exact != null) return exact.index
  return tokens.minByOrNull { kotlin.math.abs(it.startChar - charOffset) }?.index
}
