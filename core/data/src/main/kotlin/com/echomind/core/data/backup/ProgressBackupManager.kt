package com.echomind.core.data.backup

import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.ConfidenceClaim
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.DrillType
import com.echomind.core.model.ErrorType
import com.echomind.core.model.FsrsCardState
import com.echomind.core.model.GameSession
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.SkillDomain
import com.echomind.core.model.ThemePreference
import com.echomind.core.model.UserSettings
import com.echomind.core.model.VaultNote
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val settings: UserSettings,
    val profiles: List<DomainProfile>,
    val vaultNotes: List<VaultNote>,
    val sessions: List<GameSession>,
    val attempts: List<AttemptRecord>
)

/**
 * Pure Android org.json offline backup/restore manager so users can export their entire
 * progress, Vault notes, and settings to a file and import it on any new device.
 */
object ProgressBackupManager {
    private const val BACKUP_VERSION = 1

    fun encode(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("app", "EchoMind")
        root.put("version", BACKUP_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        // Settings
        val s = payload.settings
        root.put("settings", JSONObject().apply {
            put("themePreference", s.themePreference.name)
            put("speechSpeedMultiplier", s.speechSpeedMultiplier.toDouble())
            put("hapticsEnabled", s.hapticsEnabled)
            put("ambientNoiseEnabled", s.ambientNoiseEnabled)
            put("reminderEnabled", s.reminderEnabled)
            put("reminderHour", s.reminderHour)
            put("reminderMinute", s.reminderMinute)
            put("calibrationCompleted", s.calibrationCompleted)
            put("calibrationSessionsCompleted", s.calibrationSessionsCompleted)
            put("preferredDuration", s.preferredDuration.minutes)
            if (s.preferredVoiceName != null) put("preferredVoiceName", s.preferredVoiceName)
        })

        // Domain profiles
        val profArr = JSONArray()
        payload.profiles.forEach { p ->
            profArr.put(JSONObject().apply {
                put("domain", p.domain.name)
                put("rating", p.rating.toDouble())
                put("rollingAccuracy", p.rollingAccuracy.toDouble())
                put("targetLatencyMs", p.targetLatencyMs)
                put("consecutiveHighCount", p.consecutiveHighCount)
                put("consecutiveLowCount", p.consecutiveLowCount)
                put("totalAttempts", p.totalAttempts)
                put("lastUpdatedAt", p.lastUpdatedAt)
            })
        }
        root.put("profiles", profArr)

        // Vault notes + FSRS states
        val notesArr = JSONArray()
        payload.vaultNotes.forEach { n ->
            notesArr.put(JSONObject().apply {
                put("id", n.id)
                put("title", n.title)
                put("answerText", n.answerText)
                put("cueHint", n.cueHint)
                put("createdAt", n.createdAt)
                n.fsrsState?.let { f ->
                    put("fsrs", JSONObject().apply {
                        put("stability", f.stability.toDouble())
                        put("difficulty", f.difficulty.toDouble())
                        put("elapsedDays", f.elapsedDays)
                        put("scheduledDays", f.scheduledDays)
                        put("reps", f.reps)
                        put("lapses", f.lapses)
                        put("dueAt", f.dueAt)
                    })
                }
            })
        }
        root.put("vaultNotes", notesArr)

        // Sessions
        val sessArr = JSONArray()
        payload.sessions.forEach { gs ->
            sessArr.put(JSONObject().apply {
                put("id", gs.id)
                put("plannedDurationMin", gs.plannedDurationMin)
                put("actualDurationSec", gs.actualDurationSec)
                put("avgAccuracy", gs.avgAccuracy.toDouble())
                put("avgLatencyMs", gs.avgLatencyMs)
                put("longestSpan", gs.longestSpan)
                if (gs.calibrationScore != null) put("calibrationScore", gs.calibrationScore!!.toDouble())
                val deltasObj = JSONObject()
                gs.levelDeltas.forEach { (k, v) -> deltasObj.put(k.name, v.toDouble()) }
                put("levelDeltas", deltasObj)
                put("insightText", gs.insightText)
                put("coachTip", gs.coachTip)
                put("isCalibrationSession", gs.isCalibrationSession)
                put("startedAt", gs.startedAt)
                put("endedAt", gs.endedAt)
            })
        }
        root.put("sessions", sessArr)

        // Attempts
        val attArr = JSONArray()
        payload.attempts.forEach { a ->
            attArr.put(JSONObject().apply {
                put("id", a.id)
                put("sessionId", a.sessionId)
                put("itemId", a.itemId)
                put("domain", a.domain.name)
                put("drillType", a.drillType.name)
                put("promptSummary", a.promptSummary)
                put("expectedSummary", a.expectedSummary)
                put("transcript", a.transcript)
                put("score", a.score.toDouble())
                put("asrConfidence", a.asrConfidence.toDouble())
                put("latencyMs", a.latencyMs)
                put("serialPositionIdx", a.serialPositionIdx)
                put("sequenceLength", a.sequenceLength)
                val itemsArr = JSONArray()
                a.itemScores.forEach { itemsArr.put(it.toDouble()) }
                put("itemScores", itemsArr)
                put("confidenceClaim", a.confidenceClaim.name)
                put("errorType", a.errorType.name)
                put("userOverrodeCorrect", a.userOverrodeCorrect)
                put("timestamp", a.timestamp)
            })
        }
        root.put("attempts", attArr)

        return root.toString(2)
    }

    fun decode(json: String): BackupPayload {
        val root = JSONObject(json)
        require(root.optString("app") == "EchoMind") { "Not a valid EchoMind backup file." }

        val sObj = root.optJSONObject("settings") ?: JSONObject()
        val settings = UserSettings(
            themePreference = sObj.optString("themePreference").let {
                runCatching { ThemePreference.valueOf(it) }.getOrDefault(ThemePreference.SYSTEM)
            },
            speechSpeedMultiplier = sObj.optDouble("speechSpeedMultiplier", 1.0).toFloat().coerceIn(0.85f, 1.25f),
            hapticsEnabled = sObj.optBoolean("hapticsEnabled", true),
            ambientNoiseEnabled = sObj.optBoolean("ambientNoiseEnabled", false),
            reminderEnabled = sObj.optBoolean("reminderEnabled", false),
            reminderHour = sObj.optInt("reminderHour", 8).coerceIn(0, 23),
            reminderMinute = sObj.optInt("reminderMinute", 0).coerceIn(0, 59),
            calibrationCompleted = sObj.optBoolean("calibrationCompleted", false),
            calibrationSessionsCompleted = sObj.optInt("calibrationSessionsCompleted", 0),
            preferredDuration = SessionDuration.fromMinutes(sObj.optInt("preferredDuration", 10)),
            preferredVoiceName = sObj.optString("preferredVoiceName").takeIf { it.isNotBlank() }
        )

        val profiles = mutableListOf<DomainProfile>()
        val profArr = root.optJSONArray("profiles") ?: JSONArray()
        for (i in 0 until profArr.length()) {
            val o = profArr.getJSONObject(i)
            val dom = runCatching { SkillDomain.valueOf(o.getString("domain")) }.getOrNull() ?: continue
            profiles.add(
                DomainProfile(
                    domain = dom,
                    rating = o.optDouble("rating", 3.0).toFloat().coerceIn(1f, 20f),
                    rollingAccuracy = o.optDouble("rollingAccuracy", 0.75).toFloat().coerceIn(0f, 1f),
                    targetLatencyMs = o.optLong("targetLatencyMs", 2800L),
                    consecutiveHighCount = o.optInt("consecutiveHighCount", 0),
                    consecutiveLowCount = o.optInt("consecutiveLowCount", 0),
                    totalAttempts = o.optInt("totalAttempts", 0),
                    lastUpdatedAt = o.optLong("lastUpdatedAt", System.currentTimeMillis())
                )
            )
        }

        val notes = mutableListOf<VaultNote>()
        val notesArr = root.optJSONArray("vaultNotes") ?: JSONArray()
        for (i in 0 until notesArr.length()) {
            val o = notesArr.getJSONObject(i)
            val id = o.getString("id")
            val fsrsObj = o.optJSONObject("fsrs")
            val fsrs = fsrsObj?.let { f ->
                FsrsCardState(
                    itemId = id,
                    stability = f.optDouble("stability", 1.0).toFloat(),
                    difficulty = f.optDouble("difficulty", 5.0).toFloat(),
                    elapsedDays = f.optInt("elapsedDays", 0),
                    scheduledDays = f.optInt("scheduledDays", 1),
                    reps = f.optInt("reps", 0),
                    lapses = f.optInt("lapses", 0),
                    dueAt = f.optLong("dueAt", 0L)
                )
            }
            notes.add(
                VaultNote(
                    id = id,
                    title = o.optString("title"),
                    answerText = o.optString("answerText"),
                    cueHint = o.optString("cueHint"),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    fsrsState = fsrs
                )
            )
        }

        val sessions = mutableListOf<GameSession>()
        val sessArr = root.optJSONArray("sessions") ?: JSONArray()
        for (i in 0 until sessArr.length()) {
            val o = sessArr.getJSONObject(i)
            val deltas = mutableMapOf<SkillDomain, Float>()
            val dObj = o.optJSONObject("levelDeltas")
            dObj?.keys()?.forEach { key ->
                runCatching { SkillDomain.valueOf(key) }.getOrNull()?.let { dom ->
                    deltas[dom] = dObj.optDouble(key, 0.0).toFloat()
                }
            }
            sessions.add(
                GameSession(
                    id = o.getString("id"),
                    plannedDurationMin = o.optInt("plannedDurationMin", 10),
                    actualDurationSec = o.optInt("actualDurationSec", 0),
                    avgAccuracy = o.optDouble("avgAccuracy", 0.0).toFloat(),
                    avgLatencyMs = o.optLong("avgLatencyMs", 0L),
                    longestSpan = o.optInt("longestSpan", 0),
                    calibrationScore = if (o.has("calibrationScore")) o.optDouble("calibrationScore").toFloat() else null,
                    levelDeltas = deltas,
                    insightText = o.optString("insightText"),
                    coachTip = o.optString("coachTip"),
                    isCalibrationSession = o.optBoolean("isCalibrationSession", false),
                    startedAt = o.optLong("startedAt", 0L),
                    endedAt = o.optLong("endedAt", 0L)
                )
            )
        }

        val attempts = mutableListOf<AttemptRecord>()
        val attArr = root.optJSONArray("attempts") ?: JSONArray()
        for (i in 0 until attArr.length()) {
            val o = attArr.getJSONObject(i)
            val dom = runCatching { SkillDomain.valueOf(o.getString("domain")) }.getOrNull() ?: continue
            val drill = runCatching { DrillType.valueOf(o.getString("drillType")) }.getOrNull() ?: continue
            val items = mutableListOf<Float>()
            val iArr = o.optJSONArray("itemScores")
            if (iArr != null) {
                for (j in 0 until iArr.length()) items.add(iArr.optDouble(j, 0.0).toFloat())
            }
            attempts.add(
                AttemptRecord(
                    id = o.getString("id"),
                    sessionId = o.optString("sessionId"),
                    itemId = o.optString("itemId"),
                    domain = dom,
                    drillType = drill,
                    promptSummary = o.optString("promptSummary"),
                    expectedSummary = o.optString("expectedSummary"),
                    transcript = o.optString("transcript"),
                    score = o.optDouble("score", 0.0).toFloat(),
                    asrConfidence = o.optDouble("asrConfidence", 0.0).toFloat(),
                    latencyMs = o.optLong("latencyMs", 0L),
                    serialPositionIdx = o.optInt("serialPositionIdx", -1),
                    sequenceLength = o.optInt("sequenceLength", 0),
                    itemScores = items,
                    confidenceClaim = runCatching { ConfidenceClaim.valueOf(o.optString("confidenceClaim")) }
                        .getOrDefault(ConfidenceClaim.NONE),
                    errorType = runCatching { ErrorType.valueOf(o.optString("errorType")) }
                        .getOrDefault(ErrorType.NONE),
                    userOverrodeCorrect = o.optBoolean("userOverrodeCorrect", false),
                    timestamp = o.optLong("timestamp", 0L)
                )
            )
        }

        return BackupPayload(settings, profiles, notes, sessions, attempts)
    }
}
