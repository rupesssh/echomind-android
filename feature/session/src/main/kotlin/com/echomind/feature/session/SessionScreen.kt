package com.echomind.feature.session

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.echomind.core.data.repository.EchoMindRepository
import com.echomind.core.engine.adaptive.AdaptiveEngine
import com.echomind.core.engine.analytics.InsightGenerator
import com.echomind.core.engine.calibrator.LevelCalibrator
import com.echomind.core.engine.drills.DrillRegistry
import com.echomind.core.engine.grader.AnswerGrader
import com.echomind.core.engine.planner.SessionPlanner
import com.echomind.core.engine.planner.SessionTimeGovernor
import com.echomind.core.model.AsrResult
import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.ConfidenceClaim
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.ErrorType
import com.echomind.core.model.GameSession
import com.echomind.core.model.SessionDuration
import com.echomind.core.model.SessionPlan
import com.echomind.core.model.SkillDomain
import com.echomind.core.model.VoiceOrbState
import com.echomind.core.voice.SessionForegroundService
import com.echomind.core.voice.VoiceController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

sealed interface RecoveryAction {
    data object Retry : RecoveryAction
    data class Typed(val text: String) : RecoveryAction
    data object Skip : RecoveryAction
}

data class SessionUiState(
    val orbState: VoiceOrbState = VoiceOrbState.IDLE,
    val statusLine: String = "Preparing your session…",
    val subtitleLine: String = "",
    val partialTranscript: String = "",
    val progress: Float = 0f,
    val isPaused: Boolean = false,
    val isMuted: Boolean = false,
    val showOverrideButton: Boolean = false,
    val showRecoveryControls: Boolean = false,
    val recoveryMessage: String = "",
    val lastAttemptId: String? = null,
    val summary: GameSession? = null
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val repository: EchoMindRepository,
    private val planner: SessionPlanner,
    private val registry: DrillRegistry,
    private val grader: AnswerGrader,
    private val adaptive: AdaptiveEngine,
    private val calibrator: LevelCalibrator,
    private val insightGenerator: InsightGenerator,
    private val voice: VoiceController
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private var runJob: Job? = null
    private var partialJob: Job? = null
    private var activeJob: Job? = null
    private var started = false
    private var paused = false
    private var muted = false
    private val attempts = mutableListOf<AttemptRecord>()
    private var sessionStartProfiles: Map<SkillDomain, DomainProfile> = emptyMap()
    private var currentProfiles: MutableMap<SkillDomain, DomainProfile> = mutableMapOf()
    private var sessionStartedAt: Long = 0L
    private var priorElapsedMs: Long = 0L
    private var recoveryDeferred: CompletableDeferred<RecoveryAction>? = null

    private var activePlan: SessionPlan? = null
    private var currentBlockIdx: Int = 0
    private var currentPromptIdx: Int = 0
    private var completedPromptsCount: Int = 0
    private var activeSilentCalPass: Boolean = false
    private var activePriorCalCount: Int = 0

    fun startIfNeeded(duration: SessionDuration, resumeSaved: Boolean = false) {
        if (started) return
        started = true

        partialJob = viewModelScope.launch {
            voice.observePartialTranscript().collect { partial ->
                _uiState.update { it.copy(partialTranscript = partial) }
            }
        }
        activeJob = viewModelScope.launch {
            voice.observeListeningActive().collect { micReady ->
                if (micReady && _uiState.value.orbState == VoiceOrbState.LISTENING) {
                    _uiState.update { it.copy(statusLine = "Listening…") }
                }
            }
        }

        runJob = viewModelScope.launch {
            val settings = repository.settings.first()
            if (!settings.preferredVoiceName.isNullOrBlank()) {
                voice.selectVoice(settings.preferredVoiceName)
            }

            val saved = if (resumeSaved) repository.getPausedSession() else null
            if (saved != null) {
                sessionStartProfiles = saved.startProfiles
                currentProfiles = saved.currentProfiles.toMutableMap()
                attempts.clear()
                attempts.addAll(saved.attempts)
                priorElapsedMs = saved.elapsedActiveMs
                sessionStartedAt = System.currentTimeMillis()
                activePlan = saved.plan
                currentBlockIdx = saved.nextBlockIndex
                currentPromptIdx = saved.nextPromptIndex
                completedPromptsCount = saved.completedPrompts
                activeSilentCalPass = saved.silentCalibrationPass
                activePriorCalCount = saved.priorCalibrationCount

                _uiState.update {
                    it.copy(progress = saved.progressFraction)
                }

                runSessionLoop(
                    plan = saved.plan,
                    hapticsEnabled = settings.hapticsEnabled,
                    ambientNoiseEnabled = settings.ambientNoiseEnabled,
                    silentCalibrationPass = saved.silentCalibrationPass,
                    priorCalibrationCount = saved.priorCalibrationCount,
                    startBlockIdx = saved.nextBlockIndex,
                    startPromptIdx = saved.nextPromptIndex,
                    initialCompleted = saved.completedPrompts,
                    isResuming = true
                )
            } else {
                // Starting a brand-new session clears any old saved draft
                repository.clearPausedSession()

                val profiles = repository.getDomainProfileMap()
                sessionStartProfiles = profiles
                currentProfiles = profiles.toMutableMap()
                priorElapsedMs = 0L
                sessionStartedAt = System.currentTimeMillis()
                attempts.clear()

                val now = System.currentTimeMillis()
                val dueNotes = repository.vaultNotes.first().filter { (it.fsrsState?.dueAt ?: 0L) <= now }

                val silentCalibrationPass = settings.calibrationSessionsCompleted < 2
                val plan = planner.buildSession(
                    duration = duration,
                    profiles = profiles,
                    dueVaultNotes = dueNotes,
                    userSpeechSpeed = settings.speechSpeedMultiplier
                )

                activePlan = plan
                currentBlockIdx = 0
                currentPromptIdx = 0
                completedPromptsCount = 0
                activeSilentCalPass = silentCalibrationPass
                activePriorCalCount = settings.calibrationSessionsCompleted

                runSessionLoop(
                    plan = plan,
                    hapticsEnabled = settings.hapticsEnabled,
                    ambientNoiseEnabled = settings.ambientNoiseEnabled,
                    silentCalibrationPass = silentCalibrationPass,
                    priorCalibrationCount = settings.calibrationSessionsCompleted
                )
            }
        }
    }

    private suspend fun runSessionLoop(
        plan: SessionPlan,
        hapticsEnabled: Boolean,
        ambientNoiseEnabled: Boolean,
        silentCalibrationPass: Boolean,
        priorCalibrationCount: Int,
        startBlockIdx: Int = 0,
        startPromptIdx: Int = 0,
        initialCompleted: Int = 0,
        isResuming: Boolean = false
    ) {
        val totalPrompts = plan.allPrompts.size.coerceAtLeast(1)
        var completedPrompts = initialCompleted
        val governor = SessionTimeGovernor(plan.plannedDuration)

        if (ambientNoiseEnabled) {
            voice.startAmbientNoise()
        }

        _uiState.update {
            it.copy(
                orbState = VoiceOrbState.SPEAKING,
                statusLine = if (isResuming) "Welcome back" else "${plan.plannedDuration.label} session",
                subtitleLine = if (isResuming) "Picking up right where you left off" else "Take your time and speak naturally"
            )
        }
        voice.speak(
            if (isResuming) "Welcome back. Let's pick up right where you left off."
            else "Let's begin your ${plan.plannedDuration.minutes} minute session."
        )

        for (bIdx in startBlockIdx until plan.blocks.size) {
            currentBlockIdx = bIdx
            val block = plan.blocks[bIdx]
            waitIfPaused()

            if (block.isResetBreak) {
                currentPromptIdx = 0
                _uiState.update {
                    it.copy(
                        orbState = VoiceOrbState.BREATH_RESET,
                        statusLine = "Take a slow breath",
                        subtitleLine = block.breakMessage.orEmpty(),
                        partialTranscript = "",
                        showOverrideButton = false,
                        showRecoveryControls = false
                    )
                }
                voice.cueBreathReset(hapticsEnabled)
                voice.speak(block.breakMessage ?: "Halfway through. Take one slow breath.")
                delay((block.targetSeconds * 1000L).coerceAtMost(20_000L))
                continue
            }

            val firstPromptIdx = if (bIdx == startBlockIdx) startPromptIdx else 0
            for (pIdx in firstPromptIdx until block.prompts.size) {
                currentPromptIdx = pIdx
                val prompt = block.prompts[pIdx]
                waitIfPaused()
                val elapsedSec = ((System.currentTimeMillis() - sessionStartedAt) / 1000L).coerceAtLeast(0L)
                val remaining = (totalPrompts - completedPrompts).coerceAtLeast(1)
                if (governor.shouldSkipPrompt(prompt, elapsedSec, remaining)) {
                    completedPrompts++
                    _uiState.update { it.copy(progress = completedPrompts.toFloat() / totalPrompts) }
                    continue
                }

                val module = registry.get(prompt.drillType) ?: continue

                // 1. Speak prompt (with stereo spatial chimes for Sound Palace)
                _uiState.update {
                    it.copy(
                        orbState = VoiceOrbState.SPEAKING,
                        statusLine = prompt.drillType.displayName,
                        subtitleLine = prompt.visualCue,
                        partialTranscript = "",
                        showOverrideButton = false,
                        showRecoveryControls = false
                    )
                }
                if (prompt.spatialCues.isNotEmpty()) {
                    voice.playSpatialCues(prompt.spatialCues)
                }
                voice.speak("${prompt.spokenInstruction} ... ${prompt.spokenContent}", rate = prompt.speechRate)

                // Optional brief interference/distractor pause (Story Weave / Meet & Greet)
                val distractor = prompt.distractorPrompt
                if (prompt.distractorWaitSec > 0 && !distractor.isNullOrBlank()) {
                    _uiState.update {
                        it.copy(
                            orbState = VoiceOrbState.THINKING,
                            statusLine = "Hold it in mind",
                            subtitleLine = distractor
                        )
                    }
                    voice.speak(distractor, rate = prompt.speechRate)
                    delay((prompt.distractorWaitSec * 1000L).coerceAtMost(8_000L))
                }

                // 2. Listen — with generous retry & recovery so we NEVER rush past the user
                if (muted) {
                    delay(2500L)
                    completedPrompts++
                    _uiState.update { it.copy(progress = completedPrompts.toFloat() / totalPrompts) }
                    continue
                }

                val captured = listenWithWaitAndRecovery(prompt.maxListenMs, prompt.visualCue, hapticsEnabled)
                if (captured == null) {
                    // User explicitly chose Skip on recovery dialog
                    completedPrompts++
                    _uiState.update {
                        it.copy(
                            progress = completedPrompts.toFloat() / totalPrompts,
                            showRecoveryControls = false,
                            partialTranscript = ""
                        )
                    }
                    continue
                }

                val (transcript, confidence, latencyMs) = captured

                // 3. Optional metacognitive confidence check
                var confidenceClaim = ConfidenceClaim.NONE
                if (prompt.askConfidenceCheck && transcript.isNotBlank()) {
                    _uiState.update {
                        it.copy(
                            orbState = VoiceOrbState.SPEAKING,
                            statusLine = "Sure or guessing?",
                            subtitleLine = "Say \"sure\" or \"guessing\"",
                            partialTranscript = ""
                        )
                    }
                    voice.speak("Are you sure, or guessing?", rate = 1.0f)
                    val confRes = voice.listen(5500L, hapticsEnabled)
                    if (confRes is AsrResult.Final) {
                        confidenceClaim = when (grader.parseConfidenceClaim(confRes.text)) {
                            true -> ConfidenceClaim.SURE
                            false -> ConfidenceClaim.GUESS
                            null -> ConfidenceClaim.NONE
                        }
                    }
                }

                // 4. Grade & record
                _uiState.update {
                    it.copy(
                        orbState = VoiceOrbState.THINKING,
                        statusLine = "Checking…",
                        partialTranscript = "",
                        showRecoveryControls = false
                    )
                }
                val grade = module.grade(prompt, transcript, confidence)
                val attemptId = UUID.randomUUID().toString()
                val attempt = AttemptRecord(
                    id = attemptId,
                    sessionId = plan.sessionId,
                    itemId = prompt.id,
                    domain = prompt.domain,
                    drillType = prompt.drillType,
                    promptSummary = prompt.visualCue,
                    expectedSummary = prompt.expectedText,
                    transcript = transcript,
                    score = grade.score,
                    asrConfidence = confidence,
                    latencyMs = latencyMs,
                    sequenceLength = prompt.spanLength,
                    itemScores = grade.itemScores,
                    confidenceClaim = confidenceClaim,
                    errorType = grade.errorType
                )
                attempts.add(attempt)

                val prevProfile = currentProfiles[prompt.domain] ?: DomainProfile(prompt.domain)
                currentProfiles[prompt.domain] = adaptive.applyAttempt(prevProfile, attempt)

                if (prompt.isVaultItem && prompt.vaultNoteId != null) {
                    repository.reviewVaultNote(prompt.vaultNoteId!!, grade.score, latencyMs)
                }

                // 5. Gentle voice + haptic feedback
                if (grade.isCorrect) {
                    voice.cueCorrect(hapticsEnabled)
                    _uiState.update {
                        it.copy(
                            orbState = VoiceOrbState.CORRECT,
                            statusLine = "Nice work",
                            subtitleLine = transcript.ifBlank { prompt.expectedText },
                            showOverrideButton = false,
                            lastAttemptId = attemptId
                        )
                    }
                } else {
                    voice.cueRetry(hapticsEnabled)
                    _uiState.update {
                        it.copy(
                            orbState = VoiceOrbState.RETRY,
                            statusLine = grade.feedbackText,
                            subtitleLine = if (transcript.isNotBlank()) "Heard: \"$transcript\"" else prompt.coachingHint,
                            showOverrideButton = true,
                            lastAttemptId = attemptId
                        )
                    }
                }
                voice.speak(grade.feedbackText, rate = 0.96f)

                completedPrompts++
                completedPromptsCount = completedPrompts
                _uiState.update { it.copy(progress = completedPrompts.toFloat() / totalPrompts) }
                delay(500L)
            }
        }

        finishSession(plan, silentCalibrationPass, priorCalibrationCount)
    }

    /**
     * Waits genuinely for the user to speak.
     * - Automatically gives one warm retry on Timeout.
     * - On microphone/ASR errors, pauses and lets the user Retry, Type, or Skip — never rushes past!
     */
    private suspend fun listenWithWaitAndRecovery(
        maxListenMs: Long,
        visualCue: String,
        hapticsEnabled: Boolean
    ): Triple<String, Float, Long>? {
        var timeoutRetries = 0
        while (true) {
            waitIfPaused()
            _uiState.update {
                it.copy(
                    orbState = VoiceOrbState.LISTENING,
                    statusLine = "Opening mic…",
                    subtitleLine = visualCue,
                    partialTranscript = "",
                    showRecoveryControls = false
                )
            }

            val res = voice.listen(maxListenMs, hapticsEnabled)
            when (res) {
                is AsrResult.Final -> return Triple(res.text, res.confidence, res.latencyMs)

                AsrResult.Timeout, is AsrResult.Partial -> {
                    if (timeoutRetries < 1) {
                        timeoutRetries++
                        _uiState.update {
                            it.copy(
                                orbState = VoiceOrbState.SPEAKING,
                                statusLine = "Take your time",
                                subtitleLine = "Try speaking your answer again",
                                partialTranscript = ""
                            )
                        }
                        voice.speak("Take your time. Go ahead whenever you're ready.", rate = 0.95f)
                        continue
                    } else {
                        // After 2 genuine timeouts, ask user whether to Retry, Type, or Skip instead of rushing!
                        val action = waitForRecoveryChoice("Didn't hear an answer. Retry or type below.")
                        when (action) {
                            RecoveryAction.Retry -> {
                                timeoutRetries = 0
                                continue
                            }
                            is RecoveryAction.Typed -> return Triple(action.text, 1.0f, 1500L)
                            RecoveryAction.Skip -> return null
                        }
                    }
                }

                is AsrResult.Error -> {
                    val action = waitForRecoveryChoice(res.reason)
                    when (action) {
                        RecoveryAction.Retry -> continue
                        is RecoveryAction.Typed -> return Triple(action.text, 1.0f, 1500L)
                        RecoveryAction.Skip -> return null
                    }
                }
            }
        }
    }

    private suspend fun waitForRecoveryChoice(message: String): RecoveryAction {
        val deferred = CompletableDeferred<RecoveryAction>()
        recoveryDeferred = deferred
        _uiState.update {
            it.copy(
                orbState = VoiceOrbState.PAUSED,
                statusLine = "Ready when you are",
                subtitleLine = message,
                showRecoveryControls = true,
                recoveryMessage = message,
                partialTranscript = ""
            )
        }
        return try {
            deferred.await()
        } finally {
            recoveryDeferred = null
            _uiState.update { it.copy(showRecoveryControls = false) }
        }
    }

    fun submitRecoveryAction(action: RecoveryAction) {
        recoveryDeferred?.complete(action)
    }

    private suspend fun finishSession(
        plan: SessionPlan,
        silentCalibrationPass: Boolean,
        priorCalibrationCount: Int
    ) {
        voice.stopAmbientNoise()
        val now = System.currentTimeMillis()

        // Silently refine baseline during session 1 (and session 2 if needed for confidence)
        val rawFinalProfiles: Map<SkillDomain, DomainProfile> = if (silentCalibrationPass && attempts.size >= 4) {
            val calibrated = calibrator.computeInitialProfiles(attempts, now)
            if (priorCalibrationCount == 0) {
                calibrated.associateBy { it.domain }
            } else {
                // Blend session 2 gently with session 1 baseline
                calibrated.associate { fresh ->
                    val prev = currentProfiles[fresh.domain] ?: fresh
                    fresh.domain to prev.copy(rating = (prev.rating * 0.55f + fresh.rating * 0.45f).coerceIn(1f, 20f))
                }
            }
        } else {
            currentProfiles.toMap()
        }

        // Apply warm-up delta caps + guarded CHC-grounded cross-domain correlation
        val finalProfiles: List<DomainProfile> = adaptive.reconcileSessionProfiles(
            startProfiles = sessionStartProfiles,
            endProfiles = rawFinalProfiles,
            sessionCountAfterThis = priorCalibrationCount + 1
        )

        val needsMoreAutoCheck = attempts.size < 6 || priorCalibrationCount == 0
        repository.updateSettings {
            it.copy(
                calibrationCompleted = !needsMoreAutoCheck,
                calibrationSessionsCompleted = (priorCalibrationCount + 1).coerceAtMost(2)
            )
        }

        val deltas = finalProfiles.associate { profile ->
            val start = sessionStartProfiles[profile.domain]?.rating ?: profile.rating
            profile.domain to (profile.rating - start)
        }

        val avgAcc = if (attempts.isEmpty()) 0f else attempts.map {
            if (it.userOverrodeCorrect) 1f else it.score
        }.average().toFloat()
        val avgLatency = if (attempts.isEmpty()) 0L else attempts.map { it.latencyMs }.average().toLong()
        val longestSpan = attempts.filter { it.score >= 0.8f || it.userOverrodeCorrect }
            .maxOfOrNull { it.sequenceLength } ?: 0
        val serial = insightGenerator.computeSerialPosition(attempts)
        val calScore = insightGenerator.computeCalibrationScore(attempts)
        val insight = insightGenerator.generateSessionInsight(attempts, serial, deltas, calScore)

        val session = GameSession(
            id = plan.sessionId,
            plannedDurationMin = plan.plannedDuration.minutes,
            actualDurationSec = (((now - sessionStartedAt) + priorElapsedMs) / 1000L).toInt().coerceAtLeast(1),
            avgAccuracy = avgAcc,
            avgLatencyMs = avgLatency,
            longestSpan = longestSpan,
            calibrationScore = calScore,
            levelDeltas = deltas,
            insightText = insight,
            coachTip = plan.coachTip,
            isCalibrationSession = false,
            startedAt = sessionStartedAt,
            endedAt = now
        )

        repository.clearPausedSession()
        repository.saveSessionAndAttempts(session, attempts.toList(), finalProfiles)

        _uiState.update {
            it.copy(
                orbState = VoiceOrbState.CORRECT,
                progress = 1f,
                showOverrideButton = false,
                showRecoveryControls = false,
                summary = session
            )
        }
        voice.speak("Session complete. Great focus today.")
    }

    fun overrideLastCorrect() {
        val id = _uiState.value.lastAttemptId ?: return
        val idx = attempts.indexOfFirst { it.id == id }
        if (idx >= 0) {
            val prev = attempts[idx]
            attempts[idx] = prev.copy(userOverrodeCorrect = true, score = 1.0f, errorType = ErrorType.NONE)
            viewModelScope.launch { repository.overrideAttemptCorrect(id) }
            _uiState.update {
                it.copy(
                    orbState = VoiceOrbState.CORRECT,
                    statusLine = "Counted as correct",
                    showOverrideButton = false
                )
            }
        }
    }

    fun saveForLater() {
        if (_uiState.value.summary != null) return
        val plan = activePlan ?: return
        paused = true
        runJob?.cancel()
        recoveryDeferred?.cancel()
        voice.stopAll()
        val elapsedNow = priorElapsedMs + (System.currentTimeMillis() - sessionStartedAt).coerceAtLeast(0L)
        repository.savePausedSession(
            com.echomind.core.model.SavedSessionSnapshot(
                plan = plan,
                nextBlockIndex = currentBlockIdx,
                nextPromptIndex = currentPromptIdx,
                completedPrompts = completedPromptsCount,
                elapsedActiveMs = elapsedNow,
                attempts = attempts.toList(),
                startProfiles = sessionStartProfiles,
                currentProfiles = currentProfiles.toMap(),
                silentCalibrationPass = activeSilentCalPass,
                priorCalibrationCount = activePriorCalCount
            )
        )
    }

    fun discardSession() {
        paused = true
        voice.stopAll()
        repository.clearPausedSession()
    }

    fun togglePause() {
        paused = !paused
        if (paused) voice.stopAll()
        _uiState.update {
            it.copy(
                isPaused = paused,
                orbState = if (paused) VoiceOrbState.PAUSED else VoiceOrbState.IDLE,
                statusLine = if (paused) "Paused" else "Resuming…",
                subtitleLine = if (paused) "Resume now or save for later" else ""
            )
        }
    }

    fun toggleMute() {
        muted = !muted
        _uiState.update { it.copy(isMuted = muted) }
    }

    private suspend fun waitIfPaused() {
        while (paused) {
            delay(250L)
        }
    }

    override fun onCleared() {
        runJob?.cancel()
        partialJob?.cancel()
        activeJob?.cancel()
        recoveryDeferred?.cancel()
        voice.stopAll()
        super.onCleared()
    }
}

