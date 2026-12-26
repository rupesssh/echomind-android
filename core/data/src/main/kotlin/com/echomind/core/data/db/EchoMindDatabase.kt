package com.echomind.core.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import android.content.Context
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "domain_profiles")
data class DomainProfileEntity(
    @PrimaryKey val domain: String,
    val rating: Float,
    val rollingAccuracy: Float,
    val targetLatencyMs: Long,
    val consecutiveHighCount: Int,
    val consecutiveLowCount: Int,
    val totalAttempts: Int,
    val lastUpdatedAt: Long
)

@Entity(tableName = "vault_notes")
data class VaultNoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val answerText: String,
    val cueHint: String,
    val createdAt: Long
)

@Entity(tableName = "fsrs_cards")
data class FsrsCardEntity(
    @PrimaryKey val itemId: String,
    val stability: Float,
    val difficulty: Float,
    val elapsedDays: Int,
    val scheduledDays: Int,
    val reps: Int,
    val lapses: Int,
    val dueAt: Long
)

@Entity(tableName = "game_sessions")
data class GameSessionEntity(
    @PrimaryKey val id: String,
    val plannedDurationMin: Int,
    val actualDurationSec: Int,
    val avgAccuracy: Float,
    val avgLatencyMs: Long,
    val longestSpan: Int,
    val calibrationScore: Float?,
    val levelDeltasCsv: String,
    val insightText: String,
    val coachTip: String,
    val isCalibrationSession: Boolean,
    val startedAt: Long,
    val endedAt: Long
)

@Entity(tableName = "attempt_records")
data class AttemptRecordEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val itemId: String,
    val domain: String,
    val drillType: String,
    val promptSummary: String,
    val expectedSummary: String,
    val transcript: String,
    val score: Float,
    val asrConfidence: Float,
    val latencyMs: Long,
    val serialPositionIdx: Int,
    val sequenceLength: Int,
    val itemScoresCsv: String,
    val confidenceClaim: String,
    val errorType: String,
    val userOverrodeCorrect: Boolean,
    val timestamp: Long
)

@Dao
interface DomainProfileDao {
    @Query("SELECT * FROM domain_profiles")
    fun observeAll(): Flow<List<DomainProfileEntity>>

    @Query("SELECT * FROM domain_profiles")
    suspend fun getAll(): List<DomainProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<DomainProfileEntity>)

    @Query("DELETE FROM domain_profiles")
    suspend fun clear()
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_notes ORDER BY createdAt DESC")
    fun observeNotes(): Flow<List<VaultNoteEntity>>

    @Query("SELECT * FROM fsrs_cards")
    fun observeFsrsCards(): Flow<List<FsrsCardEntity>>

    @Query("SELECT * FROM fsrs_cards WHERE itemId = :itemId LIMIT 1")
    suspend fun getFsrsCard(itemId: String): FsrsCardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: VaultNoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFsrsCard(card: FsrsCardEntity)

    @Query("DELETE FROM vault_notes WHERE id = :id")
    suspend fun deleteNote(id: String)

    @Query("DELETE FROM fsrs_cards WHERE itemId = :id")
    suspend fun deleteFsrsCard(id: String)

    @Query("DELETE FROM vault_notes")
    suspend fun clearNotes()

    @Query("DELETE FROM fsrs_cards")
    suspend fun clearCards()
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM game_sessions ORDER BY startedAt DESC")
    fun observeSessions(): Flow<List<GameSessionEntity>>

    @Query("SELECT * FROM game_sessions WHERE id = :id LIMIT 1")
    suspend fun getSession(id: String): GameSessionEntity?

    @Query("SELECT * FROM attempt_records ORDER BY timestamp DESC")
    fun observeAllAttempts(): Flow<List<AttemptRecordEntity>>

    @Query("SELECT * FROM attempt_records WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getAttemptsForSession(sessionId: String): List<AttemptRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: GameSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttempts(attempts: List<AttemptRecordEntity>)

    @Query("UPDATE attempt_records SET userOverrodeCorrect = 1, score = 1.0, errorType = 'NONE' WHERE id = :attemptId")
    suspend fun markOverriddenCorrect(attemptId: String)

    @Query("DELETE FROM game_sessions")
    suspend fun clearSessions()

    @Query("DELETE FROM attempt_records")
    suspend fun clearAttempts()
}

@Database(
    entities = [
        DomainProfileEntity::class,
        VaultNoteEntity::class,
        FsrsCardEntity::class,
        GameSessionEntity::class,
        AttemptRecordEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class EchoMindDatabase : RoomDatabase() {
    abstract fun domainProfileDao(): DomainProfileDao
    abstract fun vaultDao(): VaultDao
    abstract fun sessionDao(): SessionDao

    companion object {
        fun create(context: Context): EchoMindDatabase =
            Room.databaseBuilder(context.applicationContext, EchoMindDatabase::class.java, "echomind.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
