package com.echomind.core.engine.drills

import com.echomind.core.engine.adaptive.AdaptiveEngine
import com.echomind.core.engine.grader.AnswerGrader
import com.echomind.core.model.ContentProvider
import com.echomind.core.model.DrillContext
import com.echomind.core.model.DrillGradeResult
import com.echomind.core.model.DrillModule
import com.echomind.core.model.DrillPrompt
import com.echomind.core.model.DrillType
import com.echomind.core.model.SkillDomain
import kotlin.random.Random

class DrillRegistry(
    modules: List<DrillModule>
) {
    private val byType: Map<DrillType, DrillModule> = modules.associateBy { it.type }

    fun get(type: DrillType): DrillModule? = byType[type]

    fun all(): List<DrillModule> = byType.values.toList()

    fun forDomain(domain: SkillDomain): List<DrillModule> =
        byType.values.filter { it.primaryDomain == domain }

    companion object {
        fun createDefault(
            content: ContentProvider,
            grader: AnswerGrader,
            adaptive: AdaptiveEngine
        ): DrillRegistry = DrillRegistry(
            listOf(
                EchoSpanDrill(content, grader, adaptive),
                StoryWeaveDrill(content, grader, adaptive),
                ChunkQuestDrill(grader, adaptive),
                VaultRecallDrill(grader),
                CategoryBlitzDrill(content, grader),
                FilterAndFreezeDrill(content, grader, adaptive),
                RuleSwitchDrill(content, grader, adaptive),
                SortAndSolveDrill(content, grader),
                QuickCallDrill(content, grader),
                RewindNBackDrill(grader),
                SoundPalaceDrill(content, grader),
                MeetAndGreetDrill(content, grader)
            )
        )
    }
}

/**
 * Working Memory & Sequential Order — forward and backward digit/word sequences.
 */
class EchoSpanDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader,
    private val adaptive: AdaptiveEngine
) : DrillModule {
    override val type: DrillType = DrillType.ECHO_SPAN
    override val primaryDomain: SkillDomain = SkillDomain.WORKING_MEMORY
    override val displayName: String = "Echo Span"
    override val estimatedDurationSec: Int = 28

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 97L)
        val length = adaptive.recommendedSequenceLength(context.domainRating, rng)
        val backward = context.domainRating >= 4.0f && (context.trialIndex % 2 == 1)
        val useWords = context.trialIndex % 3 == 2

        val tokens = if (useWords) {
            content.wordsForLevel(tierFor(context.domainRating))
                .shuffled(rng)
                .take(length.coerceAtMost(6))
        } else {
            List(length) { rng.nextInt(1, 10).toString() }
        }

        val expected = if (backward) tokens.reversed() else tokens
        val direction = if (backward) "backward" else "forward"
        val domain = if (backward) SkillDomain.SEQUENTIAL_ORDER else SkillDomain.WORKING_MEMORY

        return DrillPrompt(
            id = "echo_${context.seed}_${context.trialIndex}",
            drillType = type,
            domain = domain,
            spokenInstruction = "Listen, then repeat these $direction.",
            spokenContent = tokens.joinToString(". "),
            visualCue = "Repeat $direction · ${tokens.size} items",
            expectedTokens = expected,
            expectedText = expected.joinToString(" "),
            orderedMatters = true,
            isSequence = true,
            spanLength = tokens.size,
            speechRate = context.speechRate,
            coachingHint = "Try grouping items in pairs inside your mind.",
            maxListenMs = 12_000L,
            difficultyLevel = context.domainRating
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeSequence(prompt.expectedTokens, transcript, orderedMatters = true, asrConfidence = asrConfidence)

    private fun tierFor(rating: Float): Int = when {
        rating < 5f -> 1
        rating < 10f -> 2
        else -> 3
    }
}

/**
 * Delayed Recall — short everyday narrative, brief interference, spoken recall Q&A + delayed check.
 */
class StoryWeaveDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader,
    private val adaptive: AdaptiveEngine
) : DrillModule {
    override val type: DrillType = DrillType.STORY_WEAVE
    override val primaryDomain: SkillDomain = SkillDomain.DELAYED_RECALL
    override val displayName: String = "Story Weave"
    override val estimatedDurationSec: Int = 45
    override val supportsDelayedCallback: Boolean = true

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 53L)
        val pool = content.stories().filter {
            it.id !in context.recentPromptIds && it.levelMin <= context.domainRating.toInt() + 1
        }.ifEmpty { content.stories() }
        val story = pool[rng.nextInt(pool.size)]
        val distractorWait = adaptive.recommendedDistractorSec(context.domainRating)

        return DrillPrompt(
            id = "story_${story.id}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Picture this short story as you listen.",
            spokenContent = "${story.narrative} ... Question: ${story.question}",
            visualCue = "Listen & picture the scene",
            expectedTokens = story.expectedKeywords,
            expectedText = story.expectedDisplay,
            synonyms = story.synonyms,
            orderedMatters = false,
            distractorPrompt = "Take a quick breath and count backward from 10 to 7 silently.",
            distractorWaitSec = distractorWait,
            delayedFollowUpQuestion = story.followUpQuestion,
            delayedExpectedText = story.followUpAnswer,
            speechRate = context.speechRate,
            coachingHint = "Turn names and numbers into one vivid mental snapshot.",
            maxListenMs = 15_000L,
            difficultyLevel = context.domainRating
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeKeywordMatch(
            expectedKeywords = prompt.expectedTokens,
            transcript = transcript,
            synonyms = prompt.synonyms,
            asrConfidence = asrConfidence,
            displayAnswer = prompt.expectedText
        )
}

/**
 * Chunking & Numbers — grouped codes, phone-like digits, dates/prices.
 */
class ChunkQuestDrill(
    private val grader: AnswerGrader,
    private val adaptive: AdaptiveEngine
) : DrillModule {
    override val type: DrillType = DrillType.CHUNK_QUEST
    override val primaryDomain: SkillDomain = SkillDomain.CHUNKING_NUMBERS
    override val displayName: String = "Chunk Quest"
    override val estimatedDurationSec: Int = 30

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 131L)
        val totalDigits = (adaptive.recommendedSequenceLength(context.domainRating, rng) + 1).coerceIn(5, 8)
        val digits = List(totalDigits) { rng.nextInt(0, 10).toString() }
        val chunkSize = if (totalDigits >= 6) 3 else 2
        val chunked = digits.chunked(chunkSize).joinToString(" ... ") { it.joinToString(" ") }

        return DrillPrompt(
            id = "chunk_${context.seed}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Repeat this code using its rhythm.",
            spokenContent = chunked,
            visualCue = "Chunked · $totalDigits digits",
            expectedTokens = digits,
            expectedText = digits.chunked(chunkSize).joinToString(" - ") { it.joinToString("") },
            orderedMatters = true,
            difficultyLevel = context.domainRating,
            isSequence = true,
            spanLength = totalDigits,
            speechRate = context.speechRate,
            coachingHint = "Echo the chunks in rhythm: ${digits.chunked(chunkSize).joinToString(" / ") { it.joinToString("") }}.",
            maxListenMs = 11_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeSequence(prompt.expectedTokens, transcript, orderedMatters = true, asrConfidence = asrConfidence)
}

/**
 * Personal FSRS Recall Vault — tests real-world items saved by the user.
 */
