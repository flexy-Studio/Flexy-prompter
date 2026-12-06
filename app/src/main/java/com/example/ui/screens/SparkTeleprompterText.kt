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
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.text.TextMeasurer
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

private const val MAX_ACTIVE_SPARKS = 48
private const val ILLUMINATION_TRANSITION_MS = 120L
private const val UNREAD_TEXT_SCALE = 0.92f
private const val SPOKEN_TEXT_SCALE = 1.06f

private const val CUE_NONE: Byte = 0
private const val CUE_PAUSE: Byte = 1
private const val CUE_LOUD: Byte = 2
private const val CUE_SLOW: Byte = 3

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

private class PrecomputedTextGeometry(
  val textLength: Int,
  val lineCount: Int,
  val lineTops: FloatArray,
  val lineBottoms: FloatArray,
  val lineBaselines: FloatArray,
  val lineStarts: IntArray,
  val lineEnds: IntArray,
  val charDrawable: BooleanArray,
  val boxLeft: FloatArray,
  val boxTop: FloatArray,
  val boxWidth: FloatArray,
  val boxHeight: FloatArray,
  val drawX: FloatArray,
  val drawY: FloatArray,
  val pivotX: FloatArray,
  val pivotY: FloatArray,
  val cueTypeCode: ByteArray,
  val charLayouts: Array<TextLayoutResult?>,
  val charStrings: Array<String?>,
)

