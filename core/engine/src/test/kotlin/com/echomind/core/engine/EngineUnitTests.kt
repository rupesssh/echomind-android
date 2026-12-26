package com.echomind.core.engine

import com.echomind.core.engine.adaptive.AdaptiveEngine
import com.echomind.core.engine.analytics.InsightGenerator
import com.echomind.core.engine.calibrator.LevelCalibrator
import com.echomind.core.engine.drills.DrillRegistry
import com.echomind.core.engine.fsrs.FsrsScheduler
import com.echomind.core.engine.grader.AnswerGrader
import com.echomind.core.engine.planner.SessionPlanner
import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.CategoryTemplate
import com.echomind.core.model.ConfidenceClaim
import com.echomind.core.model.ContentProvider
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.DrillType
import com.echomind.core.model.ErrorType
import com.echomind.core.model.FsrsRating
import com.echomind.core.model.QuickCallItem
import com.echomind.core.model.RelationalPuzzle
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.SkillDomain
import com.echomind.core.model.StoryTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private object FakeContent : ContentProvider {
    override fun wordsForLevel(tier: Int) = listOf("apple", "river", "table", "chair", "clock", "bridge", "garden", "window")
    override fun stories() = listOf(
        StoryTemplate(
            id = "s1",
            narrative = "Maya left three blue folders on the oak desk at four fifteen.",
            question = "How many folders and what color?",
            expectedKeywords = listOf("three", "blue"),
            expectedDisplay = "three blue folders",
            synonyms = mapOf("three" to listOf("3")),
            followUpQuestion = "Who left the folders?",
            followUpAnswer = "Maya"
        )
    )
    override fun categories() = listOf(
        CategoryTemplate(
            id = "c1",
            promptName = "fruits",
            validExamples = setOf("apple", "banana", "mango", "orange", "pear", "grape"),
            alternatePromptName = "cities",
            alternateExamples = setOf("london", "delhi", "tokyo", "paris", "mumbai")
        )
    )
    override fun quickCallItems() = listOf(
        QuickCallItem("q1", "Living or non-living?", "Tiger", "living", listOf("alive"))
    )
    override fun relationalPuzzles() = listOf(
        RelationalPuzzle("p1", "Maya is taller than Raj. Raj is taller than Sam.", "Who is shortest?", "Sam")
    )
    override fun coachingTips() = listOf("Group digits in threes.")
}

class EngineUnitTests {
    private val grader = AnswerGrader()
    private val adaptive = AdaptiveEngine()
    private val fsrs = FsrsScheduler()
    private val calibrator = LevelCalibrator()
    private val insights = InsightGenerator()

    @Test
    fun graderNormalizesSpokenDigitsAndHomophones() {
        val result = grader.gradeSequence(
            expectedTokens = listOf("4", "2", "8", "3"),
            transcript = "um for too ate three",
            orderedMatters = true,
            asrConfidence = 0.9f
        )
        assertTrue(result.isCorrect)
        assertEquals(1.0f, result.score, 0.01f)
        assertEquals(ErrorType.NONE, result.errorType)
    }

    @Test
    fun graderDetectsTranspositionErrorAndPartialItemScores() {
        val result = grader.gradeSequence(
            expectedTokens = listOf("apple", "river", "clock", "bridge"),
            transcript = "apple clock river bridge",
            orderedMatters = true,
            asrConfidence = 0.95f
        )
        assertFalse(result.isCorrect)
        assertEquals(ErrorType.TRANSPOSITION, result.errorType)
        assertEquals(1.0f, result.itemScores[0], 0.01f)
        assertEquals(0.5f, result.itemScores[1], 0.01f)
        assertEquals(1.0f, result.itemScores[3], 0.01f)
    }

    @Test
    fun graderProtectsLowConfidenceAsr() {
        val result = grader.gradeSequence(
            expectedTokens = listOf("7", "3", "9"),
            transcript = "one two",
            orderedMatters = true,
            asrConfidence = 0.25f
        )
        assertEquals(ErrorType.ASR_UNCERTAIN, result.errorType)
        assertTrue(result.lowConfidenceProtected)
    }

    @Test
    fun graderCatchesForbiddenColorInFilterAndFreeze() {
        val registry = DrillRegistry.createDefault(FakeContent, grader, adaptive)
        val filterDrill = registry.get(DrillType.FILTER_FREEZE)!!
        val prompt = filterDrill.generatePrompt(
            com.echomind.core.model.DrillContext(domainRating = 4f, speechRate = 1f, trialIndex = 1, seed = 42L)
        )
        val forbidden = prompt.forbiddenTokens.first()
        val result = filterDrill.grade(prompt, "$forbidden ${prompt.expectedText}", 0.95f)
        assertFalse(result.isCorrect)
        assertEquals(ErrorType.INHIBITION_MISS, result.errorType)
    }