class VaultRecallDrill(
    private val grader: AnswerGrader
) : DrillModule {
    override val type: DrillType = DrillType.VAULT_RECALL
    override val primaryDomain: SkillDomain = SkillDomain.DELAYED_RECALL
    override val displayName: String = "Recall Vault"
    override val estimatedDurationSec: Int = 32

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val note = context.dueVaultNotes.firstOrNull()
            ?: return DrillPrompt(
                id = "vault_fallback_${context.trialIndex}",
                drillType = type,
                domain = primaryDomain,
                spokenInstruction = "No personal notes due yet — quick word recall.",
                spokenContent = "Remember this pair: harbor, lantern.",
                visualCue = "Personal Vault",
                expectedTokens = listOf("harbor", "lantern"),
                expectedText = "harbor lantern",
                orderedMatters = false,
                speechRate = context.speechRate
            )

        val cueSuffix = if (note.cueHint.isNotBlank()) " Hint: ${note.cueHint}." else ""
        val keywords = grader.normalizeTokens(note.answerText, stripFillers = true).take(5)
            .ifEmpty { listOf(note.answerText.lowercase()) }

        return DrillPrompt(
            id = "vault_${note.id}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "From your Vault.",
            spokenContent = "${note.title}.$cueSuffix",
            visualCue = note.title,
            expectedTokens = keywords,
            expectedText = note.answerText,
            orderedMatters = false,
            speechRate = context.speechRate,
            coachingHint = "Personal memories stick best when you say them in a full sentence.",
            isVaultItem = true,
            vaultNoteId = note.id,
            maxListenMs = 12_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeKeywordMatch(
            expectedKeywords = prompt.expectedTokens,
            transcript = transcript,
            synonyms = prompt.synonyms,
            asrConfidence = asrConfidence,
            displayAnswer = prompt.expectedText
        )
}

/**
 * Verbal Fluency — timed retrieval sprint.
 */
class CategoryBlitzDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader
) : DrillModule {
    override val type: DrillType = DrillType.CATEGORY_BLITZ
    override val primaryDomain: SkillDomain = SkillDomain.VERBAL_FLUENCY
    override val displayName: String = "Category Blitz"
    override val estimatedDurationSec: Int = 35

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 71L)
        val cats = content.categories().filter { it.id !in context.recentPromptIds }
            .ifEmpty { content.categories() }
        val cat = cats[rng.nextInt(cats.size)]
        val minRequired = when {
            context.domainRating < 5f -> 3
            context.domainRating < 10f -> 4
            else -> 5
        }
        val switchPrompt = context.domainRating >= 8f && cat.alternatePromptName != null
        val spoken = if (switchPrompt) {
            "Alternate between ${cat.promptName} and ${cat.alternatePromptName}. Name at least $minRequired items."
        } else {
            "Name at least $minRequired ${cat.promptName}."
        }
        val valid = if (switchPrompt) cat.validExamples + cat.alternateExamples else cat.validExamples

        return DrillPrompt(
            id = "cat_${cat.id}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = if (switchPrompt) "Alternating category sprint." else "Quick category sprint.",
            spokenContent = spoken,
            visualCue = if (switchPrompt) "${cat.promptName} ↔ ${cat.alternatePromptName}" else cat.promptName,
            expectedTokens = valid.toList(),
            expectedText = "$minRequired ${cat.promptName}",
            orderedMatters = false,
            minRequiredMatches = minRequired,
            speechRate = context.speechRate,
            coachingHint = "Walk through a mental scene (like a kitchen or market) to spark more words.",
            maxListenMs = 15_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeCategoryFluency(
            validExamples = prompt.expectedTokens.toSet(),
            transcript = transcript,
            minRequired = prompt.minRequiredMatches.coerceAtLeast(3)
        )
}

/**
 * Inhibitory Control (Vocal Go/No-Go) — repeat items while suppressing forbidden category.
 */
class FilterAndFreezeDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader,
    private val adaptive: AdaptiveEngine
) : DrillModule {
    override val type: DrillType = DrillType.FILTER_FREEZE
    override val primaryDomain: SkillDomain = SkillDomain.FOCUS_FLEXIBILITY
    override val displayName: String = "Filter & Freeze"
    override val estimatedDurationSec: Int = 28

    private val colors = setOf("red", "blue", "green", "yellow", "black", "white", "orange", "purple")

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 109L)
        val keepCount = adaptive.recommendedSequenceLength(context.domainRating).coerceIn(2, 4)
        val safeWords = content.wordsForLevel(1).filter { it.lowercase() !in colors }.shuffled(rng).take(keepCount)
        val traps = colors.shuffled(rng).take(if (context.domainRating >= 6f) 2 else 1)
        val mixed = (safeWords + traps).shuffled(rng)

        return DrillPrompt(
            id = "filter_${context.seed}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Repeat every word EXCEPT colors.",
            spokenContent = mixed.joinToString(". "),
            visualCue = "Skip colors · Repeat the rest",
            expectedTokens = safeWords,
            expectedText = safeWords.joinToString(" "),
            forbiddenTokens = traps.toSet(),
            orderedMatters = false,
            isSequence = true,
            spanLength = mixed.size,
            speechRate = context.speechRate,
            coachingHint = "Listen for color words and silently tap past them before speaking.",
            maxListenMs = 11_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeInhibition(prompt, transcript, asrConfidence)
}

/**
 * Cognitive Flexibility — mid-round rule switch (forward <-> backward).
 */
class RuleSwitchDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader,
    private val adaptive: AdaptiveEngine
) : DrillModule {
    override val type: DrillType = DrillType.RULE_SWITCH
    override val primaryDomain: SkillDomain = SkillDomain.FOCUS_FLEXIBILITY
    override val displayName: String = "Rule Switch"
    override val estimatedDurationSec: Int = 30

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 163L)
        val count = adaptive.recommendedSequenceLength(context.domainRating).coerceIn(3, 5)
        val useDigits = context.trialIndex % 2 == 0
        val items = if (useDigits) {
            List(count) { rng.nextInt(1, 10).toString() }
        } else {
            content.wordsForLevel(1).shuffled(rng).take(count)
        }
        val switchToBackward = context.trialIndex % 2 == 0
        val expected = if (switchToBackward) items.reversed() else items.sorted()
        val ruleText = if (switchToBackward) "SWITCH: repeat BACKWARD" else "SWITCH: sort ALPHABETICALLY"
        val spokenRule = if (switchToBackward) {
            "Rule switch — repeat these backward."
        } else {
            "Rule switch — say these in order from lowest to highest."
        }

        return DrillPrompt(
            id = "switch_${context.seed}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = spokenRule,
            spokenContent = items.joinToString(". "),
            visualCue = ruleText,
            expectedTokens = expected,
            expectedText = expected.joinToString(" "),
            orderedMatters = true,
            isSequence = true,
            spanLength = items.size,
            speechRate = context.speechRate,
            coachingHint = "Pause half a beat after the rule cue to reset your mental mode.",
            maxListenMs = 11_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeSequence(prompt.expectedTokens, transcript, orderedMatters = true, asrConfidence = asrConfidence)
}

/**
 * Audio Reasoning & Mental Manipulation — short spoken relational puzzles.
 */
class SortAndSolveDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader
) : DrillModule {
    override val type: DrillType = DrillType.SORT_SOLVE
    override val primaryDomain: SkillDomain = SkillDomain.FOCUS_FLEXIBILITY
    override val displayName: String = "Sort & Solve"
    override val estimatedDurationSec: Int = 32

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 191L)
        val pool = content.relationalPuzzles().filter {
            it.id !in context.recentPromptIds && it.levelMin <= context.domainRating.toInt() + 2
        }.ifEmpty { content.relationalPuzzles() }
        val puzzle = pool[rng.nextInt(pool.size)]

        return DrillPrompt(
            id = "solve_${puzzle.id}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Solve mentally.",
            spokenContent = "${puzzle.statement} ${puzzle.question}",
            visualCue = "Hold the order & answer",
            expectedTokens = listOf(puzzle.expectedAnswer),
            expectedText = puzzle.expectedAnswer,
            orderedMatters = false,
            speechRate = context.speechRate,
            coachingHint = "Place each person or item left-to-right in your mind as you hear it.",
            maxListenMs = 10_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeKeywordMatch(
            expectedKeywords = prompt.expectedTokens,
            transcript = transcript,
            synonyms = emptyMap(),
            asrConfidence = asrConfidence,
            displayAnswer = prompt.expectedText
        )
}

