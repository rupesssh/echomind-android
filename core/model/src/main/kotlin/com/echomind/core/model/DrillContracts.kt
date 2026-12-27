package com.echomind.core.model

data class DrillContext(
    val domainRating: Float,
    val speechRate: Float,
    val trialIndex: Int,
    val seed: Long,
    val recentPromptIds: Set<String> = emptySet(),
    val dueVaultNotes: List<VaultNote> = emptyList(),
    val requestDelayedCallback: Boolean = false
)

data class DrillPrompt(
    val id: String,
    val drillType: DrillType,
    val domain: SkillDomain,
    val spokenInstruction: String,
    val spokenContent: String,
    val visualCue: String,
    val expectedTokens: List<String>,
    val expectedText: String,
    val synonyms: Map<String, List<String>> = emptyMap(),
    val forbiddenTokens: Set<String> = emptySet(),
    val orderedMatters: Boolean = true,
    val isSequence: Boolean = false,
    val spanLength: Int = 0,
    val distractorPrompt: String? = null,
    val distractorWaitSec: Int = 0,
    val delayedFollowUpQuestion: String? = null,
    val delayedExpectedText: String? = null,
    val speechRate: Float = 1.0f,
    val askConfidenceCheck: Boolean = false,
    val maxListenMs: Long = 10_000L,
    val coachingHint: String = "",
    val minRequiredMatches: Int = 0,
    val isVaultItem: Boolean = false,
    val vaultNoteId: String? = null,
    val spatialCues: List<SpatialAnchor> = emptyList(),
    val isDelayedCallback: Boolean = false,
    val isOptionalFiller: Boolean = false,
    val difficultyLevel: Float = 3.0f
)

/**
 * Swappable semantic similarity contract.
 * Phase 1 uses lightweight deterministic rules (0 MB, 100% offline).
 * A quantized on-device embedding model can plug in here later without changing drills.
 */
interface SemanticMatcher {
    fun similarity(expectedPhrase: String, actualTranscript: String): Float
}

sealed interface AiModelState {
    data object NotDownloaded : AiModelState
    data class Downloading(
        val progress: Float,
        val downloadedMb: Int,
        val totalMb: Int
    ) : AiModelState
    data object Loading : AiModelState
    data class Ready(val sizeMb: Int, val modelName: String) : AiModelState
    data class Error(val message: String) : AiModelState
}

interface AiModelManager {
    val state: kotlinx.coroutines.flow.StateFlow<AiModelState>
    val estimatedSizeMb: Int
    val modelDisplayName: String
    fun startDownload()
    fun cancelDownload()
    fun deleteModel()
}

data class DrillGradeResult(
    val score: Float,
    val isCorrect: Boolean,
    val errorType: ErrorType,
    val feedbackText: String,
    val itemScores: List<Float> = emptyList(),
    val lowConfidenceProtected: Boolean = false
)

/**
 * Plugin contract for every memory and cognitive drill.
 * New modes can be added by implementing this interface and registering with DrillRegistry.
 */
interface DrillModule {
    val type: DrillType
    val primaryDomain: SkillDomain
    val displayName: String
    val estimatedDurationSec: Int
    val supportsDelayedCallback: Boolean get() = false

    fun generatePrompt(context: DrillContext): DrillPrompt

    fun grade(
        prompt: DrillPrompt,
        transcript: String,
        asrConfidence: Float
    ): DrillGradeResult
}

data class PlannedBlock(
    val blockName: String,
    val targetSeconds: Int,
    val prompts: List<DrillPrompt>,
    val isResetBreak: Boolean = false,
    val breakMessage: String? = null
)

data class SessionPlan(
    val sessionId: String,
    val plannedDuration: SessionDuration,
    val blocks: List<PlannedBlock>,
    val totalEstimatedSec: Int,
    val coachTip: String,
    val isCalibrationSession: Boolean = false
) {
    val allPrompts: List<DrillPrompt> get() = blocks.flatMap { it.prompts }
}
