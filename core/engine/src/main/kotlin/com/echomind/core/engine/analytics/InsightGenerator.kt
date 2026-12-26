package com.echomind.core.engine.analytics

import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.BenchmarkSnapshot
import com.echomind.core.model.ConfidenceClaim
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.GameSession
import com.echomind.core.model.SerialPositionStats
import com.echomind.core.model.SkillDomain
import kotlin.math.abs

/**
 * Generates plain-English insights, serial position primacy/recency curves,
 * metacognitive calibration scores, and Day 1/14/30 benchmarks — all offline.
 */
class InsightGenerator {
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
     */
    fun computeCalibrationScore(attempts: List<AttemptRecord>): Float? {
        val checked = attempts.filter { it.confidenceClaim != ConfidenceClaim.NONE }
        if (checked.isEmpty()) return null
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
        if (attempts.isEmpty()) return "Great start. Complete a few voice rounds to unlock tailored insights."

        val topGain = levelDeltas.maxByOrNull { it.value }
        val avgAcc = attempts.map { if (it.userOverrodeCorrect) 1f else it.score }.average().toFloat()

        if (serial.sampleCount >= 2 &&
            serial.middleAccuracy + 0.14f < serial.beginningAccuracy &&
            serial.middleAccuracy + 0.14f < serial.endAccuracy
        ) {
            return "You held beginnings and ends well — next session adds gentle chunking for middle items."
        }

        if (calibrationScore != null && calibrationScore < 0.55f) {
            return "Notice your confidence meter: pausing 1 second before answering helps separate sure memories from guesses."
        }

        if (topGain != null && topGain.value >= 0.25f) {
            return "Strong growth in ${topGain.key.displayName} today. Your sessions are smoothly adapting forward."
        }

        return when {
            avgAcc >= 0.86f -> "Sharp accuracy today. Future sessions will gradually introduce richer challenges."
            avgAcc >= 0.68f -> "Right in the steady learning zone — consistent recall builds lasting memory."
            else -> "Good effort today. Upcoming rounds will ease pacing slightly to rebuild effortless flow."
        }
    }

    fun computeBenchmarks(
        sessions: List<GameSession>,
        profiles: List<DomainProfile>
    ): List<BenchmarkSnapshot> {
        val sorted = sessions.sortedBy { it.startedAt }
        if (sorted.isEmpty()) return emptyList()

        val first = sorted.first()
        val firstTime = first.startedAt
        val dayMs = 86_400_000L

        val result = mutableListOf(
            BenchmarkSnapshot(
                label = "Day 1",
                dayOffset = 0,
                overallLevel = profiles.map { it.rating }.average().toFloat().coerceAtLeast(1f) -
                    sessions.sumOf { s -> s.levelDeltas.values.average().takeIf { !it.isNaN() } ?: 0.0 }.toFloat()
                        .coerceAtLeast(0f),
                avgAccuracy = first.avgAccuracy,
                avgLatencyMs = first.avgLatencyMs,
                maxSpan = first.longestSpan
            )
        )

        val day14 = sorted.minByOrNull { abs(((it.startedAt - firstTime) / dayMs) - 14) }
        if (day14 != null && ((day14.startedAt - firstTime) / dayMs) >= 7) {
            result.add(
                BenchmarkSnapshot(
                    label = "Day 14",
                    dayOffset = ((day14.startedAt - firstTime) / dayMs).toInt(),
                    overallLevel = profiles.map { it.rating }.average().toFloat(),
                    avgAccuracy = day14.avgAccuracy,
                    avgLatencyMs = day14.avgLatencyMs,
                    maxSpan = day14.longestSpan
                )
            )
        }

        val day30 = sorted.minByOrNull { abs(((it.startedAt - firstTime) / dayMs) - 30) }
        if (day30 != null && ((day30.startedAt - firstTime) / dayMs) >= 21) {
            result.add(
                BenchmarkSnapshot(
                    label = "Day 30",
                    dayOffset = ((day30.startedAt - firstTime) / dayMs).toInt(),
                    overallLevel = profiles.map { it.rating }.average().toFloat(),
                    avgAccuracy = day30.avgAccuracy,
                    avgLatencyMs = day30.avgLatencyMs,
                    maxSpan = day30.longestSpan
                )
            )
        }

        if (result.size == 1 && sorted.size >= 2) {
            val latest = sorted.last()
            val days = ((latest.startedAt - firstTime) / dayMs).toInt().coerceAtLeast(1)
            result.add(
                BenchmarkSnapshot(
                    label = "Latest",
                    dayOffset = days,
                    overallLevel = profiles.map { it.rating }.average().toFloat(),
                    avgAccuracy = latest.avgAccuracy,
                    avgLatencyMs = latest.avgLatencyMs,
                    maxSpan = latest.longestSpan
                )
            )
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
