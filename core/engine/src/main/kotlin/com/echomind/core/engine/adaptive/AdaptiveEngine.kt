package com.echomind.core.engine.adaptive

import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.ErrorType
import com.echomind.core.model.SkillDomain
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Progressive continuous-spectrum difficulty engine targeting the ~78–82% success sweet spot.
 *
 * Key scientific improvements:
 * 1. Continuous micro-levers (smooth speech rate, 1s distractor steps, probabilistic sequence length)
 *    instead of sudden bucket jumps.
 * 2. Damped step sizes + warm-up caps during the first 2 sessions so early noise can't over-level.
 * 3. Guarded CHC-grounded cross-domain correlation matrix: gently estimates unpracticed/low-sample
 *    skills while strictly refusing to push UP a skill whose own rolling accuracy is struggling (<72%).
 */
class AdaptiveEngine {
    companion object {
        const val MIN_RATING = 1.0f
        const val MAX_RATING = 20.0f
        private const val HIGH_ACCURACY_THRESHOLD = 0.84f
        private const val LOW_ACCURACY_THRESHOLD = 0.68f
        private const val STRUGGLING_GUARDRAIL = 0.72f
        private const val ROLLING_ALPHA = 0.28f
        private const val WARMUP_MAX_DELTA_PER_SESSION = 0.60f

        /**
         * Scientific cross-domain transfer weights (working-memory & executive-function correlations).
         * Symmetric pairs are read as source -> (target -> weight).
         */
        val CORRELATION_WEIGHTS: Map<SkillDomain, Map<SkillDomain, Float>> = mapOf(
            SkillDomain.WORKING_MEMORY to mapOf(
                SkillDomain.SEQUENTIAL_ORDER to 0.22f,
                SkillDomain.CHUNKING_NUMBERS to 0.22f,
                SkillDomain.FOCUS_FLEXIBILITY to 0.15f,
                SkillDomain.DELAYED_RECALL to 0.08f
            ),
            SkillDomain.SEQUENTIAL_ORDER to mapOf(
                SkillDomain.WORKING_MEMORY to 0.22f,
                SkillDomain.CHUNKING_NUMBERS to 0.18f,
                SkillDomain.DELAYED_RECALL to 0.08f
            ),
            SkillDomain.CHUNKING_NUMBERS to mapOf(
                SkillDomain.WORKING_MEMORY to 0.22f,
                SkillDomain.SEQUENTIAL_ORDER to 0.18f
            ),
            SkillDomain.FOCUS_FLEXIBILITY to mapOf(
                SkillDomain.WORKING_MEMORY to 0.15f,
                SkillDomain.VERBAL_FLUENCY to 0.10f
            ),
            SkillDomain.VERBAL_FLUENCY to mapOf(
                SkillDomain.FOCUS_FLEXIBILITY to 0.10f
            ),
            SkillDomain.DELAYED_RECALL to mapOf(
                SkillDomain.WORKING_MEMORY to 0.08f,
                SkillDomain.SEQUENTIAL_ORDER to 0.08f
            )
        )
    }

    fun applyAttempt(
        profile: DomainProfile,
        attempt: AttemptRecord
    ): DomainProfile {
        // Protect rating when speech recognizer reported low confidence or truncation
        if (!attempt.userOverrodeCorrect && attempt.errorType == ErrorType.ASR_UNCERTAIN) {
            return profile
        }

        val effectiveScore = if (attempt.userOverrodeCorrect) 1.0f else attempt.score
        val newRolling = (1f - ROLLING_ALPHA) * profile.rollingAccuracy + ROLLING_ALPHA * effectiveScore
        val fastBonus = if (attempt.latencyMs in 1..profile.targetLatencyMs) 0.05f else 0f

        var highStreak = profile.consecutiveHighCount
        var lowStreak = profile.consecutiveLowCount
        var rating = profile.rating

        when {
            newRolling >= HIGH_ACCURACY_THRESHOLD && effectiveScore >= 0.80f -> {
                highStreak++
                lowStreak = 0
                if (highStreak >= 2) {
                    // Gentle confirmed step (damped from 0.35 + 0.12 to 0.18 + 0.05)
                    rating += 0.18f + fastBonus
                    highStreak = 0
                } else {
                    rating += 0.05f
                }
            }
            newRolling < LOW_ACCURACY_THRESHOLD && effectiveScore < 0.65f -> {
                lowStreak++
                highStreak = 0
                if (lowStreak >= 2) {
                    rating -= 0.20f
                    lowStreak = 0
                } else {
                    rating -= 0.04f
                }
            }
            else -> {
                highStreak = max(0, highStreak - 1)
                lowStreak = max(0, lowStreak - 1)
                // Micro consolidation nudge inside the 68–84% sweet spot
                if (effectiveScore >= 0.80f) rating += 0.03f
                else if (effectiveScore < 0.50f) rating -= 0.03f
            }
        }

        val clampedRating = rating.coerceIn(MIN_RATING, MAX_RATING)
        return profile.copy(
            rating = clampedRating,
            rollingAccuracy = newRolling.coerceIn(0f, 1f),
            targetLatencyMs = targetLatencyForRating(clampedRating),
            consecutiveHighCount = highStreak,
            consecutiveLowCount = lowStreak,
            totalAttempts = profile.totalAttempts + 1,
            lastUpdatedAt = attempt.timestamp
        )
    }

