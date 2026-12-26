package com.echomind.core.data.repository

import com.echomind.core.data.db.AttemptRecordEntity
import com.echomind.core.data.db.DomainProfileEntity
import com.echomind.core.data.db.EchoMindDatabase
import com.echomind.core.data.db.FsrsCardEntity
import com.echomind.core.data.db.GameSessionEntity
import com.echomind.core.data.db.VaultNoteEntity
import com.echomind.core.data.prefs.SettingsDataStore
import com.echomind.core.engine.fsrs.FsrsScheduler
import com.echomind.core.model.AttemptRecord
import com.echomind.core.model.ConfidenceClaim
import com.echomind.core.model.DomainProfile
import com.echomind.core.model.DrillType
import com.echomind.core.model.ErrorType
import com.echomind.core.model.FsrsCardState
import com.echomind.core.model.GameSession
import com.echomind.core.model.SkillDomain
import com.echomind.core.model.UserSettings
import com.echomind.core.model.VaultNote
import com.echomind.core.data.backup.BackupPayload
import com.echomind.core.data.backup.PausedSessionStore
import com.echomind.core.data.backup.ProgressBackupManager
import com.echomind.core.model.SavedSessionSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EchoMindRepository @Inject constructor(
    private val db: EchoMindDatabase,
    private val settingsStore: SettingsDataStore,
    private val pausedSessionStore: PausedSessionStore,
    private val fsrsScheduler: FsrsScheduler
) {
    val settings: Flow<UserSettings> = settingsStore.settingsFlow
    val pausedSession: StateFlow<SavedSessionSnapshot?> = pausedSessionStore.snapshotFlow

    fun savePausedSession(snapshot: SavedSessionSnapshot) = pausedSessionStore.save(snapshot)
    fun getPausedSession(): SavedSessionSnapshot? = pausedSessionStore.get()
    fun clearPausedSession() = pausedSessionStore.clear()

    val domainProfiles: Flow<List<DomainProfile>> =
        db.domainProfileDao().observeAll().map { entities ->
            if (entities.isEmpty()) {
                SkillDomain.entries.map { DomainProfile(it) }
            } else {
                entities.map { it.toModel() }
            }
        }

    val vaultNotes: Flow<List<VaultNote>> = combine(
        db.vaultDao().observeNotes(),
        db.vaultDao().observeFsrsCards()
    ) { notes, cards ->
        val cardMap = cards.associateBy { it.itemId }
        notes.map { n ->
            VaultNote(
                id = n.id,
                title = n.title,
                answerText = n.answerText,
                cueHint = n.cueHint,
                createdAt = n.createdAt,
                fsrsState = cardMap[n.id]?.toModel()
            )
        }
    }

    val sessions: Flow<List<GameSession>> =
        db.sessionDao().observeSessions().map { list -> list.map { it.toModel() } }

    val attempts: Flow<List<AttemptRecord>> =
        db.sessionDao().observeAllAttempts().map { list -> list.map { it.toModel() } }

    suspend fun getDomainProfileMap(): Map<SkillDomain, DomainProfile> {
        val stored = db.domainProfileDao().getAll().map { it.toModel() }
        val byDomain = stored.associateBy { it.domain }
        return SkillDomain.entries.associateWith { byDomain[it] ?: DomainProfile(it) }
    }

    suspend fun saveDomainProfiles(profiles: List<DomainProfile>) {
        db.domainProfileDao().upsertAll(profiles.map { it.toEntity() })
    }

    suspend fun saveSessionAndAttempts(
        session: GameSession,
        attempts: List<AttemptRecord>,
        updatedProfiles: List<DomainProfile>
    ) {
        db.sessionDao().insertSession(session.toEntity())
        db.sessionDao().insertAttempts(attempts.map { it.toEntity() })
        db.domainProfileDao().upsertAll(updatedProfiles.map { it.toEntity() })
    }

    suspend fun getSessionById(sessionId: String): GameSession? =
        db.sessionDao().getSession(sessionId)?.toModel()

    suspend fun getAttemptsForSession(sessionId: String): List<AttemptRecord> =
        db.sessionDao().getAttemptsForSession(sessionId).map { it.toModel() }

    suspend fun saveVaultNote(title: String, answerText: String, cueHint: String = ""): VaultNote {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val note = VaultNoteEntity(id = id, title = title.trim(), answerText = answerText.trim(), cueHint = cueHint.trim(), createdAt = now)
        val initialCard = FsrsCardState(itemId = id, dueAt = now)
        db.vaultDao().upsertNote(note)
        db.vaultDao().upsertFsrsCard(initialCard.toEntity())
        return VaultNote(id, note.title, note.answerText, note.cueHint, now, initialCard)
    }

    suspend fun reviewVaultNote(noteId: String, score: Float, latencyMs: Long) {
        val current = db.vaultDao().getFsrsCard(noteId)?.toModel()
        val rating = fsrsScheduler.scoreToRating(score, latencyMs)
        val next = fsrsScheduler.review(current, noteId, rating)
        db.vaultDao().upsertFsrsCard(next.toEntity())
    }

    suspend fun deleteVaultNote(noteId: String) {
        db.vaultDao().deleteNote(noteId)
        db.vaultDao().deleteFsrsCard(noteId)
    }

    suspend fun overrideAttemptCorrect(attemptId: String) {
        db.sessionDao().markOverriddenCorrect(attemptId)
    }

    suspend fun updateSettings(transform: (UserSettings) -> UserSettings) {
        settingsStore.update(transform)
    }

    suspend fun exportProgressJson(): String {
        val payload = BackupPayload(
            settings = settings.first(),
            profiles = domainProfiles.first(),
            vaultNotes = vaultNotes.first(),
            sessions = sessions.first(),
            attempts = attempts.first()
        )
        return ProgressBackupManager.encode(payload)
    }

    suspend fun importProgressJson(json: String): Result<String> = runCatching {
        val payload = ProgressBackupManager.decode(json)
        db.domainProfileDao().clear()
        db.vaultDao().clearNotes()
        db.vaultDao().clearCards()
        db.sessionDao().clearAttempts()
        db.sessionDao().clearSessions()

        if (payload.profiles.isNotEmpty()) {
            db.domainProfileDao().upsertAll(payload.profiles.map { it.toEntity() })
        }
        payload.vaultNotes.forEach { note ->
            db.vaultDao().upsertNote(
                VaultNoteEntity(note.id, note.title, note.answerText, note.cueHint, note.createdAt)
            )
            note.fsrsState?.let { fsrs ->
                db.vaultDao().upsertFsrsCard(fsrs.toEntity())
            }
        }
        payload.sessions.forEach { gs ->
            db.sessionDao().insertSession(gs.toEntity())
        }
        if (payload.attempts.isNotEmpty()) {
            db.sessionDao().insertAttempts(payload.attempts.map { it.toEntity() })
        }
        settingsStore.update { payload.settings }

        "${payload.sessions.size} sessions & ${payload.vaultNotes.size} vault notes."
    }

    suspend fun resetAllData() {
        db.domainProfileDao().clear()
        db.vaultDao().clearNotes()
        db.vaultDao().clearCards()
        db.sessionDao().clearAttempts()
        db.sessionDao().clearSessions()
        pausedSessionStore.clear()
        settingsStore.clear()
    }
}

