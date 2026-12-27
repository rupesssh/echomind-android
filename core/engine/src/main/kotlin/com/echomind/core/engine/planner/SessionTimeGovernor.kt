package com.echomind.core.engine.planner

import com.echomind.core.model.DrillPrompt
import com.echomind.core.model.SessionDuration

/**
 * Live mid-session time governor.
 * Ensures 10 / 15 / 20-minute sessions end cleanly near target duration
 * without cutting off active speech or dropping delayed callbacks.
 */
class SessionTimeGovernor(
    private val targetDuration: SessionDuration,
    private val toleranceSec: Int = 20
) {
    fun shouldSkipPrompt(
        prompt: DrillPrompt,
        elapsedActiveSec: Long,
        remainingPromptsIncludingCurrent: Int
    ): Boolean {
        // Never skip a delayed end-of-session callback check
        if (prompt.isDelayedCallback) return false
        // Keep the very last prompt so sessions feel gracefully closed
        if (remainingPromptsIncludingCurrent <= 1) return false

        val target = targetDuration.totalSeconds
        val overBudget = elapsedActiveSec >= (target - toleranceSec)
        if (overBudget && prompt.isOptionalFiller) return true
        // Hard safety cap so sessions never run way past target (+60s max)
        if (elapsedActiveSec >= target + 60L) return true

        // Trim optional filler prompts if running heavily behind schedule
        val remainingBudget = target - elapsedActiveSec
        val estimatedRemaining = remainingPromptsIncludingCurrent * 28L
        return prompt.isOptionalFiller && estimatedRemaining > remainingBudget + 35L
    }
}
