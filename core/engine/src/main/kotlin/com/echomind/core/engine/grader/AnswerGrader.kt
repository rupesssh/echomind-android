package com.echomind.core.engine.grader

import com.echomind.core.model.DrillGradeResult
import com.echomind.core.model.DrillPrompt
import com.echomind.core.model.ErrorType
import com.echomind.core.model.SemanticMatcher
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Lightweight offline deterministic SemanticMatcher (0 MB).
 * Handles morphological stems, common English synonyms, and partial phrase overlap.
 */
class RuleBasedSemanticMatcher : SemanticMatcher {
    private val builtInSynonyms: Map<String, Set<String>> = mapOf(
        "red" to setOf("crimson", "scarlet", "ruby", "maroon"),
        "blue" to setOf("navy", "azure", "indigo"),
        "green" to setOf("emerald", "olive", "lime"),
        "big" to setOf("large", "huge", "giant", "tall"),
        "small" to setOf("little", "tiny", "short", "petite"),
        "coat" to setOf("jacket", "overcoat", "sweater"),
        "bag" to setOf("pack", "backpack", "purse", "satchel", "tote"),
        "car" to setOf("auto", "vehicle", "sedan", "cab", "taxi"),
        "bike" to setOf("bicycle", "cycle"),
        "house" to setOf("home", "cabin", "cottage", "apartment", "flat"),
        "shop" to setOf("store", "market", "bakery", "cafe"),
        "dog" to setOf("puppy", "hound", "pet"),
        "cat" to setOf("kitten", "feline"),
        "left" to setOf("forgot", "dropped", "misplaced", "put", "placed"),
        "bought" to setOf("purchased", "picked", "got", "grabbed"),
        "doctor" to setOf("physician", "medic", "surgeon", "clinic"),
        "teacher" to setOf("professor", "tutor", "instructor"),
        "artist" to setOf("painter", "sculptor", "designer"),
        "cook" to setOf("chef", "baker"),
        "train" to setOf("metro", "subway", "rail"),
        "trip" to setOf("journey", "travel", "visit", "vacation")
    )

    override fun similarity(expectedPhrase: String, actualTranscript: String): Float {
        val eWords = expectedPhrase.lowercase().replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+")).filter { it.isNotBlank() }
        val aWords = actualTranscript.lowercase().replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+")).filter { it.isNotBlank() }
        if (eWords.isEmpty() || aWords.isEmpty()) return 0f
        var matched = 0f
        for (ew in eWords) {
            val eStem = stem(ew)
            val best = if (aWords.any { aw ->
                    val aStem = stem(aw)
                    aw == ew || aStem == eStem ||
                        (builtInSynonyms[eStem]?.contains(aStem) == true) ||
                        (builtInSynonyms[ew]?.contains(aw) == true) ||
                        (builtInSynonyms[aStem]?.contains(eStem) == true) ||
                        (builtInSynonyms[aw]?.contains(ew) == true)
                }
            ) 1f else 0f
            matched += best
        }
        return (matched / eWords.size).coerceIn(0f, 1f)
    }

    fun stem(word: String): String {
        val w = word.lowercase().trim()
        if (w.length <= 3) return w
        return when {
            w.endsWith("ies") && w.length > 4 -> w.dropLast(3) + "y"
            w.endsWith("ing") && w.length > 5 -> w.dropLast(3)
            w.endsWith("ed") && w.length > 4 -> w.dropLast(2)
            w.endsWith("es") && w.length > 4 -> w.dropLast(2)
            w.endsWith("s") && !w.endsWith("ss") && w.length > 3 -> w.dropLast(1)
            else -> w
        }
    }
}

/**
 * 3-tier offline English voice grader:
 * 1. Context-aware normalization (digit homophones ONLY on numeric drills)
 * 2. Phonetic equivalence + morphological stemming + semantic hook
 * 3. Bounded Levenshtein fuzzy match + partial multi-word credit
 */
