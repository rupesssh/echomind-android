package com.echomind.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class VoiceOrbState {
    IDLE,
    SPEAKING,
    LISTENING,
    THINKING,
    CORRECT,
    RETRY,
    PAUSED,
    BREATH_RESET
}

sealed interface AsrResult {
    data class Final(
        val text: String,
        val confidence: Float,
        val latencyMs: Long,
        val alternatives: List<String> = emptyList()
    ) : AsrResult

    data class Partial(val text: String) : AsrResult

    data class Error(
        val reason: String,
        val isRecoverable: Boolean = true,
        val isOfflinePackMissing: Boolean = false
    ) : AsrResult

    data object Timeout : AsrResult
}

data class TtsVoiceInfo(
    val id: String,
    val displayLabel: String,
    val localeTag: String,
    val isOffline: Boolean,
    val qualityScore: Int
)

interface AsrEngine {
    val isOfflineAvailable: Boolean
    val engineName: String
    fun observePartial(): Flow<String>
    fun observeListeningActive(): Flow<Boolean> = kotlinx.coroutines.flow.emptyFlow()
    suspend fun listenOnce(maxListenMs: Long, preferOffline: Boolean = true): AsrResult
    fun cancel()
    fun release()
}

interface TtsEngine {
    val isReady: StateFlow<Boolean>
    val availableVoices: StateFlow<List<TtsVoiceInfo>>
    val selectedVoiceId: StateFlow<String?>
    fun selectVoice(voiceId: String?)
    suspend fun speak(text: String, rate: Float = 0.94f, pitch: Float = 0.96f)
    fun stop()
    fun release()
}

enum class VadDecision {
    SILENCE,
    SPEECH,
    SPEECH_END
}

interface VadEngine {
    val engineName: String
    fun reset() {}
    fun processFrame(rms: Float, zeroCrossingRate: Float = 0.1f): VadDecision = VadDecision.SILENCE
    fun detectSpeechEnd(rmsLevels: FloatArray): Boolean
}

interface ContentProvider {
    fun wordsForLevel(tier: Int): List<String>
    fun stories(): List<StoryTemplate>
    fun categories(): List<CategoryTemplate>
    fun quickCallItems(): List<QuickCallItem>
    fun relationalPuzzles(): List<RelationalPuzzle>
    fun coachingTips(): List<String>
    fun palaceAnchors(): List<SpatialAnchor> = defaultAnchors
    fun characterProfiles(): List<CharacterProfile> = defaultCharacters
}

data class SpatialAnchor(
    val name: String,
    val pan: Float // -1.0f (left earbud) .. 0.0f (center) .. +1.0f (right earbud)
)

data class CharacterProfile(
    val id: String,
    val name: String,
    val job: String,
    val city: String,
    val hobby: String
)

private val defaultAnchors = listOf(
    SpatialAnchor("front door", -0.9f),
    SpatialAnchor("kitchen table", -0.45f),
    SpatialAnchor("window sill", 0.0f),
    SpatialAnchor("bookshelf", 0.45f),
    SpatialAnchor("armchair", 0.9f)
)

private val defaultCharacters = listOf(
    CharacterProfile("ch1", "Kiran", "botanist", "Jaipur", "chess"),
    CharacterProfile("ch2", "Hannah", "architect", "Dublin", "kayaking")
)

data class StoryTemplate(
    val id: String,
    val narrative: String,
    val question: String,
    val expectedKeywords: List<String>,
    val expectedDisplay: String,
    val synonyms: Map<String, List<String>> = emptyMap(),
    val followUpQuestion: String,
    val followUpAnswer: String,
    val levelMin: Int = 1
)

data class CategoryTemplate(
    val id: String,
    val promptName: String,
    val validExamples: Set<String>,
    val alternatePromptName: String? = null,
    val alternateExamples: Set<String> = emptySet()
)

data class QuickCallItem(
    val id: String,
    val ruleName: String,
    val cueWord: String,
    val expectedAnswer: String,
    val acceptedAnswers: List<String>
)

data class RelationalPuzzle(
    val id: String,
    val statement: String,
    val question: String,
    val expectedAnswer: String,
    val levelMin: Int = 1
)
