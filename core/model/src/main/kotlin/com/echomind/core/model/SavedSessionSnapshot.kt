package com.echomind.core.model

/**
 * Full snapshot of an in-progress session saved when the user pauses to resume later.
 */
data class SavedSessionSnapshot(
    val plan: SessionPlan,
    val nextBlockIndex: Int,
    val nextPromptIndex: Int,
    val completedPrompts: Int,
    val elapsedActiveMs: Long,
    val attempts: List<AttemptRecord>,
    val startProfiles: Map<SkillDomain, DomainProfile>,
    val currentProfiles: Map<SkillDomain, DomainProfile>,
    val silentCalibrationPass: Boolean,
    val priorCalibrationCount: Int,
    val savedAtMs: Long = System.currentTimeMillis()
) {
    val totalPrompts: Int get() = plan.allPrompts.size.coerceAtLeast(1)
    val progressFraction: Float get() = (completedPrompts.toFloat() / totalPrompts).coerceIn(0f, 1f)
}
