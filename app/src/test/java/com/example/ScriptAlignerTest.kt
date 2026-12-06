package com.example

import com.example.speech.CueMarkerType
import com.example.speech.ScriptAligner
import com.example.speech.ScriptTokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptAlignerTest {
  private val aligner = ScriptAligner()
  private val sampleScript =
    "Good morning everyone. [pause] Today I would like to talk about [loud] clean renewable energy for fifteen minutes."

  @Test
  fun `parses cue markers separately from spoken tokens`() {
    val parsed = ScriptTokenizer.parse(sampleScript)
    assertEquals(2, parsed.cueMarkers.size)
    assertEquals(CueMarkerType.PAUSE, parsed.cueMarkers[0].type)
    assertEquals(CueMarkerType.LOUD, parsed.cueMarkers[1].type)
    assertFalse(parsed.tokens.any { it.normalized == "pause" || it.normalized == "loud" })
  }

  @Test
  fun `immediate sync and character fraction on partial word`() {
    val tokens = ScriptTokenizer.tokenize(sampleScript)
    val result =
      aligner.align(
        tokens = tokens,
        anchorIndex = 0,
        recognizedText = "good morn",
        isFinal = false,
      )
    assertEquals(1, result.completedWordCount)
    assertEquals(1, result.activeWordIndex)
    assertTrue(result.activeWordCharFraction > 0.4f)
    assertTrue(result.didMatchInThisHypothesis)
  }

  @Test
  fun `skips up to 8 forgotten words across cue tags when 2 consecutive words confirm`() {
    val tokens = ScriptTokenizer.tokenize(sampleScript)
    val result =
      aligner.align(
        tokens = tokens,
        anchorIndex = 3,
        recognizedText = "clean renewable",
        isFinal = false,
      )
    assertEquals(12, result.completedWordCount)
    assertTrue(result.didMatchInThisHypothesis)
  }

  @Test
  fun `does not jump ahead on a single random matching word`() {
    val tokens = ScriptTokenizer.tokenize(sampleScript)
    val result =
      aligner.align(
        tokens = tokens,
        anchorIndex = 3,
        recognizedText = "wait hello teacher energy",
        isFinal = true,
      )
    assertEquals(3, result.completedWordCount)
    assertFalse(result.didMatchInThisHypothesis)
  }

  @Test
  fun `freezes immediately when non-English Cyrillic speech is heard`() {
    val tokens = ScriptTokenizer.tokenize(sampleScript)
    val result =
      aligner.align(
        tokens = tokens,
        anchorIndex = 2,
        recognizedText = "подождите я забыл что дальше",
        isFinal = false,
      )
    assertEquals(2, result.completedWordCount)
    assertTrue(result.isOffScriptFrozen)
    assertFalse(result.didMatchInThisHypothesis)
  }

  @Test
  fun `matches number normalization and AI phonetic aliases`() {
    val tokens = ScriptTokenizer.tokenize(sampleScript)
    val aliases = mapOf("renewable" to setOf("renuable"))
    val result =
      aligner.align(
        tokens = tokens,
        anchorIndex = 10,
        recognizedText = "clean renuable energy for 15 minutes",
        isFinal = true,
        phoneticAliases = aliases,
      )
    assertEquals(tokens.size, result.completedWordCount)
  }

  @Test
  fun `fast 2-char prefix matches expected active word without false skipping`() {
    val tokens = ScriptTokenizer.tokenize(sampleScript)
    val result =
      aligner.align(
        tokens = tokens,
        anchorIndex = 0,
        recognizedText = "good mo",
        isFinal = false,
      )
    assertEquals(1, result.completedWordCount)
    assertEquals(1, result.activeWordIndex)
    assertTrue(result.activeWordCharFraction > 0.2f)
    assertTrue(result.didMatchInThisHypothesis)
  }

  @Test
  fun `single stray letter does not overshoot next word while exact 1-letter word matches`() {
    val tokens = ScriptTokenizer.tokenize("I see morning light")
    val afterI = aligner.align(tokens, anchorIndex = 0, recognizedText = "I", isFinal = false)
    assertEquals(1, afterI.completedWordCount)

    val strayS = aligner.align(tokens, anchorIndex = 1, recognizedText = "s", isFinal = false)
    assertEquals(1, strayS.completedWordCount)
    assertEquals(0f, strayS.activeWordCharFraction, 0.001f)
  }

  @Test
  fun `handles ASR compound split contraction and single swallowed short word without stalling`() {
    val tokens = ScriptTokenizer.tokenize("We've talked to everyone today")
    val result =
      aligner.align(
        tokens = tokens,
        anchorIndex = 0,
        recognizedText = "we have talked every one today",
        isFinal = true,
      )
    assertEquals(tokens.size, result.completedWordCount)
    assertTrue(result.didMatchInThisHypothesis)
  }
}