private fun DomainProfileEntity.toModel() = DomainProfile(
    domain = SkillDomain.valueOf(domain),
    rating = rating,
    rollingAccuracy = rollingAccuracy,
    targetLatencyMs = targetLatencyMs,
    consecutiveHighCount = consecutiveHighCount,
    consecutiveLowCount = consecutiveLowCount,
    totalAttempts = totalAttempts,
    lastUpdatedAt = lastUpdatedAt
)

private fun DomainProfile.toEntity() = DomainProfileEntity(
    domain = domain.name,
    rating = rating,
    rollingAccuracy = rollingAccuracy,
    targetLatencyMs = targetLatencyMs,
    consecutiveHighCount = consecutiveHighCount,
    consecutiveLowCount = consecutiveLowCount,
    totalAttempts = totalAttempts,
    lastUpdatedAt = lastUpdatedAt
)

private fun FsrsCardEntity.toModel() = FsrsCardState(
    itemId = itemId,
    stability = stability,
    difficulty = difficulty,
    elapsedDays = elapsedDays,
    scheduledDays = scheduledDays,
    reps = reps,
    lapses = lapses,
    dueAt = dueAt
)

private fun FsrsCardState.toEntity() = FsrsCardEntity(
    itemId = itemId,
    stability = stability,
    difficulty = difficulty,
    elapsedDays = elapsedDays,
    scheduledDays = scheduledDays,
    reps = reps,
    lapses = lapses,
    dueAt = dueAt
)

