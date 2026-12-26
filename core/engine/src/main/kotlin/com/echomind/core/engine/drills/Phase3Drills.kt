package com.echomind.core.engine.drills

import com.echomind.core.engine.grader.AnswerGrader
import com.echomind.core.model.ContentProvider
import com.echomind.core.model.DrillContext
import com.echomind.core.model.DrillGradeResult
import com.echomind.core.model.DrillModule
import com.echomind.core.model.DrillPrompt
import com.echomind.core.model.DrillType
import com.echomind.core.model.SkillDomain
import kotlin.random.Random

/**
 * Method of Loci ("Sound Palace") — places spoken items along stereo-positioned room anchors.
 * Scales from forward/reverse order to random-jump anchor recall at higher levels.
 */
class SoundPalaceDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader
) : DrillModule {
    override val type: DrillType = DrillType.SOUND_PALACE
    override val primaryDomain: SkillDomain = SkillDomain.SEQUENTIAL_ORDER
    override val displayName: String = "Sound Palace"
    override val estimatedDurationSec: Int = 42

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 271L)
        val anchorCount = when {
            context.domainRating < 5f -> 3
            context.domainRating < 10f -> 4
            else -> 5
        }
        val anchors = content.palaceAnchors().take(anchorCount)
        val items = content.wordsForLevel(1).shuffled(rng).take(anchors.size)

        val placements = anchors.zip(items).joinToString(". ") { (anchor, item) ->
            "On the ${anchor.name}, place $item"
        }

        val mode = context.trialIndex % 3
        val (question, visualCue, expectedTokens, expectedText, ordered) = when (mode) {
            0 -> {
                val targetIdx = rng.nextInt(anchors.size)
                val anchor = anchors[targetIdx]
                val item = items[targetIdx]
                PalaceQuestion(
                    question = "What did you place on the ${anchor.name}?",
                    visualCue = "Spatial recall · ${anchor.name}",
                    expectedTokens = listOf(item),
                    expectedText = item,
                    ordered = false
                )
            }
            1 -> PalaceQuestion(
                question = "Walk backward from the ${anchors.last().name} and name every item.",
                visualCue = "Reverse walk · ${items.size} anchors",
                expectedTokens = items.reversed(),
                expectedText = items.reversed().joinToString(" "),
                ordered = true
            )
            else -> PalaceQuestion(
                question = "Walk forward from the ${anchors.first().name} and name every item.",
                visualCue = "Forward walk · ${items.size} anchors",
                expectedTokens = items,
                expectedText = items.joinToString(" "),
                ordered = true
            )
        }

        return DrillPrompt(
            id = "palace_${context.seed}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Picture your room left to right as you listen.",
            spokenContent = "$placements. ... $question",
            visualCue = visualCue,
            expectedTokens = expectedTokens,
            expectedText = expectedText,
            orderedMatters = ordered,
            isSequence = ordered,
            spanLength = items.size,
            speechRate = (context.speechRate * 0.94f).coerceIn(0.80f, 1.20f),
            coachingHint = "Imagine each item oversized or brightly lit on that exact spot in the room.",
            maxListenMs = 12_000L,
            spatialCues = anchors
        )
    }

    override fun grade(prompt: DrillPrompt, transcript: String, asrConfidence: Float): DrillGradeResult =
        if (prompt.orderedMatters) {
            grader.gradeSequence(prompt.expectedTokens, transcript, orderedMatters = true, asrConfidence = asrConfidence)
        } else {
            grader.gradeKeywordMatch(
                expectedKeywords = prompt.expectedTokens,
                transcript = transcript,
                synonyms = prompt.synonyms,
                asrConfidence = asrConfidence,
                displayAnswer = prompt.expectedText
            )
        }

    private data class PalaceQuestion(
        val question: String,
        val visualCue: String,
        val expectedTokens: List<String>,
        val expectedText: String,
        val ordered: Boolean
    )
}

/**
 * Name & Association Memory ("Meet & Greet") — realistic spoken character introductions
 * testing name, profession, city, and hobby associations plus delayed follow-ups.
 */
class MeetAndGreetDrill(
    private val content: ContentProvider,
    private val grader: AnswerGrader
) : DrillModule {
    override val type: DrillType = DrillType.MEET_AND_GREET
    override val primaryDomain: SkillDomain = SkillDomain.DELAYED_RECALL
    override val displayName: String = "Meet & Greet"
    override val estimatedDurationSec: Int = 38
    override val supportsDelayedCallback: Boolean = true

    override fun generatePrompt(context: DrillContext): DrillPrompt {
        val rng = Random(context.seed + context.trialIndex * 293L)
        val pool = content.characterProfiles().filter { it.id !in context.recentPromptIds }
            .ifEmpty { content.characterProfiles() }
        val person = pool[rng.nextInt(pool.size)]

        val intro = "Hi, I'm ${person.name}, a ${person.job} from ${person.city} who loves ${person.hobby}."
        val askVariant = context.trialIndex % 3
        val (question, expected, cue, followQ, followA) = when (askVariant) {
            0 -> GreetQuery(
                question = "What is the ${person.job}'s name and city?",
                expected = listOf(person.name, person.city),
                cue = "Remember name & city",
                followQ = "What hobby did ${person.name} mention?",
                followA = person.hobby
            )
            1 -> GreetQuery(
                question = "What does ${person.name} do for work?",
                expected = listOf(person.job),
                cue = "Remember profession",
                followQ = "Which city is ${person.name} from?",
                followA = person.city
            )
            else -> GreetQuery(
                question = "What is the name of the person who enjoys ${person.hobby}?",
                expected = listOf(person.name),
                cue = "Remember name from hobby",
                followQ = "What is ${person.name}'s job?",
                followA = person.job
            )
        }

        return DrillPrompt(
            id = "greet_${person.id}_${context.trialIndex}",
            drillType = type,
            domain = primaryDomain,
            spokenInstruction = "Meet someone new and link their details.",
            spokenContent = "$intro ... $question",
            visualCue = cue,
            expectedTokens = expected.map { it.lowercase() },
            expectedText = expected.joinToString(", "),
            orderedMatters = false,
            distractorPrompt = "Picture ${person.name}'s face beside something representing ${person.job}.",
            distractorWaitSec = 4,
            delayedFollowUpQuestion = followQ,
            delayedExpectedText = followA,
            speechRate = context.speechRate,
            coachingHint = "Connect the person's name to their job or hobby in one quick visual image.",
            maxListenMs = 11_000L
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

    private data class GreetQuery(
        val question: String,
        val expected: List<String>,
        val cue: String,
        val followQ: String,
        val followA: String
    )
}
