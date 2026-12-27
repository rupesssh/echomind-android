package com.echomind.core.engine.analytics

import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.BenchmarkSnapshot
import com.echomind.core.model.ConfidenceClaim
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.ErrorType
import com.echomind.core.model.GameSession
import com.echomind.core.model.SerialPositionStats
import com.echomind.core.model.SkillDomain
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Generates plain-English insights, difficulty-adjusted Mastery Index scores,
 * fair same-skill comparisons, serial position curves, metacognitive calibration
 * (with minimum sample guardrails), and Day 1 / 14 / 30 benchmarks — all offline.
 */
class InsightGenerator {
    companion object {
        const val MIN_CONFIDENCE_SAMPLES = 4
    }

    /**
     * Difficulty-adjusted Mastery Index (0–100) for a single session.
     * Weights raw accuracy by actual challenge (sequence length, latency speed, and session rating),
     * so 80% on harder drills scores higher than 80% on easy warm-up drills.
     */
    fun computeSessionMasteryIndex(
        session: GameSession,
        sessionAttempts: List<AttemptRecord>
    ): Int {
        val valid = sessionAttempts.filter {
            it.userOverrodeCorrect || it.errorType != ErrorType.ASR_UNCERTAIN
        }
        if (valid.isEmpty()) return (session.avgAccuracy * 65f).roundToInt().coerceIn(0, 100)

        val avgAcc = valid.map { if (it.userOverrodeCorrect) 1f else it.score }.average().toFloat()
        val avgSpan = valid.map { it.sequenceLength }.filter { it > 0 }.average().takeIf { !it.isNaN() }?.toFloat() ?: 3.5f
        val distinctDomains = valid.map { it.domain }.distinct().size
        val levelBonus = ((session.levelDeltas.values.average().takeIf { !it.isNaN() } ?: 0.0).toFloat() * 4f).coerceIn(-4f, 8f)

        // Normalized challenge multiplier: ~0.78 on easy 3-item drills -> ~1.18 on hard 7+ item multi-domain drills
        val spanFactor = ((avgSpan - 3f) / 5f).coerceIn(0f, 1f) * 0.25f
        val breadthFactor = ((distinctDomains - 1).coerceAtLeast(0) / 5f) * 0.15f
        val challengeWeight = (0.78f + spanFactor + breadthFactor).coerceIn(0.75f, 1.20f)
        val raw = (avgAcc * 100f * challengeWeight) + levelBonus
        return raw.roundToInt().coerceIn(0, 100)
    }

    /**
     * Fair same-skill accuracy delta comparing ONLY skill domains tested in BOTH sessions.
     * Returns Pair(earlierPct, recentPct) for shared skills, or null if no skills overlap.
     */
    fun computeSharedDomainComparison(
        earlierAttempts: List<AttemptRecord>,
        recentAttempts: List<AttemptRecord>
    ): Pair<Int, Int>? {
        val validEarly = earlierAttempts.filter { it.userOverrodeCorrect || it.errorType != ErrorType.ASR_UNCERTAIN }
        val validRecent = recentAttempts.filter { it.userOverrodeCorrect || it.errorType != ErrorType.ASR_UNCERTAIN }
        val earlyByDomain = validEarly.groupBy { it.domain }
        val recentByDomain = validRecent.groupBy { it.domain }
        val shared = earlyByDomain.keys.intersect(recentByDomain.keys)
        if (shared.isEmpty()) return null

        val earlyAvg = shared.map { d ->
            earlyByDomain[d]!!.map { if (it.userOverrodeCorrect) 1f else it.score }.average()
        }.average()
        val recentAvg = shared.map { d ->
            recentByDomain[d]!!.map { if (it.userOverrodeCorrect) 1f else it.score }.average()
        }.average()

        return (earlyAvg * 100).roundToInt() to (recentAvg * 100).roundToInt()
    }

    fun computeSerialPosition(attempts: List<AttemptRecord>): SerialPositionStats {
        val seqAttempts = attempts.filter { it.itemScores.size >= 3 }
        if (seqAttempts.isEmpty()) return SerialPositionStats()

        var begSum = 0f
        var midSum = 0f
        var endSum = 0f
        var begCount = 0
        var midCount = 0
        var endCount = 0

        for (att in seqAttempts) {
            val n = att.itemScores.size
            begSum += att.itemScores[0]; begCount++
            endSum += att.itemScores[n - 1]; endCount++
            for (i in 1 until n - 1) {
                midSum += att.itemScores[i]; midCount++
            }
        }

        return SerialPositionStats(
            beginningAccuracy = if (begCount > 0) begSum / begCount else 0f,
            middleAccuracy = if (midCount > 0) midSum / midCount else 0f,
            endAccuracy = if (endCount > 0) endSum / endCount else 0f,
            sampleCount = seqAttempts.size
        )
    }

    /**
     * Measures feeling-of-knowing calibration: SURE+right or GUESS+wrong are well-calibrated.
     * Requires [MIN_CONFIDENCE_SAMPLES] rated answers before surfacing so Day 1 isn't noisy.
     */
    fun computeCalibrationScore(
        attempts: List<AttemptRecord>,
        enforceMinSamples: Boolean = false
    ): Float? {
        val checked = attempts.filter { it.confidenceClaim != ConfidenceClaim.NONE }
        if (checked.isEmpty()) return null
        if (enforceMinSamples && checked.size < MIN_CONFIDENCE_SAMPLES) return null
        val aligned = checked.count { att ->
            val isCorrect = att.userOverrodeCorrect || att.score >= 0.80f
            (att.confidenceClaim == ConfidenceClaim.SURE && isCorrect) ||
                (att.confidenceClaim == ConfidenceClaim.GUESS && !isCorrect)
        }
        return aligned.toFloat() / checked.size
    }

