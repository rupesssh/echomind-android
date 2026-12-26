package com.echomind.core.engine.fsrs

import com.echomind.core.model.FsrsCardState
import com.echomind.core.model.FsrsRating
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Lightweight offline FSRS-inspired spaced repetition scheduler.
 * Adjusts stability, difficulty, and next review interval strictly on-device.
 */
class FsrsScheduler {
    private val dayMs = 86_400_000L

    fun scoreToRating(score: Float, latencyMs: Long): FsrsRating = when {
        score < 0.50f -> FsrsRating.AGAIN
        score < 0.80f -> FsrsRating.HARD
        score >= 0.95f && latencyMs < 2500L -> FsrsRating.EASY
        else -> FsrsRating.GOOD
    }

    fun review(
        current: FsrsCardState?,
        itemId: String,
        rating: FsrsRating,
        nowMs: Long = System.currentTimeMillis()
    ): FsrsCardState {
        val state = current ?: FsrsCardState(itemId = itemId, dueAt = nowMs)

        // Update difficulty clamped between 1.0 and 10.0
        val diffDelta = when (rating) {
            FsrsRating.AGAIN -> 1.1f
            FsrsRating.HARD -> 0.45f
            FsrsRating.GOOD -> -0.15f
            FsrsRating.EASY -> -0.65f
        }
        val newDifficulty = (state.difficulty + diffDelta).coerceIn(1.0f, 10.0f)

        val newReps: Int
        val newLapses: Int
        val newStability: Float
        val intervalDays: Int

        when (rating) {
            FsrsRating.AGAIN -> {
                newReps = state.reps + 1
                newLapses = state.lapses + 1
                newStability = max(0.5f, state.stability * 0.45f)
                intervalDays = 1
            }
            FsrsRating.HARD -> {
                newReps = state.reps + 1
                newLapses = state.lapses
                newStability = max(1.0f, state.stability * 1.25f)
                intervalDays = max(1, (newStability * 0.85f).roundToInt())
            }
            FsrsRating.GOOD -> {
                newReps = state.reps + 1
                newLapses = state.lapses
                val growth = if (state.reps == 0) 2.2f else (1.9f + (10f - newDifficulty) * 0.08f)
                newStability = (state.stability * growth).coerceAtLeast(1.5f)
                intervalDays = max(1, newStability.roundToInt())
            }
            FsrsRating.EASY -> {
                newReps = state.reps + 1
                newLapses = state.lapses
                val growth = if (state.reps == 0) 3.5f else (2.4f + (10f - newDifficulty) * 0.12f)
                newStability = (state.stability * growth).coerceAtLeast(3.0f)
                intervalDays = max(2, (newStability * 1.2f).roundToInt())
            }
        }

        val cappedInterval = intervalDays.coerceAtMost(180)
        return FsrsCardState(
            itemId = itemId,
            stability = newStability,
            difficulty = newDifficulty,
            elapsedDays = state.scheduledDays,
            scheduledDays = cappedInterval,
            reps = newReps,
            lapses = newLapses,
            dueAt = nowMs + cappedInterval * dayMs
        )
    }

    /**
     * Approximate forgetting-curve retrievability (0..1) given elapsed time and stability.
     */
    fun retrievability(state: FsrsCardState, nowMs: Long): Float {
        if (state.stability <= 0f || state.dueAt == 0L) return 1f
        val daysSinceDue = max(0f, (nowMs - (state.dueAt - state.scheduledDays * dayMs)) / dayMs.toFloat())
        return (1f + daysSinceDue / (9f * state.stability)).pow(-1f).coerceIn(0f, 1f)
    }
}
