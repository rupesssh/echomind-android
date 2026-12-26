package com.echomind.core.engine.calibrator

import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.SkillDomain
import kotlin.math.max
import kotlin.math.min

/**
 * Automatic first-run level detector.
 * Computes an independent starting rating (Lv 1..20) per skill domain from a short 2.5-min calibration workout.
 */
class LevelCalibrator {
    fun computeInitialProfiles(
        attempts: List<AttemptRecord>,
        nowMs: Long = System.currentTimeMillis()
    ): List<DomainProfile> {
        val avgGlobalScore = if (attempts.isEmpty()) {
            0.70f
        } else {
            attempts.map { if (it.userOverrodeCorrect) 1f else it.score }.average().toFloat()
        }

        val maxCorrectSpan = attempts
            .filter { it.sequenceLength > 0 && (it.score >= 0.8f || it.userOverrodeCorrect) }
            .maxOfOrNull { it.sequenceLength } ?: 3

        val baseGlobalRating = scoreToRating(avgGlobalScore, maxCorrectSpan)

        return SkillDomain.entries.map { domain ->
            val domainAttempts = attempts.filter { it.domain == domain }
            val rating = if (domainAttempts.isEmpty()) {
                baseGlobalRating
            } else {
                val domScore = domainAttempts.map {
                    if (it.userOverrodeCorrect) 1f else it.score
                }.average().toFloat()
                val domSpan = domainAttempts.maxOfOrNull { it.sequenceLength } ?: maxCorrectSpan
                val blended = 0.7f * scoreToRating(domScore, domSpan) + 0.3f * baseGlobalRating
                blended.coerceIn(1.5f, 12.0f)
            }
            val rolling = if (domainAttempts.isEmpty()) avgGlobalScore else {
                domainAttempts.map { if (it.userOverrodeCorrect) 1f else it.score }.average().toFloat()
            }
            DomainProfile(
                domain = domain,
                rating = rating,
                rollingAccuracy = rolling.coerceIn(0.35f, 0.98f),
                targetLatencyMs = max(1800L, min(4000L, (3900L - rating * 100f).toLong())),
                totalAttempts = domainAttempts.size,
                lastUpdatedAt = nowMs
            )
        }
    }

    private fun scoreToRating(avgScore: Float, maxSpan: Int): Float {
        val spanComponent = ((maxSpan - 2) * 1.45f).coerceIn(1.0f, 8.5f)
        val accuracyOffset = (avgScore - 0.50f) * 6.0f
        return (spanComponent + accuracyOffset).coerceIn(1.5f, 11.5f)
    }
}
