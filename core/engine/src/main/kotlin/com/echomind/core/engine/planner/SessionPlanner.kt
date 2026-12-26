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
 * Dynamically builds balanced 10 / 15 / 20-minute interleaved sessions
 * targeting the user's weakest domain, rotating cognitive drills,
 * and inserting mid-session breath resets on 15 & 20-minute workouts.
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

        val weakest = adaptive.weakestDomain(profiles)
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

        fun nextPrompts(type: DrillType, targetSeconds: Int): List<DrillPrompt> {
            val module = registry.get(type) ?: return emptyList()
            val count = (targetSeconds / module.estimatedDurationSec).coerceAtLeast(1)
            return List(count) {
                val rating = profiles[module.primaryDomain]?.rating ?: 3.0f
                val ctx = DrillContext(
                    domainRating = rating,
                    speechRate = adaptive.recommendedSpeechRate(rating, userSpeechSpeed),
                    trialIndex = trialCounter++,
                    seed = seed,
                    recentPromptIds = recentIds.toSet(),
                    dueVaultNotes = dueVaultNotes
                )
                val prompt = module.generatePrompt(ctx)
                recentIds.add(prompt.id)
                prompt
            }
        }

        val blocks = mutableListOf<PlannedBlock>()

        when (duration) {
            SessionDuration.FIVE -> {
                blocks += PlannedBlock("Warm-Up", 60, nextPrompts(DrillType.ECHO_SPAN, 60))
                blocks += PlannedBlock("Focus Area", 90, nextPrompts(primaryDrillFor(weakest), 90))
                blocks += PlannedBlock("Cognitive Agility", 60, nextPrompts(cognitiveRotation[0], 60))
                val recallDrill = if (rng.nextBoolean()) DrillType.STORY_WEAVE else DrillType.MEET_AND_GREET
                blocks += PlannedBlock("Delayed Recall", 60, nextPrompts(recallDrill, 60))
                val finishType = if (dueVaultNotes.isNotEmpty()) DrillType.VAULT_RECALL else DrillType.QUICK_CALL
                blocks += PlannedBlock("Quick Finish", 30, nextPrompts(finishType, 30).map { it.copy(isOptionalFiller = true) })
            }

            SessionDuration.TEN -> {
                blocks += PlannedBlock("Warm-Up", 90, nextPrompts(DrillType.ECHO_SPAN, 90))
                blocks += PlannedBlock("Focus Area", 150, nextPrompts(primaryDrillFor(weakest), 150))
                blocks += PlannedBlock("Cognitive Agility", 120, nextPrompts(cognitiveRotation[0], 120))
                val recallDrill = if (rng.nextBoolean()) DrillType.STORY_WEAVE else DrillType.MEET_AND_GREET
                blocks += PlannedBlock("Delayed Recall", 120, nextPrompts(recallDrill, 120))
                val tailType = if (dueVaultNotes.isNotEmpty()) DrillType.VAULT_RECALL else DrillType.CATEGORY_BLITZ
                blocks += PlannedBlock("Vault & Fluency", 60, nextPrompts(tailType, 60).map { it.copy(isOptionalFiller = true) })
                blocks += PlannedBlock("Quick Check", 60, nextPrompts(cognitiveRotation[1], 60).map { it.copy(isOptionalFiller = true) })
            }

            SessionDuration.FIFTEEN -> {
                blocks += PlannedBlock("Warm-Up", 120, nextPrompts(DrillType.ECHO_SPAN, 120))
                blocks += PlannedBlock("Focus Area", 210, nextPrompts(primaryDrillFor(weakest), 210))
                blocks += PlannedBlock("Cognitive Agility", 180, nextPrompts(cognitiveRotation[0], 180))
                blocks += PlannedBlock(
                    blockName = "Reset Breath",
                    targetSeconds = 20,
                    prompts = emptyList(),
                    isResetBreak = true,
                    breakMessage = "Halfway there. Relax your shoulders and take one slow breath."
                )
                val recallDrill = if (rng.nextBoolean()) DrillType.STORY_WEAVE else DrillType.MEET_AND_GREET
                blocks += PlannedBlock("Delayed Recall", 180, nextPrompts(recallDrill, 180))
                val tailType = if (dueVaultNotes.isNotEmpty()) DrillType.VAULT_RECALL else DrillType.SOUND_PALACE
                blocks += PlannedBlock("Spatial & Vault", 120, nextPrompts(tailType, 120))
                blocks += PlannedBlock("Verbal Fluency", 70, nextPrompts(DrillType.CATEGORY_BLITZ, 70).map { it.copy(isOptionalFiller = true) })
            }

            SessionDuration.TWENTY -> {
                blocks += PlannedBlock("Warm-Up", 150, nextPrompts(DrillType.ECHO_SPAN, 150))
                blocks += PlannedBlock("Focus Area", 270, nextPrompts(primaryDrillFor(weakest), 270))
                blocks += PlannedBlock("Cognitive Agility I", 150, nextPrompts(cognitiveRotation[0], 150))
                blocks += PlannedBlock("Cognitive Agility II", 90, nextPrompts(cognitiveRotation[1], 90))
                blocks += PlannedBlock(
                    blockName = "Mid-Session Reset",
                    targetSeconds = 30,
                    prompts = emptyList(),
                    isResetBreak = true,
                    breakMessage = "Pause for thirty seconds. Unclench your jaw, breathe out slowly, and reset."
                )
                blocks += PlannedBlock("Delayed Recall", 150, nextPrompts(DrillType.STORY_WEAVE, 150))
                blocks += PlannedBlock("Meet & Greet", 90, nextPrompts(DrillType.MEET_AND_GREET, 90))
                blocks += PlannedBlock("Sound Palace", 120, nextPrompts(DrillType.SOUND_PALACE, 120))
                val vaultOrBlitz = if (dueVaultNotes.isNotEmpty()) DrillType.VAULT_RECALL else DrillType.CATEGORY_BLITZ
                blocks += PlannedBlock("Vault & Fluency", 120, nextPrompts(vaultOrBlitz, 120).map { it.copy(isOptionalFiller = true) })
                blocks += PlannedBlock("Speed Finish", 30, nextPrompts(DrillType.QUICK_CALL, 30).map { it.copy(isOptionalFiller = true) })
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
            maxListenMs = 10_000L,
            isDelayedCallback = true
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
            coachTip = "EchoMind calibrated your starting levels automatically — each session will now adapt as you grow.",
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
        SkillDomain.SEQUENTIAL_ORDER -> DrillType.ECHO_SPAN
        SkillDomain.DELAYED_RECALL -> DrillType.STORY_WEAVE
        SkillDomain.CHUNKING_NUMBERS -> DrillType.CHUNK_QUEST
        SkillDomain.VERBAL_FLUENCY -> DrillType.CATEGORY_BLITZ
        SkillDomain.FOCUS_FLEXIBILITY -> DrillType.RULE_SWITCH
    }
}
