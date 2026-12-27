package com.echomind.core.model

enum class SkillDomain(val displayName: String, val shortName: String, val description: String) {
    WORKING_MEMORY("Working Memory", "Memory", "Holding digits, words, and cues in mind"),
    SEQUENTIAL_ORDER("Sequential Order", "Order", "Recalling sequences forward and backward"),
    DELAYED_RECALL("Delayed Recall", "Recall", "Retaining details after distraction and time"),
    CHUNKING_NUMBERS("Chunking & Numbers", "Chunking", "Grouping phone numbers, codes, and dates"),
    VERBAL_FLUENCY("Verbal Fluency", "Fluency", "Retrieving words quickly under time pressure"),
    FOCUS_FLEXIBILITY("Focus & Flexibility", "Focus", "Impulse control, rule switching, logic, and speed");
}

enum class DrillType(
    val displayName: String,
    val shortInstruction: String,
    val domain: SkillDomain,
    val isCognitiveDrill: Boolean = false
) {
    ECHO_SPAN("Echo Span", "Repeat the sequence", SkillDomain.WORKING_MEMORY),
    STORY_WEAVE("Story Weave", "Listen carefully, then recall", SkillDomain.DELAYED_RECALL),
    CHUNK_QUEST("Chunk Quest", "Repeat in grouped chunks", SkillDomain.CHUNKING_NUMBERS),
    VAULT_RECALL("Recall Vault", "Recall from your notes", SkillDomain.DELAYED_RECALL),
    CATEGORY_BLITZ("Category Blitz", "Name as many as you can", SkillDomain.VERBAL_FLUENCY),
    FILTER_FREEZE("Filter & Freeze", "Hold back forbidden items", SkillDomain.FOCUS_FLEXIBILITY, isCognitiveDrill = true),
    RULE_SWITCH("Rule Switch", "Switch rules on cue", SkillDomain.FOCUS_FLEXIBILITY, isCognitiveDrill = true),
    SORT_SOLVE("Sort & Solve", "Reorder or solve mentally", SkillDomain.FOCUS_FLEXIBILITY, isCognitiveDrill = true),
    QUICK_CALL("Quick Call", "Answer fast with one word", SkillDomain.FOCUS_FLEXIBILITY, isCognitiveDrill = true),
    REWIND_N_BACK("Rewind", "Match from steps back", SkillDomain.WORKING_MEMORY, isCognitiveDrill = true),
    SOUND_PALACE("Sound Palace", "Place items along spatial anchors", SkillDomain.SEQUENTIAL_ORDER),
    MEET_AND_GREET("Meet & Greet", "Remember names and details", SkillDomain.DELAYED_RECALL);
}

enum class SessionDuration(val minutes: Int, val label: String, val shortLabel: String) {
    FIVE(5, "5 min · Quick", "5m"),
    TEN(10, "10 min", "10m"),
    FIFTEEN(15, "15 min", "15m"),
    TWENTY(20, "20 min", "20m");

    val totalSeconds: Int get() = minutes * 60
    val isQuickRefresh: Boolean get() = this == FIVE

    companion object {
        fun fromMinutes(minutes: Int?): SessionDuration = when (minutes) {
            5 -> FIVE
            15 -> FIFTEEN
            20 -> TWENTY
            else -> TEN
        }
    }
}

enum class LevelTier(val title: String, val rangeLabel: String) {
    FOUNDATIONS("Foundations", "Lv 1–4"),
    STEADY("Steady", "Lv 5–9"),
    SHARP("Sharp", "Lv 10–14"),
    MASTERY("Mastery", "Lv 15–20");

    companion object {
        fun fromRating(rating: Float): LevelTier = when {
            rating < 5f -> FOUNDATIONS
            rating < 10f -> STEADY
            rating < 15f -> SHARP
            else -> MASTERY
        }
    }
}

enum class ConfidenceClaim {
    NONE,
    SURE,
    GUESS
}

enum class ErrorType {
    NONE,
    OMISSION,
    TRANSPOSITION,
    INTRUSION,
    INHIBITION_MISS,
    ASR_UNCERTAIN
}

enum class ItemSource {
    BUILTIN,
    VAULT
}

enum class FsrsRating(val value: Int) {
    AGAIN(1),
    HARD(2),
    GOOD(3),
    EASY(4)
}

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK
}

data class DomainProfile(
    val domain: SkillDomain,
    val rating: Float = 3.0f,
    val rollingAccuracy: Float = 0.75f,
    val targetLatencyMs: Long = 2800L,
    val consecutiveHighCount: Int = 0,
    val consecutiveLowCount: Int = 0,
    val totalAttempts: Int = 0,
    val lastUpdatedAt: Long = System.currentTimeMillis()
)

data class FsrsCardState(
    val itemId: String,
    val stability: Float = 1.0f,
    val difficulty: Float = 5.0f,
    val elapsedDays: Int = 0,
    val scheduledDays: Int = 1,
    val reps: Int = 0,
    val lapses: Int = 0,
    val dueAt: Long = 0L
)

data class VaultNote(
    val id: String,
    val title: String,
    val answerText: String,
    val cueHint: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val fsrsState: FsrsCardState? = null
)

data class GameSession(
    val id: String,
    val plannedDurationMin: Int,
    val actualDurationSec: Int,
    val avgAccuracy: Float,
    val avgLatencyMs: Long,
    val longestSpan: Int,
    val calibrationScore: Float? = null,
    val levelDeltas: Map<SkillDomain, Float> = emptyMap(),
    val insightText: String,
    val coachTip: String,
    val isCalibrationSession: Boolean = false,
    val startedAt: Long,
    val endedAt: Long
)

data class AttemptRecord(
    val id: String,
    val sessionId: String,
    val itemId: String,
    val domain: SkillDomain,
    val drillType: DrillType,
    val promptSummary: String,
    val expectedSummary: String,
    val transcript: String,
    val score: Float,
    val asrConfidence: Float,
    val latencyMs: Long,
    val serialPositionIdx: Int = -1,
    val sequenceLength: Int = 0,
    val itemScores: List<Float> = emptyList(),
    val confidenceClaim: ConfidenceClaim = ConfidenceClaim.NONE,
    val errorType: ErrorType = ErrorType.NONE,
    val userOverrodeCorrect: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

data class UserSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val speechSpeedMultiplier: Float = 1.0f,
    val hapticsEnabled: Boolean = true,
    val ambientNoiseEnabled: Boolean = false,
    val reminderEnabled: Boolean = false,
    val reminderHour: Int = 8,
    val reminderMinute: Int = 0,
    val calibrationCompleted: Boolean = false,
    val calibrationSessionsCompleted: Int = 0,
    val preferredDuration: SessionDuration = SessionDuration.TEN,
    val preferredVoiceName: String? = null
)

data class SerialPositionStats(
    val beginningAccuracy: Float = 0f,
    val middleAccuracy: Float = 0f,
    val endAccuracy: Float = 0f,
    val sampleCount: Int = 0
)

data class BenchmarkSnapshot(
    val label: String,
    val dayOffset: Int,
    val overallLevel: Float,
    val avgAccuracy: Float,
    val avgLatencyMs: Long,
    val maxSpan: Int,
    val masteryIndex: Int = 0,
    val delayedRecallScore: Float? = null
)
