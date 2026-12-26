package com.echomind.core.engine.grader

import com.echomind.core.model.DrillGradeResult
import com.echomind.core.model.DrillPrompt
import com.echomind.core.model.ErrorType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 3-tier offline English voice grader:
 * 1. Normalization (strip filler words, map spoken number words <-> digits)
 * 2. Phonetic equivalence (accent-resilient consonant skeleton / Soundex-like code)
 * 3. Bounded Levenshtein fuzzy match + optional synonym map
 */
class AnswerGrader(
    private val minConfidenceForPenalty: Float = 0.40f
) {
    private val fillerWords = setOf(
        "um", "uh", "er", "ah", "like", "okay", "ok", "well", "hmm", "so",
        "the", "is", "was", "are", "it", "its", "my", "answer", "said", "please", "repeat"
    )

    private val wordToDigit = mapOf(
        "zero" to "0", "oh" to "0", "o" to "0",
        "one" to "1", "won" to "1",
        "two" to "2", "to" to "2", "too" to "2",
        "three" to "3", "tree" to "3",
        "four" to "4", "for" to "4", "fore" to "4",
        "five" to "5",
        "six" to "6",
        "seven" to "7",
        "eight" to "8", "ate" to "8",
        "nine" to "9", "niner" to "9",
        "ten" to "10", "eleven" to "11", "twelve" to "12",
        "thirteen" to "13", "fourteen" to "14", "fifteen" to "15",
        "sixteen" to "16", "seventeen" to "17", "eighteen" to "18", "nineteen" to "19",
        "twenty" to "20", "thirty" to "30", "forty" to "40", "fifty" to "50"
    )

    fun normalizeTokens(raw: String, stripFillers: Boolean = true, expandDigits: Boolean = false): List<String> {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        for (part in cleaned.split(Regex("\\s+"))) {
            if (part.isEmpty()) continue
            val mapped = wordToDigit[part] ?: part
            if (stripFillers && mapped in fillerWords) continue
            if (expandDigits && mapped.length > 1 && mapped.all { it.isDigit() }) {
                mapped.forEach { result.add(it.toString()) }
            } else {
                result.add(mapped)
            }
        }
        return result
    }

    fun tokensMatch(
        expected: String,
        actual: String,
        synonyms: Map<String, List<String>> = emptyMap()
    ): Boolean {
        val e = wordToDigit[expected.lowercase()] ?: expected.lowercase().trim()
        val a = wordToDigit[actual.lowercase()] ?: actual.lowercase().trim()
        if (e == a) return true

        // Check synonyms
        val synList = synonyms[e].orEmpty().map { it.lowercase() }
        if (a in synList) return true

        // Pure digits require exact match (after homophone normalization like "too" -> "2")
        if (e.all { it.isDigit() } || a.all { it.isDigit() }) {
            return e == a
        }

        // Phonetic match for words length >= 3
        if (e.length >= 3 && a.length >= 3 && phoneticCode(e) == phoneticCode(a)) {
            return true
        }

        // Bounded Levenshtein fuzzy match
        val maxDist = when {
            e.length <= 3 -> 0
            e.length <= 5 -> 1
            else -> 2
        }
        return levenshtein(e, a) <= maxDist
    }

    fun gradeSequence(
        expectedTokens: List<String>,
        transcript: String,
        orderedMatters: Boolean,
        asrConfidence: Float,
        synonyms: Map<String, List<String>> = emptyMap()
    ): DrillGradeResult {
        val allDigits = expectedTokens.isNotEmpty() && expectedTokens.all { tok ->
            tok.all { it.isDigit() }
        }
        val actual = normalizeTokens(
            raw = transcript,
            stripFillers = true,
            expandDigits = allDigits
        )

        if (actual.isEmpty()) {
            return DrillGradeResult(
                score = 0f,
                isCorrect = false,
                errorType = ErrorType.OMISSION,
                feedbackText = "No answer heard. The sequence was ${expectedTokens.joinToString(" ")}.",
                itemScores = List(expectedTokens.size) { 0f },
                lowConfidenceProtected = asrConfidence in 0.01f..minConfidenceForPenalty
            )
        }

        val itemScores = MutableList(expectedTokens.size) { 0f }
        var matchedExactPos = 0
        val unmatchedActual = actual.toMutableList()
        var foundOutOfOrder = 0
        val matchedExpectedIndices = mutableSetOf<Int>()

        if (orderedMatters) {
            // Check exact index match first
            for (i in expectedTokens.indices) {
                if (i < actual.size && tokensMatch(expectedTokens[i], actual[i], synonyms)) {
                    itemScores[i] = 1f
                    matchedExactPos++
                    matchedExpectedIndices.add(i)
                }
            }
            // Credit partial out-of-order matches for transposition detection
            val remainingExpected = expectedTokens.indices.filter { it !in matchedExpectedIndices }
            for (i in remainingExpected) {
                val matchIdx = unmatchedActual.indexOfFirst { tok ->
                    tokensMatch(expectedTokens[i], tok, synonyms)
                }
                if (matchIdx != -1) {
                    itemScores[i] = 0.5f
                    foundOutOfOrder++
                    unmatchedActual.removeAt(matchIdx)
                }
            }
        } else {
            for (i in expectedTokens.indices) {
                val matchIdx = unmatchedActual.indexOfFirst { tok ->
                    tokensMatch(expectedTokens[i], tok, synonyms)
                }
                if (matchIdx != -1) {
                    itemScores[i] = 1f
                    matchedExactPos++
                    unmatchedActual.removeAt(matchIdx)
                }
            }
        }

        val rawScore = if (expectedTokens.isEmpty()) 0f else itemScores.sum() / expectedTokens.size
        val score = rawScore.coerceIn(0f, 1f)
        val isCorrect = score >= 0.85f
        val errorType = when {
            isCorrect -> ErrorType.NONE
            asrConfidence in 0.01f..minConfidenceForPenalty && score < 0.6f -> ErrorType.ASR_UNCERTAIN
            foundOutOfOrder > 0 && matchedExactPos + foundOutOfOrder >= expectedTokens.size - 1 -> ErrorType.TRANSPOSITION
            actual.size < expectedTokens.size -> ErrorType.OMISSION
            actual.size > expectedTokens.size -> ErrorType.INTRUSION
            else -> ErrorType.INTRUSION
        }

        val feedback = when {
            score >= 0.99f -> "Spot on."
            isCorrect -> "Close enough — great recall."
            errorType == ErrorType.TRANSPOSITION -> "Right items, slightly out of order. It was ${expectedTokens.joinToString(" ")}."
            else -> "Good try. The answer was ${expectedTokens.joinToString(" ")}."
        }

        return DrillGradeResult(
            score = score,
            isCorrect = isCorrect,
            errorType = errorType,
            feedbackText = feedback,
            itemScores = itemScores,
            lowConfidenceProtected = errorType == ErrorType.ASR_UNCERTAIN
        )
    }

    fun gradeKeywordMatch(
        expectedKeywords: List<String>,
        transcript: String,
        synonyms: Map<String, List<String>>,
        asrConfidence: Float,
        displayAnswer: String
    ): DrillGradeResult {
        val actual = normalizeTokens(transcript, stripFillers = true)
        if (actual.isEmpty()) {
            return DrillGradeResult(
                score = 0f,
                isCorrect = false,
                errorType = ErrorType.OMISSION,
                feedbackText = "Missed that one. Key answer: $displayAnswer.",
                lowConfidenceProtected = asrConfidence in 0.01f..minConfidenceForPenalty
            )
        }

        var hits = 0
        for (kw in expectedKeywords) {
            val kwParts = normalizeTokens(kw, stripFillers = false)
            val matched = if (kwParts.size == 1) {
                actual.any { tokensMatch(kwParts[0], it, synonyms) }
            } else {
                kwParts.all { part -> actual.any { tokensMatch(part, it, synonyms) } }
            }
            if (matched) hits++
        }

        val score = if (expectedKeywords.isEmpty()) 0f else hits.toFloat() / expectedKeywords.size
        val isCorrect = score >= 0.66f
        val errorType = when {
            isCorrect -> ErrorType.NONE
            asrConfidence in 0.01f..minConfidenceForPenalty -> ErrorType.ASR_UNCERTAIN
            else -> ErrorType.OMISSION
        }
        return DrillGradeResult(
            score = score,
            isCorrect = isCorrect,
            errorType = errorType,
            feedbackText = if (isCorrect) "Nice recall." else "Key detail: $displayAnswer.",
            lowConfidenceProtected = errorType == ErrorType.ASR_UNCERTAIN
        )
    }

    fun gradeInhibition(
        prompt: DrillPrompt,
        transcript: String,
        asrConfidence: Float
    ): DrillGradeResult {
        val actual = normalizeTokens(transcript, stripFillers = true)
        val violated = actual.any { tok ->
            prompt.forbiddenTokens.any { bad -> tokensMatch(bad, tok, prompt.synonyms) }
        }
        if (violated) {
            return DrillGradeResult(
                score = 0f,
                isCorrect = false,
                errorType = ErrorType.INHIBITION_MISS,
                feedbackText = "Caught a forbidden word. Next time hold it back — answer was ${prompt.expectedText}.",
                itemScores = listOf(0f)
            )
        }
        return gradeSequence(
            expectedTokens = prompt.expectedTokens,
            transcript = transcript,
            orderedMatters = prompt.orderedMatters,
            asrConfidence = asrConfidence,
            synonyms = prompt.synonyms
        )
    }

    fun gradeCategoryFluency(
        validExamples: Set<String>,
        transcript: String,
        minRequired: Int
    ): DrillGradeResult {
        val tokens = normalizeTokens(transcript, stripFillers = true).distinct()
        val matched = tokens.count { tok ->
            validExamples.any { valid -> tokensMatch(valid, tok) }
        }
        val effectiveCount = max(matched, (tokens.size * 0.6f).toInt().coerceAtMost(minRequired))
        val target = max(1, minRequired)
        val score = (effectiveCount.toFloat() / target).coerceIn(0f, 1f)
        val isCorrect = score >= 0.70f
        return DrillGradeResult(
            score = score,
            isCorrect = isCorrect,
            errorType = if (isCorrect) ErrorType.NONE else ErrorType.OMISSION,
            feedbackText = if (isCorrect) "Strong flow — $effectiveCount items recalled." else "You got $effectiveCount — aim for $target next time."
        )
    }

    fun parseConfidenceClaim(transcript: String): Boolean? {
        val tokens = normalizeTokens(transcript, stripFillers = false)
        return when {
            tokens.any { it in setOf("sure", "certain", "confident", "definitely", "yes", "positive") } -> true
            tokens.any { it in setOf("guess", "guessing", "unsure", "maybe", "not", "no") } -> false
            else -> null
        }
    }

    /**
     * Compact Soundex-inspired phonetic code to tolerate regional accents and homophones.
     */
    fun phoneticCode(word: String): String {
        val lower = word.lowercase().filter { it.isLetter() }
        if (lower.isEmpty()) return ""
        val first = lower[0]
        val mapped = StringBuilder().append(first)
        var prev = codeChar(first)
        for (i in 1 until lower.length) {
            val c = codeChar(lower[i])
            if (c != '0' && c != prev) {
                mapped.append(c)
            }
            if (c != '0') prev = c
            if (mapped.length == 4) break
        }
        while (mapped.length < 4) mapped.append('0')
        return mapped.toString()
    }

    private fun codeChar(c: Char): Char = when (c) {
        'b', 'f', 'p', 'v' -> '1'
        'c', 'g', 'j', 'k', 'q', 's', 'x', 'z' -> '2'
        'd', 't' -> '3'
        'l' -> '4'
        'm', 'n' -> '5'
        'r' -> '6'
        else -> '0'
    }

    fun levenshtein(a: String, b: String): Int {
        if (abs(a.length - b.length) > 3) return abs(a.length - b.length)
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, curr.size)
        }
        return prev[b.length]
    }
}
