package com.echomind.core.engine.planner

import com.echomind.core.engine.adaptive.AdaptiveEngine
import com.echomind.core.engine.drills.DrillRegistry
import com.echomind.core.model.ContentProvider
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.DrillContext
import com.echomind.core.model.DrillPrompt
import com.echomind.core.model.DrillType
import com.echomind.core.model.PlannedBlock
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.SessionPlan
import com.echomind.core.model.SkillDomain
import com.echomind.core.model.VaultNote
import java.util.UUID
import kotlin.random.Random

/**
 * Scientific interleaved session planner:
 * - Main sessions (10 / 15 / 20 min) ALWAYS cover all 6 skill domains every session.
 * - Quick Refresh (5 min) targets the 3 most overdue / least-practiced skills + a short focus check.
 * - Deeper 15 & 20 min workouts add extra focus blocks, mid-session breath resets, and extra recall depth.
 */
class SessionPlanner(
    private val registry: DrillRegistry,
    private val adaptive: AdaptiveEngine,
    private val content: ContentProvider
) {
    fun buildSession(
        duration: SessionDuration,
        profiles: Map<SkillDomain, DomainProfile>,
        dueVaultNotes: List<VaultNote>,
        userSpeechSpeed: Float = 1.0f,
        seed: Long = System.currentTimeMillis()
    ): SessionPlan {
        val rng = Random(seed)
        val recentIds = mutableSetOf<String>()
        var trialCounter = 0

        val prioritized = adaptive.prioritizedDomains(profiles)
        val weakest = prioritized.first()
        val wmRating = profiles[SkillDomain.WORKING_MEMORY]?.rating ?: 3.0f
        val cognitiveRotation = buildList {
            add(DrillType.FILTER_FREEZE)
            add(DrillType.RULE_SWITCH)
            add(DrillType.SORT_SOLVE)
            add(DrillType.QUICK_CALL)
            if (wmRating >= 4.0f || duration == SessionDuration.TWENTY) {
                add(DrillType.REWIND_N_BACK)
            }
        }.shuffled(rng)

        fun nextPrompts(
            type: DrillType,
            targetSeconds: Int,
            overrideCount: Int? = null,
            forceDomain: SkillDomain? = null
        ): List<DrillPrompt> {
            val module = registry.get(type) ?: return emptyList()
            val count = overrideCount ?: (targetSeconds / module.estimatedDurationSec).coerceAtLeast(1)
            return List(count) {
                val targetDomain = forceDomain ?: module.primaryDomain
                val rating = profiles[targetDomain]?.rating ?: 3.0f
                val ctx = DrillContext(
                    domainRating = rating,
                    speechRate = adaptive.recommendedSpeechRate(rating, userSpeechSpeed),
                    trialIndex = trialCounter++,
                    seed = seed,
                    recentPromptIds = recentIds.toSet(),
                    dueVaultNotes = dueVaultNotes
                )
                val prompt = module.generatePrompt(ctx)
                val adjustedPrompt = if (forceDomain != null && prompt.domain != forceDomain) {
                    prompt.copy(domain = forceDomain)
                } else prompt
                recentIds.add(adjustedPrompt.id)
                adjustedPrompt
            }
        }

        fun sequentialPrompt(targetSeconds: Int, count: Int = 1): List<DrillPrompt> {
            // Mix Sound Palace (spatial anchors) and backward Echo Span for true sequential variety
            val usePalace = rng.nextBoolean()
            val type = if (usePalace) DrillType.SOUND_PALACE else DrillType.ECHO_SPAN
            return nextPrompts(type, targetSeconds, overrideCount = count, forceDomain = SkillDomain.SEQUENTIAL_ORDER)
        }

        val blocks = mutableListOf<PlannedBlock>()

        when (duration) {
            SessionDuration.FIVE -> {
                // Quick Refresh: intentionally targets the 3 most overdue / unpracticed skills + 1 agility finish (300s)
                val top3 = prioritized.take(3)
                top3.forEachIndexed { idx, domain ->
                    val prompts = when (domain) {
                        SkillDomain.SEQUENTIAL_ORDER -> sequentialPrompt(80, count = 1)
                        else -> nextPrompts(primaryDrillFor(domain), 80, overrideCount = 1, forceDomain = domain)
                    }
                    blocks += PlannedBlock(
                        blockName = if (idx == 0) "Quick Priority" else "Quick Refresh",
                        targetSeconds = 80,
                        prompts = prompts
                    )
                }
                blocks += PlannedBlock(
                    blockName = "Quick Wrap",
                    targetSeconds = 60,
                    prompts = nextPrompts(cognitiveRotation[0], 60, overrideCount = 2).map { it.copy(isOptionalFiller = true) }
                )
            }

            SessionDuration.TEN -> {
                // Main 10-min session: GUARANTEED coverage of all 6 skill domains every session (600s)
                blocks += PlannedBlock("Working Memory", 80, nextPrompts(DrillType.ECHO_SPAN, 80, overrideCount = 2, forceDomain = SkillDomain.WORKING_MEMORY))
                blocks += PlannedBlock("Sequential Order", 75, sequentialPrompt(75, count = 1))
                blocks += PlannedBlock("Chunking & Numbers", 75, nextPrompts(DrillType.CHUNK_QUEST, 75, overrideCount = 2))
                blocks += PlannedBlock("Focus & Flexibility", 100, nextPrompts(cognitiveRotation[0], 100, overrideCount = 2))
                val recallDrill = if (rng.nextBoolean()) DrillType.STORY_WEAVE else DrillType.MEET_AND_GREET
                blocks += PlannedBlock("Delayed Recall", 115, nextPrompts(recallDrill, 115, overrideCount = 2))
                blocks += PlannedBlock("Verbal Fluency", 80, nextPrompts(DrillType.CATEGORY_BLITZ, 80, overrideCount = 1))
                val bonusType = if (dueVaultNotes.isNotEmpty()) DrillType.VAULT_RECALL else primaryDrillFor(weakest)
                blocks += PlannedBlock(
                    blockName = if (dueVaultNotes.isNotEmpty()) "Recall Vault" else "Targeted Finish",
                    targetSeconds = 75,
                    prompts = nextPrompts(bonusType, 75, overrideCount = 1).map { it.copy(isOptionalFiller = true) }
                )
            }

            SessionDuration.FIFTEEN -> {
                // Main 15-min session: all 6 skills + deeper weakest-domain block + breath reset (900s)
                blocks += PlannedBlock("Working Memory", 100, nextPrompts(DrillType.ECHO_SPAN, 100, overrideCount = 2, forceDomain = SkillDomain.WORKING_MEMORY))
                blocks += PlannedBlock("Chunking & Numbers", 100, nextPrompts(DrillType.CHUNK_QUEST, 100, overrideCount = 2))
                blocks += PlannedBlock("Focus & Flexibility", 130, nextPrompts(cognitiveRotation[0], 130, overrideCount = 3))
                blocks += PlannedBlock(
                    blockName = "Reset Breath",
                    targetSeconds = 20,
                    prompts = emptyList(),
                    isResetBreak = true,
                    breakMessage = "Halfway there. Relax your shoulders and take one slow breath."
                )
                blocks += PlannedBlock("Sequential Order", 100, sequentialPrompt(100, count = 2))
                val recallDrill = if (rng.nextBoolean()) DrillType.STORY_WEAVE else DrillType.MEET_AND_GREET
                blocks += PlannedBlock("Delayed Recall", 160, nextPrompts(recallDrill, 160, overrideCount = 2))
                blocks += PlannedBlock("Verbal Fluency", 95, nextPrompts(DrillType.CATEGORY_BLITZ, 95, overrideCount = 2))
                val focusDrill = if (dueVaultNotes.isNotEmpty()) DrillType.VAULT_RECALL else primaryDrillFor(weakest)
                blocks += PlannedBlock("Focus Area", 120, nextPrompts(focusDrill, 120, overrideCount = 2).map { it.copy(isOptionalFiller = true) })
                blocks += PlannedBlock("Quick Check", 75, nextPrompts(cognitiveRotation[1], 75, overrideCount = 2).map { it.copy(isOptionalFiller = true) })
            }

            SessionDuration.TWENTY -> {
                // Main 20-min session: all 6 skills deeply trained + double agility + breath reset + dual recall (1200s)
                blocks += PlannedBlock("Working Memory", 125, nextPrompts(DrillType.ECHO_SPAN, 125, overrideCount = 3, forceDomain = SkillDomain.WORKING_MEMORY))
                blocks += PlannedBlock("Chunking & Numbers", 125, nextPrompts(DrillType.CHUNK_QUEST, 125, overrideCount = 3))
                blocks += PlannedBlock("Focus & Agility I", 125, nextPrompts(cognitiveRotation[0], 125, overrideCount = 3))
                blocks += PlannedBlock("Focus & Agility II", 95, nextPrompts(cognitiveRotation[1], 95, overrideCount = 2))
                blocks += PlannedBlock(
                    blockName = "Mid-Session Reset",
                    targetSeconds = 30,
                    prompts = emptyList(),
                    isResetBreak = true,
                    breakMessage = "Pause for thirty seconds. Unclench your jaw, breathe out slowly, and reset."
                )
                blocks += PlannedBlock("Sequential Order", 125, sequentialPrompt(125, count = 2))
                blocks += PlannedBlock("Delayed Recall", 155, nextPrompts(DrillType.STORY_WEAVE, 155, overrideCount = 2))
                blocks += PlannedBlock("Meet & Greet", 95, nextPrompts(DrillType.MEET_AND_GREET, 95, overrideCount = 2))
                blocks += PlannedBlock("Verbal Fluency", 120, nextPrompts(DrillType.CATEGORY_BLITZ, 120, overrideCount = 2))
                val tailType = if (dueVaultNotes.isNotEmpty()) DrillType.VAULT_RECALL else primaryDrillFor(weakest)
                blocks += PlannedBlock("Focus & Vault", 145, nextPrompts(tailType, 145, overrideCount = 2).map { it.copy(isOptionalFiller = true) })
                blocks += PlannedBlock("Speed Finish", 60, nextPrompts(DrillType.QUICK_CALL, 60, overrideCount = 2).map { it.copy(isOptionalFiller = true) })
            }
        }

        // Inject a delayed prospective recall check from the session's Story Weave / Meet & Greet at the very end
        val withCallback = appendDelayedCallback(blocks, userSpeechSpeed)
        // Attach 1–2 metacognitive confidence checks ("Sure or guessing?") on harder prompts
        val markedBlocks = attachConfidenceChecks(withCallback)
        val tips = content.coachingTips()
        val coachTip = if (tips.isEmpty()) "Group items in threes to lighten working memory." else tips[rng.nextInt(tips.size)]

        return SessionPlan(
            sessionId = UUID.randomUUID().toString(),
            plannedDuration = duration,
            blocks = markedBlocks,
            totalEstimatedSec = markedBlocks.sumOf { it.targetSeconds },
            coachTip = coachTip,
            isCalibrationSession = false
        )
    }

    private fun appendDelayedCallback(
        blocks: List<PlannedBlock>,
        speechRate: Float
    ): List<PlannedBlock> {
        val storyPrompt = blocks.flatMap { it.prompts }
            .firstOrNull {
                (it.drillType == DrillType.STORY_WEAVE || it.drillType == DrillType.MEET_AND_GREET) &&
                    !it.delayedFollowUpQuestion.isNullOrBlank() &&
                    !it.delayedExpectedText.isNullOrBlank()
            } ?: return blocks

        val callbackPrompt = DrillPrompt(
            id = "callback_${storyPrompt.id}",
            drillType = storyPrompt.drillType,
            domain = SkillDomain.DELAYED_RECALL,
            spokenInstruction = "Delayed check from earlier in this session.",
            spokenContent = storyPrompt.delayedFollowUpQuestion!!,
            visualCue = if (storyPrompt.drillType == DrillType.MEET_AND_GREET) "Earlier introduction" else "From earlier story",
            expectedTokens = storyPrompt.delayedExpectedText!!
                .lowercase()
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() },
            expectedText = storyPrompt.delayedExpectedText!!,
            orderedMatters = false,
            speechRate = speechRate.coerceIn(0.85f, 1.25f),
            coachingHint = "Re-linking details after other tasks locks them into long-term memory.",
            maxListenMs = 14_000L,
            isDelayedCallback = true,
            difficultyLevel = storyPrompt.difficultyLevel
        )

        val last = blocks.last()
        return blocks.dropLast(1) + last.copy(prompts = last.prompts + callbackPrompt)
    }

    /**
     * Friendly ~2.5-minute automatic calibration workout disguised as the user's first mini-session.
     */
    fun buildCalibrationSession(
        userSpeechSpeed: Float = 1.0f,
        seed: Long = System.currentTimeMillis()
    ): SessionPlan {
        var idx = 0
        fun make(type: DrillType, rating: Float): DrillPrompt {
            val module = registry.get(type)!!
            return module.generatePrompt(
                DrillContext(
                    domainRating = rating,
                    speechRate = adaptive.recommendedSpeechRate(rating, userSpeechSpeed),
                    trialIndex = idx++,
                    seed = seed
                )
            )
        }

        val blocks = listOf(
            PlannedBlock("Calibration · Memory", 55, listOf(make(DrillType.ECHO_SPAN, 2.5f), make(DrillType.ECHO_SPAN, 4.5f))),
            PlannedBlock("Calibration · Recall", 45, listOf(make(DrillType.STORY_WEAVE, 3.5f))),
            PlannedBlock("Calibration · Chunking", 30, listOf(make(DrillType.CHUNK_QUEST, 3.5f))),
            PlannedBlock("Calibration · Focus", 25, listOf(make(DrillType.QUICK_CALL, 4.0f)))
        )

        return SessionPlan(
            sessionId = UUID.randomUUID().toString(),
            plannedDuration = SessionDuration.TEN,
            blocks = blocks,
            totalEstimatedSec = blocks.sumOf { it.targetSeconds },
            coachTip = "EchoMind calibrated your starting pace automatically — each session will adapt smoothly as you grow.",
            isCalibrationSession = true
        )
    }

    private fun attachConfidenceChecks(blocks: List<PlannedBlock>): List<PlannedBlock> {
        val eligibleIndices = blocks.flatMapIndexed { bIdx, block ->
            block.prompts.mapIndexedNotNull { pIdx, prompt ->
                if (prompt.drillType in setOf(DrillType.STORY_WEAVE, DrillType.SORT_SOLVE, DrillType.CHUNK_QUEST)) {
                    bIdx to pIdx
                } else null
            }
        }
        val selected = eligibleIndices.takeLast(2).toSet()
        return blocks.mapIndexed { bIdx, block ->
            block.copy(
                prompts = block.prompts.mapIndexed { pIdx, prompt ->
                    if ((bIdx to pIdx) in selected) prompt.copy(askConfidenceCheck = true) else prompt
                }
            )
        }
    }

    private fun primaryDrillFor(domain: SkillDomain): DrillType = when (domain) {
        SkillDomain.WORKING_MEMORY -> DrillType.ECHO_SPAN
        SkillDomain.SEQUENTIAL_ORDER -> DrillType.SOUND_PALACE
        SkillDomain.DELAYED_RECALL -> DrillType.STORY_WEAVE
        SkillDomain.CHUNKING_NUMBERS -> DrillType.CHUNK_QUEST
        SkillDomain.VERBAL_FLUENCY -> DrillType.CATEGORY_BLITZ
        SkillDomain.FOCUS_FLEXIBILITY -> DrillType.RULE_SWITCH
    }
}
