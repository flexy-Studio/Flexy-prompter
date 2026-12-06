package com.example.speech

import kotlin.math.max
import kotlin.math.min

enum class CueMarkerType {
  PAUSE,
  LOUD,
  SLOW,
}

data class CueMarker(
  val type: CueMarkerType,
  val startChar: Int,
  val endChar: Int,
)

data class ScriptToken(
  val index: Int,
  val original: String,
  val normalized: String,
  val phonetic: String,
  val startChar: Int,
  val endChar: Int,
)

data class ParsedScript(
  val tokens: List<ScriptToken>,
  val cueMarkers: List<CueMarker>,
)

data class AlignmentProgress(
  val completedWordCount: Int,
  val activeWordIndex: Int,
  val activeWordCharFraction: Float, // 0f..1f within activeWordIndex
  val matchedCharEndOffset: Int, // exact char offset in raw script text
  val didMatchInThisHypothesis: Boolean = false,
  val isOffScriptFrozen: Boolean = false,
)

object ScriptTokenizer {
  private val cueRegex =
    Regex("\\[(pause|пауза|loud|громче|slow|медленнее|breath|вдох)\\]", RegexOption.IGNORE_CASE)
  private val tokenRegex = Regex("[A-Za-z0-9]+(?:['’][A-Za-z0-9]+)*")

  fun parse(text: String): ParsedScript {
    if (text.isEmpty()) return ParsedScript(emptyList(), emptyList())

    val cues =
      cueRegex.findAll(text).map { match ->
        val label = match.groupValues[1].lowercase()
        val type =
          when (label) {
            "loud", "громче" -> CueMarkerType.LOUD
            "slow", "медленнее" -> CueMarkerType.SLOW
            else -> CueMarkerType.PAUSE
          }
        CueMarker(
          type = type,
          startChar = match.range.first,
          endChar = match.range.last + 1,
        )
      }.toList()

    val tokens = mutableListOf<ScriptToken>()
    var idx = 0
    for (match in tokenRegex.findAll(text)) {
      val start = match.range.first
      val end = match.range.last + 1
      val insideCue = cues.any { start >= it.startChar && end <= it.endChar }
      if (insideCue) continue

      val raw = match.value
      val norm = normalizeWord(raw)
      tokens.add(
        ScriptToken(
          index = idx++,
          original = raw,
          normalized = norm,
          phonetic = englishPhoneticKey(norm),
          startChar = start,
          endChar = end,
        )
      )
    }

    return ParsedScript(tokens = tokens, cueMarkers = cues)
  }

  fun tokenize(text: String): List<ScriptToken> = parse(text).tokens

  fun normalizeWord(word: String): String {
    val cleaned =
      word
        .lowercase()
        .replace('’', '\'')
        .replace(Regex("[^a-z0-9']"), "")
        .trim('\'')
    return NUMBER_TO_WORD[cleaned] ?: cleaned
  }

  fun englishPhoneticKey(normalized: String): String {
    if (normalized.isEmpty()) return ""
    var s = normalized.replace("'", "")
    if (s.length <= 2) return s

    s =
      s.replace("tion", "shn")
        .replace("sion", "shn")
        .replace("ough", "o")
        .replace("igh", "i")
        .replace("ph", "f")
        .replace("sh", "S")
        .replace("ch", "C")
        .replace("th", "T")
        .replace("wh", "w")
        .replace("kn", "n")
        .replace("wr", "r")
        .replace("qu", "kw")
        .replace("ck", "k")
        .replace(Regex("c(?=[eiy])"), "s")
        .replace("c", "k")
        .replace("q", "k")
        .replace("x", "ks")
        .replace("z", "s")

    if (s.endsWith("e") && s.length > 3) {
      s = s.dropLast(1)
    }

    val sb = StringBuilder(s.length)
    var prevChar = '\u0000'
    for (i in s.indices) {
      val ch = s[i]
      if (ch == prevChar) continue
      val isVowel = ch in charArrayOf('a', 'e', 'i', 'o', 'u', 'y')
      if (i == 0 || !isVowel) {
        sb.append(ch)
      }
      prevChar = ch
    }
    return sb.toString()
  }