@Composable
fun SessionScreen(
    duration: SessionDuration,
    resumeSaved: Boolean = false,
    onExit: () -> Unit,
    onOpenReports: () -> Unit,
    viewModel: SessionViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showTypeDialog by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }

    // Automatically save session progress when using system back button or swipe-back gesture
    BackHandler(enabled = state.summary == null) {
        viewModel.saveForLater()
        SessionForegroundService.stop(context)
        onExit()
    }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        if (granted) viewModel.startIfNeeded(duration, resumeSaved)
    }

    LaunchedEffect(hasMicPermission) {
        if (hasMicPermission) {
            SessionForegroundService.start(context, "${duration.label} voice session")
            viewModel.startIfNeeded(duration, resumeSaved)
        } else {
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(state.summary) {
        if (state.summary != null) {
            SessionForegroundService.stop(context)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            SessionForegroundService.stop(context)
        }
    }

    val summary = state.summary
    if (summary != null) {
        PostSessionCard(
            session = summary,
            onDone = onExit,
            onViewReport = onOpenReports
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Hairline progress bar + Pause / Close
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { state.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = duration.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row {
                    IconButton(onClick = viewModel::togglePause) {
                        Icon(
                            imageVector = if (state.isPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = if (state.isPaused) "Resume" else "Pause"
                        )
                    }
                    IconButton(onClick = { showExitDialog = true }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close session")
                    }
                }
            }
        }

        // Single focal element: Voice Orb + concise status + live heard words
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!hasMicPermission) {
                Text(
                    text = "Microphone access needed",
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Allow microphone access so EchoMind can listen to your answers.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = { launcher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text("Allow Microphone")
                }
            } else {
                com.echomind.core.ui.components.VoiceOrb(
                    state = state.orbState,
                    size = 216.dp
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    text = state.statusLine,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                if (state.subtitleLine.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = state.subtitleLine,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
                if (state.partialTranscript.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "\"${state.partialTranscript}\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Bottom controls: recovery actions (Retry/Type/Skip) OR override + mic toggle
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(bottom = 16.dp)
        ) {
            AnimatedVisibility(visible = state.isPaused) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = viewModel::togglePause) {
                            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Resume")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.saveForLater()
                                SessionForegroundService.stop(context)
                                onExit()
                            }
                        ) {
                            Text("Save for later")
                        }
                    }
                    TextButton(
                        onClick = {
                            viewModel.discardSession()
                            SessionForegroundService.stop(context)
                            onExit()
                        }
                    ) {
                        Text("Discard session", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            AnimatedVisibility(visible = state.showRecoveryControls && !state.isPaused) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { viewModel.submitRecoveryAction(RecoveryAction.Retry) }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Retry")
                        }
                        OutlinedButton(onClick = { showTypeDialog = true }) {
                            Icon(Icons.Outlined.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Type")
                        }
                    }
                    TextButton(onClick = { viewModel.submitRecoveryAction(RecoveryAction.Skip) }) {
                        Text("Skip this item", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            AnimatedVisibility(visible = state.showOverrideButton && !state.showRecoveryControls && !state.isPaused) {
                TextButton(onClick = viewModel::overrideLastCorrect) {
                    Text("I said it right", color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(Modifier.height(8.dp))
            FilledTonalIconButton(
                onClick = viewModel::toggleMute,
                modifier = Modifier.size(56.dp)
            ) {
                Icon(
                    imageVector = if (state.isMuted) Icons.Outlined.MicOff else Icons.Outlined.Mic,
                    contentDescription = if (state.isMuted) "Unmute microphone" else "Mute microphone"
                )
            }
        }
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("Pause session?") },
            text = { Text("Save your progress and pick up right where you left off later.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showExitDialog = false
                        viewModel.saveForLater()
                        SessionForegroundService.stop(context)
                        onExit()
                    }
                ) { Text("Save & exit") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showExitDialog = false
                            viewModel.discardSession()
                            SessionForegroundService.stop(context)
                            onExit()
                        }
                    ) { Text("Discard", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { showExitDialog = false }) { Text("Keep going") }
                }
            }
        )
    }

    if (showTypeDialog) {
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTypeDialog = false },
            title = { Text("Type your answer") },
            text = {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    placeholder = { Text("Enter your answer") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showTypeDialog = false
                        viewModel.submitRecoveryAction(RecoveryAction.Typed(typed.trim()))
                    }
                ) { Text("Submit") }
            },
            dismissButton = {
                TextButton(onClick = { showTypeDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PostSessionCard(
    session: GameSession,
    onDone: () -> Unit,
    onViewReport: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(12.dp))

        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Session Complete",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${session.actualDurationSec / 60}m ${session.actualDurationSec % 60}s practice",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(28.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SummaryPill("Accuracy", "${(session.avgAccuracy * 100).toInt()}%", Modifier.weight(1f))
                SummaryPill("Speed", "${"%.1f".format(session.avgLatencyMs / 1000f)}s", Modifier.weight(1f))
                SummaryPill("Best Span", if (session.longestSpan > 0) "${session.longestSpan}" else "—", Modifier.weight(1f))
            }

            Spacer(Modifier.height(24.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = session.insightText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (session.coachTip.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Tip: ${session.coachTip}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text("Done", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedButton(
                onClick = onViewReport,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(18.dp)
            ) {
                Text("View Progress")
            }
        }
    }
}

@Composable
private fun SummaryPill(label: String, value: String, modifier: Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