@Composable
fun SparkTeleprompterText(
  scriptId: Long,
  displayText: String,
  tokens: List<ScriptToken>,
  cues: List<CueMarker>,
  blurredCharFlags: BooleanArray,
  spokenEndChar: Int,
  baseTextStyle: TextStyle,
  spokenColor: Color,
  unreadColor: Color,
  sparksEnabled: Boolean,
  isStealth: Boolean,
  scrollValueProvider: () -> Float,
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

  val precomputed =
    remember(layoutResult, displayText, cues, lockedLayoutStyle) {
      val layout = layoutResult ?: return@remember null
      if (displayText.isEmpty() || layout.layoutInput.text.length != displayText.length) {
        return@remember null
      }
      buildPrecomputedGeometry(
        layout = layout,
        displayText = displayText,
        cues = cues,
        lockedLayoutStyle = lockedLayoutStyle,
        textMeasurer = textMeasurer,
        glyphCache = glyphCache,
      )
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

  LaunchedEffect(spokenEndChar, sparksEnabled, precomputed) {
    val safeEnd = spokenEndChar.coerceIn(0, displayText.length)
    val now = System.nanoTime() / 1_000_000L

    if (safeEnd < prevSpokenEnd) {
      particles.clear()
      charLitAtMs.clear()
      prevSpokenEnd = safeEnd
      return@LaunchedEffect
    }

    if (safeEnd > prevSpokenEnd) {
      // Prune completed character transitions so map stays tiny (<= 16 items)
      val staleKeys = charLitAtMs.entries.filter { now - it.value >= ILLUMINATION_TRANSITION_MS }.map { it.key }
      staleKeys.forEach { charLitAtMs.remove(it) }

      val nonSpaceIndices = ArrayList<Int>(16)
      for (idx in prevSpokenEnd until safeEnd) {
        if (idx < displayText.length && !displayText[idx].isWhitespace()) {
          nonSpaceIndices.add(idx)
        }
      }

      // On multi-word catch-up, animate only the trailing 10 chars to keep frame times flat
      val animTarget = if (nonSpaceIndices.size > 10) nonSpaceIndices.takeLast(10) else nonSpaceIndices
      for (idx in animTarget) {
        charLitAtMs[idx] = now
      }

      val geom = precomputed
      if (sparksEnabled && geom != null && nonSpaceIndices.isNotEmpty()) {
        val rng = Random(now xor safeEnd.toLong())
        val sampled = if (nonSpaceIndices.size > 6) nonSpaceIndices.takeLast(6) else nonSpaceIndices
        val sparkColor = if (isStealth) PureAmoledWhite else Color(0xFFF3F6FF)
        val countPerChar = if (sampled.size <= 3) 2 else 1
        for (charIdx in sampled) {
          if (charIdx >= geom.textLength || !geom.charDrawable[charIdx]) continue
          val bLeft = geom.boxLeft[charIdx]
          val bWidth = geom.boxWidth[charIdx].coerceAtLeast(4f)
          val bBottom = geom.boxTop[charIdx] + geom.boxHeight[charIdx]
          val bHeight = geom.boxHeight[charIdx]
          repeat(countPerChar) {
            if (particles.size >= MAX_ACTIVE_SPARKS) {
              particles.removeAt(0)
            }
            val spawnX = bLeft + rng.nextFloat() * bWidth
            val spawnY = bBottom - bHeight * (0.12f + rng.nextFloat() * 0.25f)
            particles.add(
              SparkParticle(
                startX = spawnX,
                startY = spawnY,
                vxPxPerSec = (rng.nextFloat() * 2f - 1f) * maxVxPx,
                vyPxPerSec = minVyPx + rng.nextFloat() * (maxVyPx - minVyPx),
                radiusPx = minRadiusPx + rng.nextFloat() * (maxRadiusPx - minRadiusPx),
                initialAlpha = 0.65f + rng.nextFloat() * 0.35f,
                createdMs = now,
                lifetimeMs = 460L + rng.nextLong(260L),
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
        val completedKeys =
          charLitAtMs.entries.filter { now - it.value >= ILLUMINATION_TRANSITION_MS }.map { it.key }
        completedKeys.forEach { charLitAtMs.remove(it) }
        if (particles.isEmpty() && charLitAtMs.isEmpty()) {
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
          val geom = precomputed ?: return@drawWithContent
          val now = frameNowMs
          val scrollPx = scrollValueProvider()
          val topBound = (scrollPx - lineHeightPx * 1.4f).coerceAtLeast(0f)
          val bottomBound = scrollPx + viewportHeightPx + lineHeightPx * 1.4f
          val blurJitterX = fontSizePx * 0.16f
          val blurJitterY = fontSizePx * 0.08f
          val frostedHazeColor = spokenColor.copy(alpha = 0.09f)
          val blurInkArgb = spokenColor.copy(alpha = 0.34f).toArgb()
          val blurFlagSize = blurredCharFlags.size

          for (line in 0 until geom.lineCount) {
            val lineBottom = geom.lineBottoms[line]
            if (lineBottom < topBound) continue
            val lineTop = geom.lineTops[line]
            if (lineTop > bottomBound) break

            val lineBaseline = geom.lineBaselines[line]
            val lineStart = geom.lineStarts[line]
            val lineEnd = geom.lineEnds[line]

            for (i in lineStart until lineEnd) {
              if (!geom.charDrawable[i]) continue

              val isBlurred = i >= spokenEndChar && i < blurFlagSize && blurredCharFlags[i]
              if (isBlurred) {
                val bLeft = geom.boxLeft[i]
                val bTop = geom.boxTop[i]
                val bWidth = geom.boxWidth[i]
                val bHeight = geom.boxHeight[i]
                drawRect(
                  color = frostedHazeColor,
                  topLeft = Offset(bLeft - 1f, bTop + bHeight * 0.12f),
                  size = Size(bWidth + 2f, bHeight * 0.78f),
                )
                val glyphStr = geom.charStrings[i] ?: continue
                blurPaint.color = blurInkArgb
                drawIntoCanvas { canvas ->
                  val nc = canvas.nativeCanvas
                  nc.drawText(glyphStr, bLeft - blurJitterX, lineBaseline - blurJitterY, blurPaint)
                  nc.drawText(glyphStr, bLeft + blurJitterX, lineBaseline + blurJitterY, blurPaint)
                  nc.drawText(glyphStr, bLeft + blurJitterX * 0.6f, lineBaseline - blurJitterY, blurPaint)
                  nc.drawText(glyphStr, bLeft - blurJitterX * 0.6f, lineBaseline + blurJitterY, blurPaint)
                }
                continue
              }

              val charLayout = geom.charLayouts[i] ?: continue
              val p =
                if (i < spokenEndChar) {
                  val litAt = charLitAtMs[i]
                  if (litAt == null) {
                    1f
                  } else {
                    val rawT = ((now - litAt).toFloat() / ILLUMINATION_TRANSITION_MS).coerceIn(0f, 1f)
                    val inv = 1f - rawT
                    1f - inv * inv * inv
                  }
                } else {
                  0f
                }

              val scale = lerp(UNREAD_TEXT_SCALE, SPOKEN_TEXT_SCALE, p)
              val cueCode = geom.cueTypeCode[i]
              val targetGlyphColor =
                when (cueCode) {
                  CUE_PAUSE -> CuePauseAmber
                  CUE_LOUD -> CueLoudCoral
                  CUE_SLOW -> CueSlowMint
                  else -> spokenColor
                }
              val baseUnreadGlyphColor =
                when (cueCode) {
                  CUE_PAUSE -> CuePauseAmber.copy(alpha = 0.72f)
                  CUE_LOUD -> CueLoudCoral.copy(alpha = 0.72f)
                  CUE_SLOW -> CueSlowMint.copy(alpha = 0.72f)
                  else -> unreadColor
                }
              val glyphColor =
                when {
                  p <= 0f -> baseUnreadGlyphColor
                  p >= 1f -> targetGlyphColor
                  else -> lerp(baseUnreadGlyphColor, targetGlyphColor, p)
                }

              val dX = geom.drawX[i]
              val dY = geom.drawY[i]
              val pX = geom.pivotX[i]
              val pY = geom.pivotY[i]

              withTransform({
                scale(scaleX = scale, scaleY = scale, pivot = Offset(pX, pY))
              }) {
                drawText(
                  textLayoutResult = charLayout,
                  color = glyphColor,
                  topLeft = Offset(dX, dY),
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

private fun buildPrecomputedGeometry(
  layout: TextLayoutResult,
  displayText: String,
  cues: List<CueMarker>,
  lockedLayoutStyle: TextStyle,
  textMeasurer: TextMeasurer,
  glyphCache: HashMap<Char, TextLayoutResult>,
): PrecomputedTextGeometry {
  val n = displayText.length
  val lineCount = layout.lineCount
  val lineTops = FloatArray(lineCount)
  val lineBottoms = FloatArray(lineCount)
  val lineBaselines = FloatArray(lineCount)
  val lineStarts = IntArray(lineCount)
  val lineEnds = IntArray(lineCount)

  val charDrawable = BooleanArray(n)
  val boxLeft = FloatArray(n)
  val boxTop = FloatArray(n)
  val boxWidth = FloatArray(n)
  val boxHeight = FloatArray(n)
  val drawX = FloatArray(n)
  val drawY = FloatArray(n)
  val pivotX = FloatArray(n)
  val pivotY = FloatArray(n)
  val cueTypeCode = ByteArray(n)
  val charLayouts = arrayOfNulls<TextLayoutResult>(n)
  val charStrings = arrayOfNulls<String>(n)

  for (cue in cues) {
    val code =
      when (cue.type) {
        CueMarkerType.PAUSE -> CUE_PAUSE
        CueMarkerType.LOUD -> CUE_LOUD
        CueMarkerType.SLOW -> CUE_SLOW
      }
    val start = cue.startChar.coerceIn(0, n)
    val end = cue.endChar.coerceIn(0, n)
    for (idx in start until end) {
      cueTypeCode[idx] = code
    }
  }

  for (line in 0 until lineCount) {
    lineTops[line] = layout.getLineTop(line)
    lineBottoms[line] = layout.getLineBottom(line)
    val baseline = layout.getLineBaseline(line)
    lineBaselines[line] = baseline
    val lStart = layout.getLineStart(line)
    val lEnd = layout.getLineEnd(line, visibleEnd = true).coerceAtMost(n)
    lineStarts[line] = lStart
    lineEnds[line] = lEnd

    for (i in lStart until lEnd) {
      val ch = displayText[i]
      if (ch.isWhitespace()) continue

      charDrawable[i] = true
      val str = ch.toString()
      charStrings[i] = str

      val box = layout.getBoundingBox(i)
      boxLeft[i] = box.left
      boxTop[i] = box.top
      boxWidth[i] = box.width
      boxHeight[i] = box.height

      val cLayout =
        glyphCache.getOrPut(ch) {
          textMeasurer.measure(
            text = str,
            style = lockedLayoutStyle,
            maxLines = 1,
            softWrap = false,
          )
        }
      charLayouts[i] = cLayout

      val dx = box.left + (box.width - cLayout.size.width) * 0.5f
      val dy = baseline - cLayout.firstBaseline
      drawX[i] = dx
      drawY[i] = dy
      pivotX[i] = dx + cLayout.size.width * 0.5f
      pivotY[i] = dy + cLayout.firstBaseline * 0.68f
    }
  }

  return PrecomputedTextGeometry(
    textLength = n,
    lineCount = lineCount,
    lineTops = lineTops,
    lineBottoms = lineBottoms,
    lineBaselines = lineBaselines,
    lineStarts = lineStarts,
    lineEnds = lineEnds,
    charDrawable = charDrawable,
    boxLeft = boxLeft,
    boxTop = boxTop,
    boxWidth = boxWidth,
    boxHeight = boxHeight,
    drawX = drawX,
    drawY = drawY,
    pivotX = pivotX,
    pivotY = pivotY,
    cueTypeCode = cueTypeCode,
    charLayouts = charLayouts,
    charStrings = charStrings,
  )
}

private fun findNearestTokenIndex(tokens: List<ScriptToken>, charOffset: Int): Int? {
  if (tokens.isEmpty()) return null
  val exact = tokens.firstOrNull { charOffset in it.startChar..it.endChar }
  if (exact != null) return exact.index
  return tokens.minByOrNull { kotlin.math.abs(it.startChar - charOffset) }?.index
}