  private val NUMBER_TO_WORD =
    mapOf(
      "0" to "zero",
      "1" to "one",
      "2" to "two",
      "3" to "three",
      "4" to "four",
      "5" to "five",
      "6" to "six",
      "7" to "seven",
      "8" to "eight",
      "9" to "nine",
      "10" to "ten",
      "11" to "eleven",
      "12" to "twelve",
      "13" to "thirteen",
      "14" to "fourteen",
      "15" to "fifteen",
      "16" to "sixteen",
      "17" to "seventeen",
      "18" to "eighteen",
      "19" to "nineteen",
      "20" to "twenty",
      "30" to "thirty",
      "40" to "forty",
      "50" to "fifty",
      "60" to "sixty",
      "70" to "seventy",
      "80" to "eighty",
      "90" to "ninety",
      "100" to "hundred",
      "1000" to "thousand",
    )
}

/**
 * Forced alignment engine tailored for a 7th-grader speaking English in a noisy classroom:
 * - Ignores visual cue markers like [pause], [loud], [slow].
 * - Immediate sync on the expected next word (including partial character prefix).
 * - Can skip up to 8 forgotten words ONLY when confirmed by at least 2 consecutive script words.
 * - Freezes completely when off-script noise, random chatter, or non-English speech is heard.
 */
class ScriptAligner {
  companion object {
    const val MAX_SKIP_WORDS = 8
    private const val NEXT_WORD_THRESHOLD = 0.72f
    private const val SKIP_CONFIRM_THRESHOLD = 0.74f
  }

  private val nonLatinLetterRegex = Regex("[\\p{IsCyrillic}\\p{IsGreek}\\p{IsArabic}\\p{IsHan}]")
  private val spokenSplitRegex = Regex("[A-Za-z0-9'’]+")