    /**
     * Applies guarded scientific cross-domain correlation after a session finishes:
     * - Caps per-session swing during early warm-up sessions so luck/mic glitches can't spike levels.
     * - Gently nudges correlated skills (full weight when target has <6 attempts, 0.25x thereafter).
     * - Guardrail: NEVER pulls UP a skill whose own rolling accuracy is <72% (e.g., Delayed Recall).
     */
    fun reconcileSessionProfiles(
        startProfiles: Map<SkillDomain, DomainProfile>,
        endProfiles: Map<SkillDomain, DomainProfile>,
        sessionCountAfterThis: Int
    ): List<DomainProfile> {
        val working = SkillDomain.entries.associateWith { domain ->
            val start = startProfiles[domain] ?: DomainProfile(domain)
            val end = endProfiles[domain] ?: start
            val rawDelta = end.rating - start.rating
            val cappedDelta = if (sessionCountAfterThis <= 2) {
                rawDelta.coerceIn(-WARMUP_MAX_DELTA_PER_SESSION, WARMUP_MAX_DELTA_PER_SESSION)
            } else {
                rawDelta.coerceIn(-1.2f, 1.2f)
            }
            val cappedRating = (start.rating + cappedDelta).coerceIn(MIN_RATING, MAX_RATING)
            end.copy(rating = cappedRating, targetLatencyMs = targetLatencyForRating(cappedRating))
        }.toMutableMap()

        // Compute direct delta from this session per domain
        val directDeltas = SkillDomain.entries.associateWith { domain ->
            val start = startProfiles[domain]?.rating ?: 3.0f
            val now = working[domain]?.rating ?: start
            now - start
        }

        // Apply gentle correlated carryover
        val adjustedRatings = SkillDomain.entries.associateWith { target ->
            val base = working[target]!!
            val sampleScale = if (base.totalAttempts < 6) 1.0f else 0.25f
            var carryover = 0f
            for ((source, targets) in CORRELATION_WEIGHTS) {
                val weight = targets[target] ?: continue
                val srcDelta = directDeltas[source] ?: 0f
                if (abs(srcDelta) < 0.05f) continue
                // Guardrail: never push UP a directly tested struggling skill!
                if (srcDelta > 0f && base.totalAttempts >= 1 && base.rollingAccuracy < STRUGGLING_GUARDRAIL) {
                    continue
                }
                carryover += srcDelta * weight * sampleScale
            }
            // Bound total carryover per session to a gentle ±0.25 nudge
            (base.rating + carryover.coerceIn(-0.25f, 0.25f)).coerceIn(MIN_RATING, MAX_RATING)
        }

        return SkillDomain.entries.map { domain ->
            val p = working[domain]!!
            val r = adjustedRatings[domain] ?: p.rating
            p.copy(rating = r, targetLatencyMs = targetLatencyForRating(r))
        }
    }

    /**
     * Smooth continuous speech rate (0.86x at rating 1 -> 1.14x at rating 20, ~0.014x per rating point).
     */
    fun recommendedSpeechRate(rating: Float, userOverride: Float): Float {
        val norm = ((rating - MIN_RATING) / (MAX_RATING - MIN_RATING)).coerceIn(0f, 1f)
        val adaptive = 0.86f + norm * 0.28f
        return (adaptive * userOverride).coerceIn(0.75f, 1.35f)
    }

    /**
     * Smooth probabilistic sequence length around the continuous rating curve.
     * Example: at rating 5.6, mixes 4-item and 5-item lists proportionally instead of a hard cliff.
     */
    fun recommendedSequenceLength(rating: Float, rng: Random? = null): Int {
        val continuous = (2.8f + (rating - 1f) * (5.2f / 19f)).coerceIn(3.0f, 8.0f)
        if (rng == null) return continuous.roundToInt().coerceIn(3, 8)
        val low = floor(continuous).toInt().coerceIn(3, 8)
        val frac = continuous - low
        return if (rng.nextFloat() < frac && low < 8) low + 1 else low
    }

    /**
     * Smooth continuous distractor pause (2s at rating 1 -> 14s at rating 20, 1s increments).
     */
    fun recommendedDistractorSec(rating: Float): Int {
        val norm = ((rating - MIN_RATING) / (MAX_RATING - MIN_RATING)).coerceIn(0f, 1f)
        return (2f + norm * 12f).roundToInt().coerceIn(2, 14)
    }

    fun targetLatencyForRating(rating: Float): Long =
        max(1600L, min(4200L, (4000L - (rating * 110f).toLong())))

    fun shouldSoftRecheck(lastSessionAtMs: Long, nowMs: Long): Boolean {
        if (lastSessionAtMs <= 0L) return false
        val fourteenDaysMs = 14L * 86_400_000L
        return (nowMs - lastSessionAtMs) >= fourteenDaysMs
    }

    /**
     * Picks priority domains for Quick Refresh / Focus Area:
     * 1. Never-practiced skills first (totalAttempts == 0)
     * 2. Least recently trained skills
     * 3. Weakest rolling accuracy / rating
     */
    fun prioritizedDomains(profiles: Map<SkillDomain, DomainProfile>): List<SkillDomain> =
        SkillDomain.entries.sortedWith(
            compareBy<SkillDomain>(
                { (profiles[it]?.totalAttempts ?: 0) > 0 },
                { profiles[it]?.lastUpdatedAt ?: 0L },
                { profiles[it]?.rollingAccuracy ?: 0.75f },
                { profiles[it]?.rating ?: 3.0f }
            )
        )

    fun weakestDomain(profiles: Map<SkillDomain, DomainProfile>): SkillDomain =
        prioritizedDomains(profiles).firstOrNull() ?: SkillDomain.WORKING_MEMORY

    fun overallLevel(profiles: Collection<DomainProfile>): Float {
        if (profiles.isEmpty()) return 3.0f
        return profiles.map { it.rating }.average().toFloat()
    }
}
