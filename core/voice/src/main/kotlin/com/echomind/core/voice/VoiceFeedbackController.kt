package com.echomind.core.voice

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Minimal calm chimes and subtle haptic feedback for eyes-free sessions.
 */
class VoiceFeedbackController(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val toneGenerator: ToneGenerator? = runCatching {
        ToneGenerator(AudioManager.STREAM_MUSIC, 38)
    }.getOrNull()

    fun cueListening(hapticsEnabled: Boolean) {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 85) }
        if (hapticsEnabled) vibrate(longArrayOf(0, 22))
    }

    fun cueCorrect(hapticsEnabled: Boolean) {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_ACK, 120) }
        if (hapticsEnabled) vibrate(longArrayOf(0, 30, 40, 30))
    }

    fun cueRetry(hapticsEnabled: Boolean) {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_NACK, 140) }
        if (hapticsEnabled) vibrate(longArrayOf(0, 55))
    }

    fun cueBreathReset(hapticsEnabled: Boolean) {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_SUP_PIP, 180) }
        if (hapticsEnabled) vibrate(longArrayOf(0, 40, 60, 40))
    }

    private fun vibrate(pattern: LongArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }

    fun release() {
        runCatching { toneGenerator?.release() }
    }
}