  fun align(
    tokens: List<ScriptToken>,
    anchorIndex: Int,
    recognizedText: String,
    isFinal: Boolean,
    phoneticAliases: Map<String, Set<String>> = emptyMap(),
  ): AlignmentProgress {
    if (tokens.isEmpty()) {
      return AlignmentProgress(0, 0, 0f, 0)
    }
    val safeAnchor = anchorIndex.coerceIn(0, tokens.size)
    if (safeAnchor >= tokens.size) {
      return AlignmentProgress(
        completedWordCount = tokens.size,
        activeWordIndex = tokens.size,
        activeWordCharFraction = 0f,
        matchedCharEndOffset = tokens.last().endChar,
      )
    }

    if (nonLatinLetterRegex.containsMatchIn(recognizedText)) {
      return buildProgress(
        tokens = tokens,
        completedWordCount = safeAnchor,
        activeFraction = 0f,
        didMatch = false,
        isFrozen = true,
      )
    }

    val spokenWords = expandSpokenWords(recognizedText)
    if (spokenWords.isEmpty()) {
      return buildProgress(tokens, safeAnchor, activeFraction = 0f, didMatch = false, isFrozen = false)
    }

    var cursor = safeAnchor
    var lastMatchedFraction = 0f
    var activeIndex = safeAnchor
    var anyMatch = false
    var i = 0

    while (i < spokenWords.size && cursor < tokens.size) {
      val spoken = spokenWords[i]
      val isLastSpokenToken = i == spokenWords.lastIndex && !isFinal

      val (directScore, directFraction) =
        scoreWordMatch(spoken, tokens[cursor], allowPartialPrefix = isLastSpokenToken, phoneticAliases)
      if (directScore >= NEXT_WORD_THRESHOLD) {
        anyMatch = true
        if (isLastSpokenToken && directFraction < 0.99f) {
          activeIndex = cursor
          lastMatchedFraction = directFraction
        } else {
          cursor += 1
          activeIndex = cursor
          lastMatchedFraction = 0f
        }
        i++
        continue
      }

      // Handle contractions in script (e.g. "we've" -> spoken "we have" or partial "we")
      val targetContraction = CONTRACTION_EXPANSIONS[tokens[cursor].normalized]
      if (targetContraction != null && targetContraction.size == 2) {
        if (i + 1 < spokenWords.size && spoken == targetContraction[0] && spokenWords[i + 1] == targetContraction[1]) {
          anyMatch = true
          cursor += 1
          activeIndex = cursor
          lastMatchedFraction = 0f
          i += 2
          continue
        }
        if (isLastSpokenToken && spoken == targetContraction[0]) {
          anyMatch = true
          activeIndex = cursor
          lastMatchedFraction = 0.45f
          i++
          continue
        }
      }

      // Handle ASR splitting a compound script word (e.g. "every one" -> "everyone")
      if (i + 1 < spokenWords.size) {
        val joinedSpoken = spoken + spokenWords[i + 1]
        val (joinedScore, _) =
          scoreWordMatch(joinedSpoken, tokens[cursor], allowPartialPrefix = false, phoneticAliases)
        if (joinedScore >= 0.80f) {
          anyMatch = true
          cursor += 1
          activeIndex = cursor
          lastMatchedFraction = 0f
          i += 2
          continue
        }
      }

      // Handle ASR merging two adjacent script tokens (e.g. "wellbuilt" -> "well" + "built")
      if (cursor + 1 < tokens.size) {
        val mergedTarget = tokens[cursor].normalized + tokens[cursor + 1].normalized
        if (
          spoken == mergedTarget ||
            (mergedTarget.length >= 5 && levenshtein(spoken, mergedTarget, maxAllowed = 1) <= 1)
        ) {
          anyMatch = true
          cursor += 2
          activeIndex = cursor
          lastMatchedFraction = 0f
          i++
          continue
        }
      }

      // Handle 1 swallowed short filler/article/preposition (<= 3 chars, e.g. "a", "the", "to", "in")
      if (cursor + 1 < tokens.size && tokens[cursor].normalized.length <= 3) {
        val (nextScore, nextFraction) =
          scoreWordMatch(
            spoken,
            tokens[cursor + 1],
            allowPartialPrefix = isLastSpokenToken,
            phoneticAliases,
          )
        if (nextScore >= 0.85f) {
          anyMatch = true
          if (isLastSpokenToken && nextFraction < 0.99f) {
            cursor += 1
            activeIndex = cursor
            lastMatchedFraction = nextFraction
          } else {
            cursor += 2
            activeIndex = cursor
            lastMatchedFraction = 0f
          }
          i++
          continue
        }
        if (i + 1 < spokenWords.size) {
          val nextContraction = CONTRACTION_EXPANSIONS[tokens[cursor + 1].normalized]
          val isNextContraction =
            nextContraction != null &&
              nextContraction.size == 2 &&
              spoken == nextContraction[0] &&
              spokenWords[i + 1] == nextContraction[1]
          val joinedNextScore =
            if (isNextContraction) 1.0f
            else
              scoreWordMatch(
                  spoken + spokenWords[i + 1],
                  tokens[cursor + 1],
                  allowPartialPrefix = false,
                  phoneticAliases,
                )
                .first
          if (joinedNextScore >= 0.85f) {
            anyMatch = true
            cursor += 2
            activeIndex = cursor
            lastMatchedFraction = 0f
            i += 2
            continue
          }
        }
      }

      val maxCandidate = min(tokens.size - 1, cursor + MAX_SKIP_WORDS)
      var jumped = false
      if (i + 1 < spokenWords.size) {
        val nextSpoken = spokenWords[i + 1]
        val isNextLast = (i + 1) == spokenWords.lastIndex && !isFinal

        var bestSkipIdx = -1
        var bestCombinedScore = 0f
        var bestSecondFraction = 1f

        for (candIdx in (cursor + 1)..maxCandidate) {
          if (candIdx + 1 >= tokens.size) break
          val (firstScore, _) =
            scoreWordMatch(spoken, tokens[candIdx], allowPartialPrefix = false, phoneticAliases)
          if (firstScore < SKIP_CONFIRM_THRESHOLD) continue

          val (secondScore, secondFrac) =
            scoreWordMatch(
              nextSpoken,
              tokens[candIdx + 1],
              allowPartialPrefix = isNextLast,
              phoneticAliases,
            )
          if (secondScore < SKIP_CONFIRM_THRESHOLD) continue

          val combined = (firstScore + secondScore) / 2f - (candIdx - cursor) * 0.01f
          if (combined > bestCombinedScore) {
            bestCombinedScore = combined
            bestSkipIdx = candIdx
            bestSecondFraction = secondFrac
          }
        }

        if (bestSkipIdx != -1) {
          anyMatch = true
          if (isNextLast && bestSecondFraction < 0.99f) {
            cursor = bestSkipIdx + 1
            activeIndex = bestSkipIdx + 1
            lastMatchedFraction = bestSecondFraction
          } else {
            cursor = bestSkipIdx + 2
            activeIndex = cursor
            lastMatchedFraction = 0f
          }
          i += 2
          jumped = true
        }
      }

      if (!jumped) {
        i++
      }
    }

    val completedCount = cursor.coerceIn(safeAnchor, tokens.size)
    return buildProgress(
      tokens = tokens,
      completedWordCount = completedCount,
      activeWordIndex = activeIndex.coerceIn(0, tokens.size),
      activeFraction = lastMatchedFraction,
      didMatch = anyMatch,
      isFrozen = !anyMatch && spokenWords.size >= 2,
    )
  }