    fun generateSessionInsight(
        attempts: List<AttemptRecord>,
        serial: SerialPositionStats,
        levelDeltas: Map<SkillDomain, Float>,
        calibrationScore: Float?
    ): String {
        val valid = attempts.filter { it.userOverrodeCorrect || it.errorType != ErrorType.ASR_UNCERTAIN }
        if (valid.isEmpty()) return "Great start. Complete a few voice rounds to unlock tailored insights."

        val topGain = levelDeltas.maxByOrNull { it.value }
        val avgAcc = valid.map { if (it.userOverrodeCorrect) 1f else it.score }.average().toFloat()
        val confSamples = valid.count { it.confidenceClaim != ConfidenceClaim.NONE }

        if (serial.sampleCount >= 2 &&
            serial.middleAccuracy + 0.14f < serial.beginningAccuracy &&
            serial.middleAccuracy + 0.14f < serial.endAccuracy
        ) {
            return "You held beginnings and ends well — next session adds gentle chunking for middle items."
        }

        if (confSamples >= MIN_CONFIDENCE_SAMPLES && calibrationScore != null && calibrationScore < 0.55f) {
            return "Notice your confidence meter: pausing 1 second before answering helps separate sure memories from guesses."
        }

        if (topGain != null && topGain.value >= 0.15f) {
            return "Steady growth in ${topGain.key.displayName} today. Difficulty is smoothly stepping forward."
        }

        return when {
            avgAcc >= 0.85f -> "Strong accuracy today. Upcoming sessions will nudge pace and length slightly."
            avgAcc >= 0.68f -> "Right in the steady learning zone — consistent recall builds lasting memory."
            else -> "Good effort today. Next session will ease pacing gently to keep you in flow."
        }
    }

    fun computeBenchmarks(
        sessions: List<GameSession>,
        profiles: List<DomainProfile>,
        attempts: List<AttemptRecord> = emptyList()
    ): List<BenchmarkSnapshot> {
        val sorted = sessions.sortedBy { it.startedAt }
        if (sorted.isEmpty()) return emptyList()

        val attemptsBySession = attempts.groupBy { it.sessionId }
        val first = sorted.first()
        val firstTime = first.startedAt
        val dayMs = 86_400_000L

        fun delayedScoreFor(sessionId: String): Float? {
            val dr = attemptsBySession[sessionId].orEmpty()
                .filter { it.domain == SkillDomain.DELAYED_RECALL && (it.userOverrodeCorrect || it.errorType != ErrorType.ASR_UNCERTAIN) }
            if (dr.isEmpty()) return null
            return dr.map { if (it.userOverrodeCorrect) 1f else it.score }.average().toFloat()
        }

        fun snapshotFor(label: String, session: GameSession, overallLvl: Float): BenchmarkSnapshot {
            val sAtt = attemptsBySession[session.id].orEmpty()
            return BenchmarkSnapshot(
                label = label,
                dayOffset = ((session.startedAt - firstTime) / dayMs).toInt().coerceAtLeast(0),
                overallLevel = overallLvl,
                avgAccuracy = session.avgAccuracy,
                avgLatencyMs = session.avgLatencyMs,
                maxSpan = session.longestSpan,
                masteryIndex = computeSessionMasteryIndex(session, sAtt),
                delayedRecallScore = delayedScoreFor(session.id)
            )
        }

        val currentAvgLvl = if (profiles.isEmpty()) 3f else profiles.map { it.rating }.average().toFloat()
        val day1Lvl = (currentAvgLvl - sorted.sumOf { s ->
            s.levelDeltas.values.average().takeIf { !it.isNaN() } ?: 0.0
        }.toFloat()).coerceAtLeast(1f)

        val result = mutableListOf(snapshotFor("Day 1", first, day1Lvl))

        val day14 = sorted.minByOrNull { abs(((it.startedAt - firstTime) / dayMs) - 14) }
        if (day14 != null && ((day14.startedAt - firstTime) / dayMs) >= 7) {
            result.add(snapshotFor("Day 14", day14, currentAvgLvl))
        }

        val day30 = sorted.minByOrNull { abs(((it.startedAt - firstTime) / dayMs) - 30) }
        if (day30 != null && ((day30.startedAt - firstTime) / dayMs) >= 21) {
            result.add(snapshotFor("Day 30", day30, currentAvgLvl))
        }

        if (result.size == 1 && sorted.size >= 2) {
            result.add(snapshotFor("Latest", sorted.last(), currentAvgLvl))
        }

        return result
    }

    fun computeStreakDays(sessions: List<GameSession>, nowMs: Long = System.currentTimeMillis()): Int {
        if (sessions.isEmpty()) return 0
        val dayMs = 86_400_000L
        val uniqueDays = sessions.map { it.startedAt / dayMs }.distinct().sortedDescending()
        val today = nowMs / dayMs
        // Allow 1-day grace freeze
        if (today - uniqueDays.first() > 2) return 0
        var streak = 1
        for (i in 0 until uniqueDays.size - 1) {
            val gap = uniqueDays[i] - uniqueDays[i + 1]
            if (gap <= 2) streak++ else break
        }
        return streak
    }
}
