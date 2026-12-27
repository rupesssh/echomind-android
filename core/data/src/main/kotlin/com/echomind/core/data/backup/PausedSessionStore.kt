package com.echomind.core.data.backup

import android.content.Context
import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.ConfidenceClaim
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.DrillPrompt
import com.echomind.core.model.DrillType
import com.echomind.core.model.ErrorType
import com.echomind.core.model.PlannedBlock
import com.echomind.core.model.SavedSessionSnapshot
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.SessionPlan
import com.echomind.core.model.SkillDomain
import com.echomind.core.model.SpatialAnchor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Local file-backed store (zero Room migration needed) for a single paused session
 * so users can pause, close the app, and resume from the exact prompt later.
 */
class PausedSessionStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "paused_session.json")
    private val _snapshot = MutableStateFlow(loadFromDisk())
    val snapshotFlow: StateFlow<SavedSessionSnapshot?> = _snapshot.asStateFlow()

    fun save(snapshot: SavedSessionSnapshot) {
        runCatching {
            file.writeText(encode(snapshot), Charsets.UTF_8)
        }
        _snapshot.value = snapshot
    }

    fun get(): SavedSessionSnapshot? = _snapshot.value

    fun clear() {
        runCatching { if (file.exists()) file.delete() }
        _snapshot.value = null
    }

    private fun loadFromDisk(): SavedSessionSnapshot? {
        if (!file.exists()) return null
        return runCatching {
            decode(file.readText(Charsets.UTF_8))
        }.onFailure {
            runCatching { file.delete() }
        }.getOrNull()
    }

    companion object {
        fun encode(s: SavedSessionSnapshot): String {
            val root = JSONObject()
            root.put("version", 1)
            root.put("nextBlockIndex", s.nextBlockIndex)
            root.put("nextPromptIndex", s.nextPromptIndex)
            root.put("completedPrompts", s.completedPrompts)
            root.put("elapsedActiveMs", s.elapsedActiveMs)
            root.put("silentCalibrationPass", s.silentCalibrationPass)
            root.put("priorCalibrationCount", s.priorCalibrationCount)
            root.put("savedAtMs", s.savedAtMs)
            root.put("plan", encodePlan(s.plan))
            root.put("attempts", JSONArray().apply { s.attempts.forEach { put(encodeAttempt(it)) } })
            root.put("startProfiles", encodeProfiles(s.startProfiles))
            root.put("currentProfiles", encodeProfiles(s.currentProfiles))
            return root.toString()
        }

        fun decode(json: String): SavedSessionSnapshot {
            val root = JSONObject(json)
            val plan = decodePlan(root.getJSONObject("plan"))
            val attemptsArr = root.optJSONArray("attempts") ?: JSONArray()
            val attempts = buildList {
                for (i in 0 until attemptsArr.length()) {
                    add(decodeAttempt(attemptsArr.getJSONObject(i)))
                }
            }
            return SavedSessionSnapshot(
                plan = plan,
                nextBlockIndex = root.optInt("nextBlockIndex", 0).coerceAtLeast(0),
                nextPromptIndex = root.optInt("nextPromptIndex", 0).coerceAtLeast(0),
                completedPrompts = root.optInt("completedPrompts", 0).coerceAtLeast(0),
                elapsedActiveMs = root.optLong("elapsedActiveMs", 0L).coerceAtLeast(0L),
                attempts = attempts,
                startProfiles = decodeProfiles(root.optJSONObject("startProfiles") ?: JSONObject()),
                currentProfiles = decodeProfiles(root.optJSONObject("currentProfiles") ?: JSONObject()),
                silentCalibrationPass = root.optBoolean("silentCalibrationPass", false),
                priorCalibrationCount = root.optInt("priorCalibrationCount", 0),
                savedAtMs = root.optLong("savedAtMs", System.currentTimeMillis())
            )
        }

        private fun encodePlan(plan: SessionPlan) = JSONObject().apply {
            put("sessionId", plan.sessionId)
            put("durationMin", plan.plannedDuration.minutes)
            put("totalEstimatedSec", plan.totalEstimatedSec)
            put("coachTip", plan.coachTip)
            put("isCalibrationSession", plan.isCalibrationSession)
            put("blocks", JSONArray().apply {
                plan.blocks.forEach { b ->
                    put(JSONObject().apply {
                        put("blockName", b.blockName)
                        put("targetSeconds", b.targetSeconds)
                        put("isResetBreak", b.isResetBreak)
                        if (b.breakMessage != null) put("breakMessage", b.breakMessage)
                        put("prompts", JSONArray().apply { b.prompts.forEach { put(encodePrompt(it)) } })
                    })
                }
            })
        }

        private fun decodePlan(o: JSONObject): SessionPlan {
            val dur = SessionDuration.fromMinutes(o.optInt("durationMin", 10))
            val blocksArr = o.optJSONArray("blocks") ?: JSONArray()
            val blocks = buildList {
                for (i in 0 until blocksArr.length()) {
                    val b = blocksArr.getJSONObject(i)
                    val pArr = b.optJSONArray("prompts") ?: JSONArray()
                    val prompts = buildList {
                        for (j in 0 until pArr.length()) {
                            add(decodePrompt(pArr.getJSONObject(j)))
                        }
                    }
                    add(
                        PlannedBlock(
                            blockName = b.optString("blockName"),
                            targetSeconds = b.optInt("targetSeconds", 60),
                            prompts = prompts,
                            isResetBreak = b.optBoolean("isResetBreak", false),
                            breakMessage = b.optString("breakMessage").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
            return SessionPlan(
                sessionId = o.getString("sessionId"),
                plannedDuration = dur,
                blocks = blocks,
                totalEstimatedSec = o.optInt("totalEstimatedSec", dur.totalSeconds),
                coachTip = o.optString("coachTip"),
                isCalibrationSession = o.optBoolean("isCalibrationSession", false)
            )
        }

        private fun encodePrompt(p: DrillPrompt) = JSONObject().apply {
            put("id", p.id)
            put("drillType", p.drillType.name)
            put("domain", p.domain.name)
            put("spokenInstruction", p.spokenInstruction)
            put("spokenContent", p.spokenContent)
            put("visualCue", p.visualCue)
            put("expectedTokens", JSONArray(p.expectedTokens))
            put("expectedText", p.expectedText)
            put("synonyms", JSONObject().apply {
                p.synonyms.forEach { (k, v) -> put(k, JSONArray(v)) }
            })
            put("forbiddenTokens", JSONArray(p.forbiddenTokens.toList()))
            put("orderedMatters", p.orderedMatters)
            put("isSequence", p.isSequence)
            put("spanLength", p.spanLength)
            if (p.distractorPrompt != null) put("distractorPrompt", p.distractorPrompt)
            put("distractorWaitSec", p.distractorWaitSec)
            if (p.delayedFollowUpQuestion != null) put("delayedFollowUpQuestion", p.delayedFollowUpQuestion)
            if (p.delayedExpectedText != null) put("delayedExpectedText", p.delayedExpectedText)
            put("speechRate", p.speechRate.toDouble())
            put("askConfidenceCheck", p.askConfidenceCheck)
            put("maxListenMs", p.maxListenMs)
            put("coachingHint", p.coachingHint)
            put("minRequiredMatches", p.minRequiredMatches)
            put("isVaultItem", p.isVaultItem)
            if (p.vaultNoteId != null) put("vaultNoteId", p.vaultNoteId)
            put("spatialCues", JSONArray().apply {
                p.spatialCues.forEach { c ->
                    put(JSONObject().apply {
                        put("name", c.name)
                        put("pan", c.pan.toDouble())
                    })
                }
            })
            put("isDelayedCallback", p.isDelayedCallback)
            put("isOptionalFiller", p.isOptionalFiller)
        }

        private fun decodePrompt(o: JSONObject): DrillPrompt {
            val expectedArr = o.optJSONArray("expectedTokens") ?: JSONArray()
            val expected = buildList { for (i in 0 until expectedArr.length()) add(expectedArr.getString(i)) }
            val synObj = o.optJSONObject("synonyms") ?: JSONObject()
            val synonyms = buildMap<String, List<String>> {
                synObj.keys().forEach { k ->
                    val arr = synObj.optJSONArray(k) ?: JSONArray()
                    put(k, buildList { for (i in 0 until arr.length()) add(arr.getString(i)) })
                }
            }
            val forbArr = o.optJSONArray("forbiddenTokens") ?: JSONArray()
            val forbidden = buildSet { for (i in 0 until forbArr.length()) add(forbArr.getString(i)) }
            val spArr = o.optJSONArray("spatialCues") ?: JSONArray()
            val cues = buildList {
                for (i in 0 until spArr.length()) {
                    val c = spArr.getJSONObject(i)
                    add(SpatialAnchor(c.optString("name"), c.optDouble("pan", 0.0).toFloat()))
                }
            }
            return DrillPrompt(
                id = o.getString("id"),
                drillType = runCatching { DrillType.valueOf(o.getString("drillType")) }.getOrDefault(DrillType.ECHO_SPAN),
                domain = runCatching { SkillDomain.valueOf(o.getString("domain")) }.getOrDefault(SkillDomain.WORKING_MEMORY),
                spokenInstruction = o.optString("spokenInstruction"),
                spokenContent = o.optString("spokenContent"),
                visualCue = o.optString("visualCue"),
                expectedTokens = expected,
                expectedText = o.optString("expectedText"),
                synonyms = synonyms,
                forbiddenTokens = forbidden,
                orderedMatters = o.optBoolean("orderedMatters", true),
                isSequence = o.optBoolean("isSequence", false),
                spanLength = o.optInt("spanLength", 0),
                distractorPrompt = o.optString("distractorPrompt").takeIf { it.isNotBlank() },
                distractorWaitSec = o.optInt("distractorWaitSec", 0),
                delayedFollowUpQuestion = o.optString("delayedFollowUpQuestion").takeIf { it.isNotBlank() },
                delayedExpectedText = o.optString("delayedExpectedText").takeIf { it.isNotBlank() },
                speechRate = o.optDouble("speechRate", 1.0).toFloat(),
                askConfidenceCheck = o.optBoolean("askConfidenceCheck", false),
                maxListenMs = o.optLong("maxListenMs", 10_000L),
                coachingHint = o.optString("coachingHint"),
                minRequiredMatches = o.optInt("minRequiredMatches", 0),
                isVaultItem = o.optBoolean("isVaultItem", false),
                vaultNoteId = o.optString("vaultNoteId").takeIf { it.isNotBlank() },
                spatialCues = cues,
                isDelayedCallback = o.optBoolean("isDelayedCallback", false),
                isOptionalFiller = o.optBoolean("isOptionalFiller", false)
            )
        }

        private fun encodeAttempt(a: AttemptRecord) = JSONObject().apply {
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
            put("itemScores", JSONArray().apply { a.itemScores.forEach { put(it.toDouble()) } })
            put("confidenceClaim", a.confidenceClaim.name)
            put("errorType", a.errorType.name)
            put("userOverrodeCorrect", a.userOverrodeCorrect)
            put("timestamp", a.timestamp)
        }

        private fun decodeAttempt(o: JSONObject): AttemptRecord {
            val iArr = o.optJSONArray("itemScores") ?: JSONArray()
            val items = buildList { for (i in 0 until iArr.length()) add(iArr.optDouble(i, 0.0).toFloat()) }
            return AttemptRecord(
                id = o.getString("id"),
                sessionId = o.optString("sessionId"),
                itemId = o.optString("itemId"),
                domain = runCatching { SkillDomain.valueOf(o.getString("domain")) }.getOrDefault(SkillDomain.WORKING_MEMORY),
                drillType = runCatching { DrillType.valueOf(o.getString("drillType")) }.getOrDefault(DrillType.ECHO_SPAN),
                promptSummary = o.optString("promptSummary"),
                expectedSummary = o.optString("expectedSummary"),
                transcript = o.optString("transcript"),
                score = o.optDouble("score", 0.0).toFloat(),
                asrConfidence = o.optDouble("asrConfidence", 0.0).toFloat(),
                latencyMs = o.optLong("latencyMs", 0L),
                serialPositionIdx = o.optInt("serialPositionIdx", -1),
                sequenceLength = o.optInt("sequenceLength", 0),
                itemScores = items,
                confidenceClaim = runCatching { ConfidenceClaim.valueOf(o.optString("confidenceClaim")) }.getOrDefault(ConfidenceClaim.NONE),
                errorType = runCatching { ErrorType.valueOf(o.optString("errorType")) }.getOrDefault(ErrorType.NONE),
                userOverrodeCorrect = o.optBoolean("userOverrodeCorrect", false),
                timestamp = o.optLong("timestamp", 0L)
            )
        }

        private fun encodeProfiles(map: Map<SkillDomain, DomainProfile>) = JSONObject().apply {
            map.forEach { (dom, p) ->
                put(dom.name, JSONObject().apply {
                    put("rating", p.rating.toDouble())
                    put("rollingAccuracy", p.rollingAccuracy.toDouble())
                    put("targetLatencyMs", p.targetLatencyMs)
                    put("consecutiveHighCount", p.consecutiveHighCount)
                    put("consecutiveLowCount", p.consecutiveLowCount)
                    put("totalAttempts", p.totalAttempts)
                    put("lastUpdatedAt", p.lastUpdatedAt)
                })
            }
        }

        private fun decodeProfiles(o: JSONObject): Map<SkillDomain, DomainProfile> = buildMap {
            o.keys().forEach { key ->
                val dom = runCatching { SkillDomain.valueOf(key) }.getOrNull() ?: return@forEach
                val p = o.getJSONObject(key)
                put(
                    dom,
                    DomainProfile(
                        domain = dom,
                        rating = p.optDouble("rating", 3.0).toFloat(),
                        rollingAccuracy = p.optDouble("rollingAccuracy", 0.75).toFloat(),
                        targetLatencyMs = p.optLong("targetLatencyMs", 2800L),
                        consecutiveHighCount = p.optInt("consecutiveHighCount", 0),
                        consecutiveLowCount = p.optInt("consecutiveLowCount", 0),
                        totalAttempts = p.optInt("totalAttempts", 0),
                        lastUpdatedAt = p.optLong("lastUpdatedAt", System.currentTimeMillis())
                    )
                )
            }
        }
    }
}