  private fun buildProgress(
    tokens: List<ScriptToken>,
    completedWordCount: Int,
    activeWordIndex: Int = completedWordCount,
    activeFraction: Float,
    didMatch: Boolean = false,
    isFrozen: Boolean = false,
  ): AlignmentProgress {
    val endOffset =
      when {
        activeWordIndex < tokens.size && activeFraction > 0f -> {
          val token = tokens[activeWordIndex]
          val chars =
            (token.original.length * activeFraction).toInt().coerceIn(1, token.original.length)
          token.startChar + chars
        }
        completedWordCount > 0 ->
          tokens[(completedWordCount - 1).coerceAtMost(tokens.lastIndex)].endChar
        else -> 0
      }
    return AlignmentProgress(
      completedWordCount = completedWordCount,
      activeWordIndex = activeWordIndex,
      activeWordCharFraction = activeFraction.coerceIn(0f, 1f),
      matchedCharEndOffset = endOffset,
      didMatchInThisHypothesis = didMatch,
      isOffScriptFrozen = isFrozen,
    )
  }

  private fun expandSpokenWords(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val raw =
      spokenSplitRegex
        .findAll(text)
        .map { ScriptTokenizer.normalizeWord(it.value) }
        .filter { it.isNotEmpty() }
        .toList()
    if (raw.isEmpty()) return emptyList()
    val expanded = ArrayList<String>(raw.size + 4)
    for (word in raw) {
      val pair = CONTRACTION_EXPANSIONS[word]
      if (pair != null) {
        expanded.addAll(pair)
      } else {
        expanded.add(word)
      }
    }
    return expanded
  }