    @Test
    fun fsrsIncreasesIntervalOnGoodAndEasyAndResetsOnAgain() {
        val first = fsrs.review(null, "note1", FsrsRating.GOOD, nowMs = 0L)
        assertTrue(first.scheduledDays >= 2)
        val second = fsrs.review(first, "note1", FsrsRating.EASY, nowMs = 1000L)
        assertTrue(second.scheduledDays > first.scheduledDays)
        val lapsed = fsrs.review(second, "note1", FsrsRating.AGAIN, nowMs = 2000L)
        assertEquals(1, lapsed.scheduledDays)
        assertEquals(1, lapsed.lapses)
    }

    @Test
    fun adaptiveEngineAdvancesAndIgnoresUncertainAsr() {
        val start = DomainProfile(SkillDomain.WORKING_MEMORY, rating = 5.0f, rollingAccuracy = 0.88f, consecutiveHighCount = 1)
        val uncertain = AttemptRecord(
            id = "a0", sessionId = "s", itemId = "i", domain = SkillDomain.WORKING_MEMORY,
            drillType = DrillType.ECHO_SPAN, promptSummary = "", expectedSummary = "",
            transcript = "", score = 0f, asrConfidence = 0.2f, latencyMs = 2000L, errorType = ErrorType.ASR_UNCERTAIN
        )
        assertEquals(5.0f, adaptive.applyAttempt(start, uncertain).rating, 0.001f)

        val good = uncertain.copy(id = "a1", score = 1.0f, asrConfidence = 0.95f, errorType = ErrorType.NONE, latencyMs = 1500L)
        val advanced = adaptive.applyAttempt(start, good)
        assertTrue(advanced.rating > 5.3f)
    }

    @Test
    fun calibratorCreatesAllSixDomainProfiles() {
        val attempts = listOf(
            AttemptRecord("1", "cal", "i1", SkillDomain.WORKING_MEMORY, DrillType.ECHO_SPAN, "", "", "", 1f, 0.9f, 1800L, sequenceLength = 5),
            AttemptRecord("2", "cal", "i2", SkillDomain.DELAYED_RECALL, DrillType.STORY_WEAVE, "", "", "", 0.8f, 0.9f, 2200L)
        )
        val profiles = calibrator.computeInitialProfiles(attempts)
        assertEquals(6, profiles.size)
        assertTrue(profiles.all { it.rating in 1.5f..12.0f })
    }

    @Test
    fun sessionPlannerBuildsTenFifteenTwentyMinutePlansWithResetBreaks() {
        val registry = DrillRegistry.createDefault(FakeContent, grader, adaptive)
        val planner = SessionPlanner(registry, adaptive, FakeContent)
        val profiles = SkillDomain.entries.associateWith { DomainProfile(it, rating = 5.0f) }

        val five = planner.buildSession(SessionDuration.FIVE, profiles, emptyList(), seed = 5L)
        val ten = planner.buildSession(SessionDuration.TEN, profiles, emptyList(), seed = 10L)
        val fifteen = planner.buildSession(SessionDuration.FIFTEEN, profiles, emptyList(), seed = 15L)
        val twenty = planner.buildSession(SessionDuration.TWENTY, profiles, emptyList(), seed = 20L)

        assertEquals(300, five.totalEstimatedSec)
        assertEquals(600, ten.totalEstimatedSec)
        assertEquals(900, fifteen.totalEstimatedSec)
        assertEquals(1200, twenty.totalEstimatedSec)
        assertFalse(five.blocks.any { it.isResetBreak })
        assertFalse(ten.blocks.any { it.isResetBreak })
        assertTrue(fifteen.blocks.any { it.isResetBreak })
        assertTrue(twenty.blocks.any { it.isResetBreak })
        assertTrue(five.allPrompts.last().isDelayedCallback)
        assertTrue(ten.allPrompts.any { it.askConfidenceCheck })
        assertEquals(SessionDuration.FIVE, SessionDuration.fromMinutes(null))

        val cal = planner.buildCalibrationSession(seed = 1L)
        assertTrue(cal.isCalibrationSession)
        assertTrue(cal.allPrompts.size >= 4)
    }

    @Test
    fun insightGeneratorComputesSerialPositionAndCalibration() {
        val attempts = listOf(
            AttemptRecord("1", "s", "i", SkillDomain.WORKING_MEMORY, DrillType.ECHO_SPAN, "", "", "", 0.6f, 0.9f, 2000L,
                itemScores = listOf(1f, 0f, 0f, 1f), confidenceClaim = ConfidenceClaim.SURE),
            AttemptRecord("2", "s", "i", SkillDomain.WORKING_MEMORY, DrillType.ECHO_SPAN, "", "", "", 0.6f, 0.9f, 2100L,
                itemScores = listOf(1f, 0f, 0f, 1f), confidenceClaim = ConfidenceClaim.GUESS)
        )
        val serial = insights.computeSerialPosition(attempts)
        assertEquals(1.0f, serial.beginningAccuracy, 0.01f)
        assertEquals(0.0f, serial.middleAccuracy, 0.01f)
        assertEquals(1.0f, serial.endAccuracy, 0.01f)

        val cal = insights.computeCalibrationScore(attempts)
        assertNotNull(cal)
        assertEquals(0.5f, cal!!, 0.01f)

        val text = insights.generateSessionInsight(attempts, serial, emptyMap(), cal)
        assertTrue(text.contains("middle"))
    }

