package com.echomind.core.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.ThemePreference
import com.echomind.core.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.echoMindDataStore by preferencesDataStore(name = "echomind_settings")

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_pref")
        val SPEECH_SPEED = floatPreferencesKey("speech_speed")
        val HAPTICS = booleanPreferencesKey("haptics_enabled")
        val AMBIENT_NOISE = booleanPreferencesKey("ambient_noise")
        val REMINDER_ENABLED = booleanPreferencesKey("reminder_enabled")
        val REMINDER_HOUR = intPreferencesKey("reminder_hour")
        val REMINDER_MINUTE = intPreferencesKey("reminder_minute")
        val CALIBRATION_DONE = booleanPreferencesKey("calibration_completed")
        val CALIBRATION_SESSIONS = intPreferencesKey("calibration_sessions")
        val PREFERRED_DURATION = intPreferencesKey("preferred_duration")
        val PREFERRED_VOICE = stringPreferencesKey("preferred_voice_name")
    }

    val settingsFlow: Flow<UserSettings> = context.echoMindDataStore.data.map { p ->
        UserSettings(
            themePreference = p[Keys.THEME]?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() }
                ?: ThemePreference.SYSTEM,
            speechSpeedMultiplier = p[Keys.SPEECH_SPEED] ?: 1.0f,
            hapticsEnabled = p[Keys.HAPTICS] ?: true,
            ambientNoiseEnabled = p[Keys.AMBIENT_NOISE] ?: false,
            reminderEnabled = p[Keys.REMINDER_ENABLED] ?: false,
            reminderHour = p[Keys.REMINDER_HOUR] ?: 8,
            reminderMinute = p[Keys.REMINDER_MINUTE] ?: 0,
            calibrationCompleted = p[Keys.CALIBRATION_DONE] ?: false,
            calibrationSessionsCompleted = p[Keys.CALIBRATION_SESSIONS] ?: 0,
            preferredDuration = SessionDuration.fromMinutes(p[Keys.PREFERRED_DURATION]),
            preferredVoiceName = p[Keys.PREFERRED_VOICE]
        )
    }

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        context.echoMindDataStore.edit { p ->
            val current = UserSettings(
                themePreference = p[Keys.THEME]?.let { runCatching { ThemePreference.valueOf(it) }.getOrNull() }
                    ?: ThemePreference.SYSTEM,
                speechSpeedMultiplier = p[Keys.SPEECH_SPEED] ?: 1.0f,
                hapticsEnabled = p[Keys.HAPTICS] ?: true,
                ambientNoiseEnabled = p[Keys.AMBIENT_NOISE] ?: false,
                reminderEnabled = p[Keys.REMINDER_ENABLED] ?: false,
                reminderHour = p[Keys.REMINDER_HOUR] ?: 8,
                reminderMinute = p[Keys.REMINDER_MINUTE] ?: 0,
                calibrationCompleted = p[Keys.CALIBRATION_DONE] ?: false,
                calibrationSessionsCompleted = p[Keys.CALIBRATION_SESSIONS] ?: 0,
                preferredDuration = SessionDuration.fromMinutes(p[Keys.PREFERRED_DURATION]),
                preferredVoiceName = p[Keys.PREFERRED_VOICE]
            )
            val next = transform(current)
            p[Keys.THEME] = next.themePreference.name
            p[Keys.SPEECH_SPEED] = next.speechSpeedMultiplier
            p[Keys.HAPTICS] = next.hapticsEnabled
            p[Keys.AMBIENT_NOISE] = next.ambientNoiseEnabled
            p[Keys.REMINDER_ENABLED] = next.reminderEnabled
            p[Keys.REMINDER_HOUR] = next.reminderHour
            p[Keys.REMINDER_MINUTE] = next.reminderMinute
            p[Keys.CALIBRATION_DONE] = next.calibrationCompleted
            p[Keys.CALIBRATION_SESSIONS] = next.calibrationSessionsCompleted
            p[Keys.PREFERRED_DURATION] = next.preferredDuration.minutes
            if (next.preferredVoiceName.isNullOrBlank()) {
                p.remove(Keys.PREFERRED_VOICE)
            } else {
                p[Keys.PREFERRED_VOICE] = next.preferredVoiceName!!
            }
        }
    }

    suspend fun clear() {
        context.echoMindDataStore.edit { it.clear() }
    }
}