private fun GameSessionEntity.toModel() = GameSession(
    id = id,
    plannedDurationMin = plannedDurationMin,
    actualDurationSec = actualDurationSec,
    avgAccuracy = avgAccuracy,
    avgLatencyMs = avgLatencyMs,
    longestSpan = longestSpan,
    calibrationScore = calibrationScore,
    levelDeltas = decodeDeltas(levelDeltasCsv),
    insightText = insightText,
    coachTip = coachTip,
    isCalibrationSession = isCalibrationSession,
    startedAt = startedAt,
    endedAt = endedAt
)

private fun GameSession.toEntity() = GameSessionEntity(
    id = id,
    plannedDurationMin = plannedDurationMin,
    actualDurationSec = actualDurationSec,
    avgAccuracy = avgAccuracy,
    avgLatencyMs = avgLatencyMs,
    longestSpan = longestSpan,
    calibrationScore = calibrationScore,
    levelDeltasCsv = encodeDeltas(levelDeltas),
    insightText = insightText,
    coachTip = coachTip,
    isCalibrationSession = isCalibrationSession,
    startedAt = startedAt,
    endedAt = endedAt
)

private fun AttemptRecordEntity.toModel() = AttemptRecord(
    id = id,
    sessionId = sessionId,
    itemId = itemId,
    domain = SkillDomain.valueOf(domain),
    drillType = DrillType.valueOf(drillType),
    promptSummary = promptSummary,
    expectedSummary = expectedSummary,
    transcript = transcript,
    score = score,
    asrConfidence = asrConfidence,
    latencyMs = latencyMs,
    serialPositionIdx = serialPositionIdx,
    sequenceLength = sequenceLength,
    itemScores = if (itemScoresCsv.isBlank()) emptyList() else itemScoresCsv.split(",").mapNotNull { it.toFloatOrNull() },
    confidenceClaim = runCatching { ConfidenceClaim.valueOf(confidenceClaim) }.getOrDefault(ConfidenceClaim.NONE),
    errorType = runCatching { ErrorType.valueOf(errorType) }.getOrDefault(ErrorType.NONE),
    userOverrodeCorrect = userOverrodeCorrect,
    timestamp = timestamp
)

private fun AttemptRecord.toEntity() = AttemptRecordEntity(
    id = id,
    sessionId = sessionId,
    itemId = itemId,
    domain = domain.name,
    drillType = drillType.name,
    promptSummary = promptSummary,
    expectedSummary = expectedSummary,
    transcript = transcript,
    score = score,
    asrConfidence = asrConfidence,
    latencyMs = latencyMs,
    serialPositionIdx = serialPositionIdx,
    sequenceLength = sequenceLength,
    itemScoresCsv = itemScores.joinToString(","),
    confidenceClaim = confidenceClaim.name,
    errorType = errorType.name,
    userOverrodeCorrect = userOverrodeCorrect,
    timestamp = timestamp
)

private fun encodeDeltas(map: Map<SkillDomain, Float>): String =
    map.entries.joinToString(";") { "${it.key.name}:${it.value}" }

private fun decodeDeltas(csv: String): Map<SkillDomain, Float> {
    if (csv.isBlank()) return emptyMap()
    return csv.split(";").mapNotNull { entry ->
        val parts = entry.split(":")
        if (parts.size != 2) return@mapNotNull null
        val domain = runCatching { SkillDomain.valueOf(parts[0]) }.getOrNull() ?: return@mapNotNull null
        val delta = parts[1].toFloatOrNull() ?: return@mapNotNull null
        domain to delta
    }.toMap()
}
