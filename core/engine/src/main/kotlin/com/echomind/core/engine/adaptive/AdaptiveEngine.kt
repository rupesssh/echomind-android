package com.echomind.core.engine.adaptive

import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.ErrorType
import com.echomind.core.model.SkillDomain
import kotlin.math.max
import kotlin.math.min

/**
 * Progressive difficulty engine targeting the ~80% success sweet spot.
 * Uses hysteresis so ratings climb smoothly without frustrating yo-yo jumps.
 */
class AdaptiveEngine {
    companion object {
        const val MIN_RATING = 1.0f
        const val MAX_RATING = 20.0f
        private const val HIGH_ACCURACY_THRESHOLD = 0.85f
        private const val LOW_ACCURACY_THRESHOLD = 0.68f
        private const val ROLLING_ALPHA = 0.30f
    }

    fun applyAttempt(
        profile: DomainProfile,
        attempt: AttemptRecord
    ): DomainProfile {
        // Protect rating when speech recognizer reported low confidence
        if (!attempt.userOverrodeCorrect && attempt.errorType == ErrorType.ASR_UNCERTAIN) {
            return profile
        }

        val effectiveScore = if (attempt.userOverrodeCorrect) 1.0f else attempt.score
        val newRolling = (1f - ROLLING_ALPHA) * profile.rollingAccuracy + ROLLING_ALPHA * effectiveScore
        val fastBonus = if (attempt.latencyMs in 1..profile.targetLatencyMs) 0.12f else 0f

        var highStreak = profile.consecutiveHighCount
        var lowStreak = profile.consecutiveLowCount
        var rating = profile.rating

        when {
            newRolling >= HIGH_ACCURACY_THRESHOLD && effectiveScore >= 0.80f -> {
                highStreak++
                lowStreak = 0
                if (highStreak >= 2) {
                    rating += 0.35f + fastBonus
                    highStreak = 0
                } else {
                    rating += 0.08f
                }
            }
            newRolling < LOW_ACCURACY_THRESHOLD && effectiveScore < 0.65f -> {
                lowStreak++
                highStreak = 0
                if (lowStreak >= 2) {
                    rating -= 0.30f
                    lowStreak = 0
                }
            }
            else -> {
                highStreak = max(0, highStreak - 1)
                lowStreak = max(0, lowStreak - 1)
                // Gentle positive nudge when consolidating inside the 68-84% sweet spot
                if (effectiveScore >= 0.80f) rating += 0.05f
            }
        }

        val clampedRating = rating.coerceIn(MIN_RATING, MAX_RATING)
        val newTargetLatency = targetLatencyForRating(clampedRating)

        return profile.copy(
            rating = clampedRating,
            rollingAccuracy = newRolling.coerceIn(0f, 1f),
            targetLatencyMs = newTargetLatency,
            consecutiveHighCount = highStreak,
            consecutiveLowCount = lowStreak,
            totalAttempts = profile.totalAttempts + 1,
            lastUpdatedAt = attempt.timestamp
        )
    }

    /**
     * Derives the 5 progressive micro-levers from a domain's continuous rating.
     */
    fun recommendedSpeechRate(rating: Float, userOverride: Float): Float {
        val adaptive = when {
            rating < 4f -> 0.88f
            rating < 8f -> 0.96f
            rating < 13f -> 1.03f
            else -> 1.12f
        }
        return (adaptive * userOverride).coerceIn(0.75f, 1.35f)
    }

    fun recommendedSequenceLength(rating: Float): Int = when {
        rating < 3f -> 3
        rating < 6f -> 4
        rating < 9f -> 5
        rating < 13f -> 6
        rating < 16f -> 7
        else -> 8
    }

    fun recommendedDistractorSec(rating: Float): Int = when {
        rating < 5f -> 3
        rating < 10f -> 6
        rating < 15f -> 10
        else -> 14
    }

    fun targetLatencyForRating(rating: Float): Long =
        max(1600L, min(4200L, (4000L - (rating * 110f).toLong())))

    fun shouldSoftRecheck(lastSessionAtMs: Long, nowMs: Long): Boolean {
        if (lastSessionAtMs <= 0L) return false
        val fourteenDaysMs = 14L * 86_400_000L
        return (nowMs - lastSessionAtMs) >= fourteenDaysMs
    }

    fun weakestDomain(profiles: Map<SkillDomain, DomainProfile>): SkillDomain =
        SkillDomain.entries.minByOrNull { domain ->
            profiles[domain]?.rating ?: 3.0f
        } ?: SkillDomain.WORKING_MEMORY

    fun overallLevel(profiles: Collection<DomainProfile>): Float {
        if (profiles.isEmpty()) return 3.0f
        return profiles.map { it.rating }.average().toFloat()
    }
}
