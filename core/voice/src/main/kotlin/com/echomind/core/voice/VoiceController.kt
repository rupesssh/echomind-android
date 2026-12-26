package com.echomind.core.voice

import com.echomind.core.model.AsrEngine
import com.echomind.core.model.AsrResult
import com.echomind.core.model.SpatialAnchor
import com.echomind.core.model.TtsEngine
import com.echomind.core.model.TtsVoiceInfo
import com.echomind.core.model.VadEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates half-duplex voice turns (speak -> guard tail -> chime -> listen),
 * curated natural voice selection, gentle ambient brown-noise focus mode, and stereo spatial chimes.
 */
@Singleton
class VoiceController @Inject constructor(
    private val asrEngine: AsrEngine,
    private val ttsEngine: TtsEngine,
    private val vadEngine: VadEngine,
    private val feedback: VoiceFeedbackController,
    private val ambientSpatial: AmbientAndSpatialAudioEngine
) {
    val isTtsReady: StateFlow<Boolean> get() = ttsEngine.isReady
    val availableVoices: StateFlow<List<TtsVoiceInfo>> get() = ttsEngine.availableVoices
    val selectedVoiceId: StateFlow<String?> get() = ttsEngine.selectedVoiceId

    val isOfflineAsrAvailable: Boolean get() = asrEngine.isOfflineAvailable
    val asrEngineName: String get() = asrEngine.engineName
    val vadEngineName: String get() = vadEngine.engineName

    fun selectVoice(voiceId: String?) = ttsEngine.selectVoice(voiceId)

    fun observePartialTranscript(): Flow<String> = asrEngine.observePartial()
    fun observeListeningActive(): Flow<Boolean> = asrEngine.observeListeningActive()

    fun startAmbientNoise() = ambientSpatial.startAmbientNoise()
    fun stopAmbientNoise() = ambientSpatial.stopAmbientNoise()

    suspend fun playSpatialCues(cues: List<SpatialAnchor>) {
        if (cues.isEmpty()) return
        cues.forEachIndexed { idx, anchor ->
            val pitchHz = 440f + idx * 70f
            ambientSpatial.playSpatialAnchorChime(pan = anchor.pan, freqHz = pitchHz, durationMs = 170)
            delay(110L)
        }
    }

    suspend fun speak(text: String, rate: Float = 0.94f, pitch: Float = 0.96f) {
        ttsEngine.speak(text, rate = rate, pitch = pitch)
    }

    suspend fun listen(maxListenMs: Long, hapticsEnabled: Boolean): AsrResult {
        vadEngine.reset()
        delay(220L)
        feedback.cueListening(hapticsEnabled)
        delay(180L)
        return asrEngine.listenOnce(maxListenMs = maxListenMs, preferOffline = true)
    }

    fun cueCorrect(hapticsEnabled: Boolean) = feedback.cueCorrect(hapticsEnabled)
    fun cueRetry(hapticsEnabled: Boolean) = feedback.cueRetry(hapticsEnabled)
    fun cueBreathReset(hapticsEnabled: Boolean) = feedback.cueBreathReset(hapticsEnabled)

    fun stopAll() {
        asrEngine.cancel()
        ttsEngine.stop()
        ambientSpatial.stopAmbientNoise()
    }
}
