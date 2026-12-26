package com.echomind.core.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import java.io.File

/**
 * Checks on-device offline speech pack readiness (Android built-in pack or optional local model folder)
 * and opens Android system settings cleanly so users can install English offline voice data in one tap.
 */
object OfflineVoicePackHelper {
    private const val LOCAL_MODEL_DIR = "offline_models"

    fun hasSystemOnDevicePack(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        } else {
            SpeechRecognizer.isRecognitionAvailable(context)
        }

    fun hasDroppedLocalModelPack(context: Context): Boolean {
        val dir = File(context.filesDir, LOCAL_MODEL_DIR)
        return dir.exists() && dir.listFiles()?.isNotEmpty() == true
    }

    fun localModelDirectory(context: Context): File =
        File(context.filesDir, LOCAL_MODEL_DIR).apply { mkdirs() }

    fun openVoicePackSettings(context: Context) {
        val candidates = listOf(
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = runCatching { context.startActivity(intent) }.isSuccess
            if (launched) return
        }
    }
}