  private fun scoreWordMatch(
    spoken: String,
    target: ScriptToken,
    allowPartialPrefix: Boolean,
    phoneticAliases: Map<String, Set<String>>,
  ): Pair<Float, Float> {
    val targetNorm = target.normalized
    if (spoken.isEmpty() || targetNorm.isEmpty()) return 0f to 0f

    if (spoken == targetNorm) return 1.0f to 1.0f

    val aliases = phoneticAliases[targetNorm]
    if (aliases != null && spoken in aliases) {
      return 0.94f to 1.0f
    }

    if (allowPartialPrefix && spoken.length >= 2 && targetNorm.startsWith(spoken)) {
      val frac = (spoken.length.toFloat() / targetNorm.length.toFloat()).coerceIn(0.22f, 0.95f)
      return 0.92f to frac
    }

    val maxLen = max(spoken.length, targetNorm.length)
    val editDist = levenshtein(spoken, targetNorm, maxAllowed = (maxLen / 2) + 1)
    val charSim = 1f - (editDist.toFloat() / maxLen.toFloat())

    val spokenPhon = ScriptTokenizer.englishPhoneticKey(spoken)
    val targetPhon = target.phonetic
    val phonSim =
      if (spokenPhon.isNotEmpty() && targetPhon.isNotEmpty()) {
        val pMax = max(spokenPhon.length, targetPhon.length)
        val pDist = levenshtein(spokenPhon, targetPhon, maxAllowed = (pMax / 2) + 1)
        1f - (pDist.toFloat() / pMax.toFloat())
      } else {
        0f
      }

    val blended =
      if (spokenPhon == targetPhon && spokenPhon.isNotEmpty() && spoken.length >= 3) {
        max(charSim, 0.86f)
      } else {
        (charSim * 0.55f) + (phonSim * 0.45f)
      }

    return blended to 1.0f
  }

  private fun levenshtein(a: String, b: String, maxAllowed: Int): Int {
    if (a == b) return 0
    if (kotlin.math.abs(a.length - b.length) > maxAllowed) return maxAllowed + 1
    val prev = IntArray(b.length + 1) { it }
    val curr = IntArray(b.length + 1)
    for (i in 1..a.length) {
      curr[0] = i
      var minInRow = curr[0]
      for (j in 1..b.length) {
        val cost = if (a[i - 1] == b[j - 1]) 0 else 1
        curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
        if (curr[j] < minInRow) minInRow = curr[j]
      }
      if (minInRow > maxAllowed) return maxAllowed + 1
      curr.copyInto(prev)
    }
    return prev[b.length]
  }

  private val CONTRACTION_EXPANSIONS =
    mapOf(
      "i'm" to listOf("i", "am"),
      "you're" to listOf("you", "are"),
      "we're" to listOf("we", "are"),
      "they're" to listOf("they", "are"),
      "he's" to listOf("he", "is"),
      "she's" to listOf("she", "is"),
      "it's" to listOf("it", "is"),
      "that's" to listOf("that", "is"),
      "what's" to listOf("what", "is"),
      "there's" to listOf("there", "is"),
      "who's" to listOf("who", "is"),
      "let's" to listOf("let", "us"),
      "don't" to listOf("do", "not"),
      "doesn't" to listOf("does", "not"),
      "didn't" to listOf("did", "not"),
      "can't" to listOf("can", "not"),
      "cannot" to listOf("can", "not"),
      "won't" to listOf("will", "not"),
      "isn't" to listOf("is", "not"),
      "aren't" to listOf("are", "not"),
      "wasn't" to listOf("was", "not"),
      "weren't" to listOf("were", "not"),
      "haven't" to listOf("have", "not"),
      "hasn't" to listOf("has", "not"),
      "couldn't" to listOf("could", "not"),
      "wouldn't" to listOf("would", "not"),
      "shouldn't" to listOf("should", "not"),
      "i've" to listOf("i", "have"),
      "you've" to listOf("you", "have"),
      "we've" to listOf("we", "have"),
      "they've" to listOf("they", "have"),
      "i'll" to listOf("i", "will"),
      "you'll" to listOf("you", "will"),
      "he'll" to listOf("he", "will"),
      "she'll" to listOf("she", "will"),
      "we'll" to listOf("we", "will"),
      "they'll" to listOf("they", "will"),
      "i'd" to listOf("i", "would"),
      "you'd" to listOf("you", "would"),
      "gonna" to listOf("going", "to"),
      "wanna" to listOf("want", "to"),
    )
}
