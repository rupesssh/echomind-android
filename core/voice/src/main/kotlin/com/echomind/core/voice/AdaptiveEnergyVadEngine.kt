package com.echomind.core.voice

import com.echomind.core.model.VadDecision
import com.echomind.core.model.VadEngine
import kotlin.math.max

/**
 * Zero-dependency adaptive on-device Voice Activity Detector.
 * Tracks an exponential noise floor, detects speech onset using RMS + zero-crossing rate,
 * and signals SPEECH_END cleanly after a configurable hangover silence window.
 * Swap cleanly for an ONNX Silero VAD module implementing VadEngine when shipping model weights.
 */
class AdaptiveEnergyVadEngine(
    private val speechThresholdMultiplier: Float = 2.6f,
    private val minSpeechFrames: Int = 3,
    private val hangoverSilenceFrames: Int = 12
) : VadEngine {
    override val engineName: String = "Adaptive Energy VAD"

    private var noiseFloor = 0.015f
    private var inSpeech = false
    private var speechFrames = 0
    private var silenceFrames = 0

    override fun reset() {
        noiseFloor = 0.015f
        inSpeech = false
        speechFrames = 0
        silenceFrames = 0
    }

    override fun processFrame(rms: Float, zeroCrossingRate: Float): VadDecision {
        val safeRms = max(0f, rms)
        val threshold = max(0.03f, noiseFloor * speechThresholdMultiplier)
        val voiceLikeZcr = zeroCrossingRate in 0.015f..0.45f
        val isVoiceFrame = safeRms >= threshold && voiceLikeZcr

        if (!inSpeech) {
            if (isVoiceFrame) {
                speechFrames++
                if (speechFrames >= minSpeechFrames) {
                    inSpeech = true
                    silenceFrames = 0
                    return VadDecision.SPEECH
                }
            } else {
                speechFrames = 0
                noiseFloor = (0.95f * noiseFloor + 0.05f * safeRms).coerceIn(0.005f, 0.12f)
            }
            return VadDecision.SILENCE
        }

        return if (isVoiceFrame) {
            silenceFrames = 0
            VadDecision.SPEECH
        } else {
            silenceFrames++
            if (silenceFrames >= hangoverSilenceFrames) {
                inSpeech = false
                speechFrames = 0
                silenceFrames = 0
                VadDecision.SPEECH_END
            } else {
                VadDecision.SPEECH
            }
        }
    }

    override fun detectSpeechEnd(rmsLevels: FloatArray): Boolean {
        if (rmsLevels.isEmpty()) return false
        reset()
        for (rms in rmsLevels) {
            if (processFrame(rms) == VadDecision.SPEECH_END) return true
        }
        return false
    }
}