class AnswerGrader(
    private val minConfidenceForPenalty: Float = 0.40f,
    private val semanticMatcher: SemanticMatcher = RuleBasedSemanticMatcher()
) {
    private val stemHelper = RuleBasedSemanticMatcher()

    private val fillerWords = setOf(
        "um", "uh", "er", "ah", "like", "okay", "ok", "well", "hmm", "so",
        "the", "is", "was", "are", "it", "its", "my", "answer", "said", "please", "repeat"
    )

    // Safe number words used in any context
    private val strictWordToDigit = mapOf(
        "zero" to "0", "one" to "1", "two" to "2", "three" to "3",
        "four" to "4", "five" to "5", "six" to "6", "seven" to "7",
        "eight" to "8", "nine" to "9",
        "ten" to "10", "eleven" to "11", "twelve" to "12",
        "thirteen" to "13", "fourteen" to "14", "fifteen" to "15",
        "sixteen" to "16", "seventeen" to "17", "eighteen" to "18", "nineteen" to "19",
        "twenty" to "20", "thirty" to "30", "forty" to "40", "fifty" to "50"
    )

    // Homophones only enabled when expecting pure digits ("for" -> "4", "to" -> "2", etc.)
    private val digitHomophones = mapOf(
        "oh" to "0", "o" to "0",
        "won" to "1",
        "to" to "2", "too" to "2",
        "tree" to "3",
        "for" to "4", "fore" to "4",
        "ate" to "8",
        "niner" to "9"
    )

    fun normalizeTokens(
        raw: String,
        stripFillers: Boolean = true,
        expandDigits: Boolean = false,
        allowDigitHomophones: Boolean = expandDigits
    ): List<String> {
        val cleaned = raw.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()
        if (cleaned.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        for (part in cleaned.split(Regex("\\s+"))) {
            if (part.isEmpty()) continue
            val mapped = strictWordToDigit[part]
                ?: (if (allowDigitHomophones) digitHomophones[part] else null)
                ?: part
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
        synonyms: Map<String, List<String>> = emptyMap(),
        allowDigitHomophones: Boolean = false
    ): Boolean {
        val eRaw = expected.lowercase().trim()
        val aRaw = actual.lowercase().trim()
        val e = strictWordToDigit[eRaw] ?: (if (allowDigitHomophones) digitHomophones[eRaw] else null) ?: eRaw
        val a = strictWordToDigit[aRaw] ?: (if (allowDigitHomophones) digitHomophones[aRaw] else null) ?: aRaw
        if (e == a) return true

        // Explicit synonym map
        val synList = synonyms[e].orEmpty().map { it.lowercase() }
        if (a in synList || stemHelper.stem(a) in synList.map { stemHelper.stem(it) }) return true

        // Pure digits require exact match (after homophone normalization if enabled)
        if (e.all { it.isDigit() } || a.all { it.isDigit() }) {
            return e == a
        }

        // Morphological stem match (plurals / verb tenses)
        if (e.length >= 4 && a.length >= 4 && stemHelper.stem(e) == stemHelper.stem(a)) {
            return true
        }

        // Built-in lightweight semantic synonym match
        if (semanticMatcher.similarity(e, a) >= 0.9f) {
            return true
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
            expandDigits = allDigits,
            allowDigitHomophones = allDigits
        )

        if (actual.isEmpty()) {
            val protected = isUncertainAsr(asrConfidence, truncated = asrConfidence <= 0f)
            return DrillGradeResult(
                score = 0f,
                isCorrect = false,
                errorType = if (protected) ErrorType.ASR_UNCERTAIN else ErrorType.OMISSION,
                feedbackText = if (protected) {
                    "No clear answer heard — not counted against your progress."
                } else {
                    "No answer heard. The sequence was ${expectedTokens.joinToString(" ")}."
                },
                itemScores = List(expectedTokens.size) { 0f },
                lowConfidenceProtected = protected
            )
        }

        val itemScores = MutableList(expectedTokens.size) { 0f }
        var matchedExactPos = 0
        var foundOutOfOrder = 0
        val matchedExpectedIndices = mutableSetOf<Int>()
        val usedActualIndices = mutableSetOf<Int>()

        if (orderedMatters) {
            // Pass 1: exact index matches (mark BOTH expected and actual indices as consumed!)
            for (i in expectedTokens.indices) {
                if (i < actual.size && tokensMatch(expectedTokens[i], actual[i], synonyms, allDigits)) {
                    itemScores[i] = 1f
                    matchedExactPos++
                    matchedExpectedIndices.add(i)
                    usedActualIndices.add(i)
                }
            }
            // Pass 2: partial out-of-order matches strictly from UNUSED actual tokens (fixes double-counting!)
            for (i in expectedTokens.indices) {
                if (i in matchedExpectedIndices) continue
                val matchIdx = actual.indices.firstOrNull { aIdx ->
                    aIdx !in usedActualIndices && tokensMatch(expectedTokens[i], actual[aIdx], synonyms, allDigits)
                }
                if (matchIdx != null) {
                    itemScores[i] = 0.5f
                    foundOutOfOrder++
                    usedActualIndices.add(matchIdx)
                }
            }
        } else {
            for (i in expectedTokens.indices) {
                val matchIdx = actual.indices.firstOrNull { aIdx ->
                    aIdx !in usedActualIndices && tokensMatch(expectedTokens[i], actual[aIdx], synonyms, allDigits)
                }
                if (matchIdx != null) {
                    itemScores[i] = 1f
                    matchedExactPos++
                    usedActualIndices.add(matchIdx)
                }
            }
        }

        val rawScore = if (expectedTokens.isEmpty()) 0f else itemScores.sum() / expectedTokens.size
        val score = rawScore.coerceIn(0f, 1f)
        val isCorrect = score >= 0.85f
        val likelyTruncated = expectedTokens.size >= 3 && actual.size <= 1 && asrConfidence <= 0f
        val errorType = when {
            isCorrect -> ErrorType.NONE
            isUncertainAsr(asrConfidence, likelyTruncated) && score < 0.6f -> ErrorType.ASR_UNCERTAIN
            foundOutOfOrder > 0 && matchedExactPos + foundOutOfOrder >= expectedTokens.size - 1 -> ErrorType.TRANSPOSITION
            actual.size < expectedTokens.size -> ErrorType.OMISSION
            actual.size > expectedTokens.size -> ErrorType.INTRUSION
            else -> ErrorType.INTRUSION
        }

        val feedback = when {
            score >= 0.99f -> "Spot on."
            isCorrect -> "Close enough — great recall."
            errorType == ErrorType.TRANSPOSITION -> "Right items, slightly out of order. It was ${expectedTokens.joinToString(" ")}."
            errorType == ErrorType.ASR_UNCERTAIN -> "Audio was unclear — not counted against your progress."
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
        val actual = normalizeTokens(
            raw = transcript,
            stripFillers = true,
            expandDigits = false,
            allowDigitHomophones = false
        )
        if (actual.isEmpty()) {
            val protected = isUncertainAsr(asrConfidence, truncated = asrConfidence <= 0f)
            return DrillGradeResult(
                score = 0f,
                isCorrect = false,
                errorType = if (protected) ErrorType.ASR_UNCERTAIN else ErrorType.OMISSION,
                feedbackText = if (protected) {
                    "Mic didn't catch a clear answer — not counted against your progress."
                } else {
                    "Missed that one. Key answer: $displayAnswer."
                },
                lowConfidenceProtected = protected
            )
        }

        val actualJoined = actual.joinToString(" ")
        var credit = 0f
        for (kw in expectedKeywords) {
            // Preserve short non-filler tokens; drop pure articles so "the red coat" matches "red coat"
            val kwParts = normalizeTokens(kw, stripFillers = false, expandDigits = false, allowDigitHomophones = false)
                .filter { it !in setOf("the", "a", "an", "to", "of", "in", "on", "at", "was", "is") }
                .ifEmpty { normalizeTokens(kw, stripFillers = false, expandDigits = false, allowDigitHomophones = false) }

            val partHits = kwParts.count { part ->
                actual.any { tok -> tokensMatch(part, tok, synonyms, allowDigitHomophones = false) }
            }
            val tokenRatio = if (kwParts.isEmpty()) 0f else partHits.toFloat() / kwParts.size
            val semanticRatio = semanticMatcher.similarity(kwParts.joinToString(" "), actualJoined)
            val best = max(tokenRatio, semanticRatio).coerceIn(0f, 1f)
            // Full credit at >=0.99, generous partial credit for multi-word paraphrases
            credit += when {
                best >= 0.99f -> 1f
                best >= 0.5f -> best
                else -> 0f
            }
        }

        val score = if (expectedKeywords.isEmpty()) 0f else (credit / expectedKeywords.size).coerceIn(0f, 1f)
        val isCorrect = score >= 0.65f
        val likelyTruncated = expectedKeywords.size >= 2 && actual.size <= 1 && asrConfidence <= 0f && score < 0.4f
        val errorType = when {
            isCorrect -> ErrorType.NONE
            isUncertainAsr(asrConfidence, likelyTruncated) -> ErrorType.ASR_UNCERTAIN
            else -> ErrorType.OMISSION
        }
        return DrillGradeResult(
            score = score,
            isCorrect = isCorrect,
            errorType = errorType,
            feedbackText = when {
                isCorrect -> "Nice recall."
                errorType == ErrorType.ASR_UNCERTAIN -> "Mic seemed to cut off — not counted against your progress."
                score >= 0.35f -> "Partially right. Key detail: $displayAnswer."
                else -> "Key detail: $displayAnswer."
            },
            lowConfidenceProtected = errorType == ErrorType.ASR_UNCERTAIN
        )
    }

    private fun isUncertainAsr(confidence: Float, truncated: Boolean): Boolean =
        (confidence in 0.01f..minConfidenceForPenalty) || truncated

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