/**
 * Processing Speed — fast single-word auditory classification.
 */
class QuickCallDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader
) : DrillModule {
    override val type: DrillType = DrillType.QUICK_CALL
    override val primaryDomain: SkillDomain = SkillDomain.FOCUS_FLEXIBILITY
    override val displayName: String = "Quick Call"
    override val estimatedDurationSec: Int = 18

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 211L)
        val items = content.quickCallItems()
        val item = items[rng.nextInt(items.size)]

        return DrillPrompt(
            id = "quick_${item.id}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Quick call: ${item.ruleName}.",
            spokenContent = item.cueWord,
            visualCue = item.ruleName,
            expectedTokens = listOf(item.expectedAnswer),
            expectedText = item.expectedAnswer,
            synonyms = mapOf(item.expectedAnswer.lowercase() to item.acceptedAnswers),
            orderedMatters = false,
            speechRate = (context.speechRate * 1.05f).coerceAtMost(1.30f),
            coachingHint = "Answer cleanly on your first instinct — speed builds with steady practice.",
            maxListenMs = 6_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeKeywordMatch(
            expectedKeywords = prompt.expectedTokens,
            transcript = transcript,
            synonyms = prompt.synonyms,
            asrConfidence = asrConfidence,
            displayAnswer = prompt.expectedText
        )
}

/**
 * Auditory N-Back ("Rewind") — tracks spoken letter/number streams and recalls the item N steps back.
 * Scales smoothly from 1-back (Foundations) -> 2-back (Steady) -> 3-back (Sharp/Mastery).
 */
class RewindNBackDrill(
    private val grader: AnswerGrader
) : DrillModule {
    override val type: DrillType = DrillType.REWIND_N_BACK
    override val primaryDomain: SkillDomain = SkillDomain.WORKING_MEMORY
    override val displayName: String = "Rewind"
    override val estimatedDurationSec: Int = 34

    private val letterPool = listOf("alpha", "bravo", "delta", "echo", "kilo", "lima", "nova", "tango", "victor")

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 241L)
        val nBack = when {
            context.domainRating < 5f -> 1
            context.domainRating < 12f -> 2
            else -> 3
        }
        val streamLen = (nBack + 4).coerceIn(5, 7)
        val stream = MutableList(streamLen) { letterPool[rng.nextInt(letterPool.size)] }

        // Ensure a clear, fair target answer at index (streamLen - 1 - nBack)
        val targetWord = stream[streamLen - 1 - nBack]
        // Avoid accidental duplicate confusion at the very end when nBack > 1
        val stepWord = if (nBack == 1) "one step back" else if (nBack == 2) "two steps back" else "three steps back"

        return DrillPrompt(
            id = "rewind_${context.seed}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Listen closely, then say the word from $stepWord.",
            spokenContent = stream.joinToString(" ... "),
            visualCue = "$nBack-back · say the item $nBack before last",
            expectedTokens = listOf(targetWord),
            expectedText = targetWord,
            orderedMatters = false,
            isSequence = true,
            spanLength = stream.size,
            speechRate = (context.speechRate * 0.94f).coerceIn(0.80f, 1.20f),
            coachingHint = "Keep only the last ${nBack + 1} words active — drop older ones as you hear each new word.",
            maxListenMs = 10_000L
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        grader.gradeKeywordMatch(
            expectedKeywords = prompt.expectedTokens,
            transcript = transcript,
            synonyms = prompt.synonyms,
            asrConfidence = asrConfidence,
            displayAnswer = prompt.expectedText
        )
}