    @Test
    fun rewindNBackScalesAndGradesAccurately() {
        val registry = DrillRegistry.createDefault(FakeContent, grader, adaptive)
        val rewind = registry.get(DrillType.REWIND_N_BACK)
        assertNotNull(rewind)

        val lowPrompt = rewind!!.generatePrompt(
            com.echomind.core.model.DrillContext(domainRating = 3f, speechRate = 1f, trialIndex = 0, seed = 7L)
        )
        assertTrue(lowPrompt.visualCue.startsWith("1-back"))
        assertTrue(rewind.grade(lowPrompt, lowPrompt.expectedText, 0.95f).isCorrect)

        val highPrompt = rewind.generatePrompt(
            com.echomind.core.model.DrillContext(domainRating = 14f, speechRate = 1f, trialIndex = 1, seed = 7L)
        )
        assertTrue(highPrompt.visualCue.startsWith("3-back"))
        assertFalse(rewind.grade(highPrompt, "unrelated", 0.95f).isCorrect)
    }

    @Test
    fun sessionPlannerAppendsDelayedStoryCallbackAtEnd() {
        val registry = DrillRegistry.createDefault(FakeContent, grader, adaptive)
        val planner = SessionPlanner(registry, adaptive, FakeContent)
        val profiles = SkillDomain.entries.associateWith { DomainProfile(it, rating = 6.0f) }

        val plan = planner.buildSession(SessionDuration.TEN, profiles, emptyList(), seed = 99L)
        val lastPrompt = plan.allPrompts.last()
        assertTrue(lastPrompt.id.startsWith("callback_"))
        assertEquals(SkillDomain.DELAYED_RECALL, lastPrompt.domain)
        assertTrue(lastPrompt.isDelayedCallback)
        assertEquals(600, plan.totalEstimatedSec)
    }

    @Test
    fun soundPalaceProvidesSpatialCuesAndGrades() {
        val registry = DrillRegistry.createDefault(FakeContent, grader, adaptive)
        val palace = registry.get(DrillType.SOUND_PALACE)
        assertNotNull(palace)

        val prompt = palace!!.generatePrompt(
            com.echomind.core.model.DrillContext(domainRating = 7f, speechRate = 1f, trialIndex = 0, seed = 11L)
        )
        assertTrue(prompt.spatialCues.size >= 3)
        assertTrue(prompt.spatialCues.first().pan < 0f)
        assertTrue(prompt.spatialCues.last().pan > 0f)
        assertTrue(palace.grade(prompt, prompt.expectedText, 0.95f).isCorrect)
    }

    @Test
    fun meetAndGreetProducesDelayedCallback() {
        val registry = DrillRegistry.createDefault(FakeContent, grader, adaptive)
        val greet = registry.get(DrillType.MEET_AND_GREET)
        assertNotNull(greet)

        val prompt = greet!!.generatePrompt(
            com.echomind.core.model.DrillContext(domainRating = 5f, speechRate = 1f, trialIndex = 0, seed = 19L)
        )
        assertNotNull(prompt.delayedFollowUpQuestion)
        assertNotNull(prompt.delayedExpectedText)
        assertTrue(greet.grade(prompt, prompt.expectedText, 0.95f).isCorrect)
    }

    @Test
    fun sessionTimeGovernorTrimsFillerButPreservesCallback() {
        val governor = com.echomind.core.engine.planner.SessionTimeGovernor(SessionDuration.TEN)
        val filler = com.echomind.core.model.DrillPrompt(
            id = "f1", drillType = DrillType.QUICK_CALL, domain = SkillDomain.FOCUS_FLEXIBILITY,
            spokenInstruction = "", spokenContent = "", visualCue = "",
            expectedTokens = listOf("yes"), expectedText = "yes", isOptionalFiller = true
        )
        val callback = filler.copy(id = "cb", isOptionalFiller = false, isDelayedCallback = true)

        // Running way over budget -> skips optional filler, keeps delayed callback
        assertTrue(governor.shouldSkipPrompt(filler, elapsedActiveSec = 590L, remainingPromptsIncludingCurrent = 4))
        assertFalse(governor.shouldSkipPrompt(callback, elapsedActiveSec = 620L, remainingPromptsIncludingCurrent = 1))
    }
}
