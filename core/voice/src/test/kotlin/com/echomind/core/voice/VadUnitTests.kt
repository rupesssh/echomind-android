package com.echomind.core.voice

import com.echomind.core.model.VadDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VadUnitTests {

    @Test
    fun adaptiveVadDetectsSpeechAndHangoverEndOfSpeech() {
        val vad = AdaptiveEnergyVadEngine(
            speechThresholdMultiplier = 2.0f,
            minSpeechFrames = 2,
            hangoverSilenceFrames = 3
        )

        // Quiet ambient floor
        assertEquals(VadDecision.SILENCE, vad.processFrame(0.01f, 0.08f))
        assertEquals(VadDecision.SILENCE, vad.processFrame(0.01f, 0.08f))

        // Speech onset
        vad.processFrame(0.18f, 0.12f)
        assertEquals(VadDecision.SPEECH, vad.processFrame(0.20f, 0.12f))

        // Brief pause stays in SPEECH during hangover
        assertEquals(VadDecision.SPEECH, vad.processFrame(0.01f, 0.05f))
        assertEquals(VadDecision.SPEECH, vad.processFrame(0.01f, 0.05f))
        // Hangover expires -> SPEECH_END
        assertEquals(VadDecision.SPEECH_END, vad.processFrame(0.01f, 0.05f))
    }

    @Test
    fun detectSpeechEndReturnsFalseOnPureSilence() {
        val vad = AdaptiveEnergyVadEngine()
        assertFalse(vad.detectSpeechEnd(FloatArray(20) { 0.005f }))
    }

    @Test
    fun detectSpeechEndReturnsTrueAfterSpokenBurst() {
        val vad = AdaptiveEnergyVadEngine(minSpeechFrames = 2, hangoverSilenceFrames = 4)
        val signal = FloatArray(5) { 0.01f } + FloatArray(6) { 0.22f } + FloatArray(6) { 0.01f }
        assertTrue(vad.detectSpeechEnd(signal))
    }
}
