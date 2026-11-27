package com.libre.metabolic.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "glucose_readings",
    primaryKeys = ["timestampEpochMs", "isCalibration"]
)
data class GlucoseEntity(
    val timestampEpochMs: Long,
    val remoteId: Long = 0L,
    val value: Double,
    val trendArrow: String = "→",
    val isError: Boolean = false,
    val isCalibration: Boolean = false
)

@Entity(
    tableName = "meal_events",
    indices = [Index(value = ["timestampEpochMs"])]
)
data class MealEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long,
    val carbsGrams: Double?,
    val description: String?,
    val source: String = "Manual"
)

@Entity(
    tableName = "insulin_events",
    indices = [Index(value = ["timestampEpochMs"])]
)
data class InsulinEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long,
    val units: Double?,
    val type: String,
    val source: String = "Manual"
)

@Entity(
    tableName = "context_events",
    indices = [Index(value = ["timestampEpochMs"])]
)
data class ContextEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampEpochMs: Long,
    val insightId: Long?,
    val eventType: String,
    val description: String?,
    val alertPrompt: String? = null
)

@Entity(tableName = "metabolic_profiles")
data class MetabolicProfileEntity(
    @PrimaryKey val id: Int = 1,
    val targetMin: Double = 70.0,
    val targetMax: Double = 180.0,
    val age: Int? = null,
    val weight: Double? = null,
    val heightCm: Double? = null
)

@Entity(tableName = "taco_chunks")
data class TacoChunkEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "rowid")
    val rowId: Int = 0,
    val content: String
)

@Fts4(contentEntity = TacoChunkEntity::class)
@Entity(tableName = "taco_chunks_fts")
data class TacoChunkFtsEntity(
    val content: String
)

@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["sessionId"])]
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String,
    val content: String,
    val timestampMs: Long,
    val imageUri: String? = null,
    val executedToolsJson: String = "[]",
    val isLiveTranscript: Boolean = false
)

@Entity(
    tableName = "insights",
    indices = [
        Index(value = ["status", "createdAtMs"]),
        Index(value = ["ruleKey"])
    ]
)
data class InsightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String? = null,
    val text: String,
    val type: String = "info",
    val source: String = "ai",
    val ruleKey: String = "",
    val patternInsightId: Long? = null,
    val optionsJson: String = "[]",
    val status: String = "ACTIVE",
    val chosenAction: String? = null,
    val feedbackNote: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long? = null
)

@Dao
interface GlucoseDao {
    @Query("SELECT * FROM glucose_readings ORDER BY timestampEpochMs ASC")
    fun observeAll(): Flow<List<GlucoseEntity>>

    @Query("SELECT * FROM glucose_readings ORDER BY timestampEpochMs ASC")
    suspend fun getAllReadings(): List<GlucoseEntity>

    @Query("SELECT * FROM glucose_readings WHERE timestampEpochMs >= :sinceEpochMs AND isError = 0 AND isCalibration = 0 ORDER BY timestampEpochMs ASC")
    suspend fun getReadingsSince(sinceEpochMs: Long): List<GlucoseEntity>

    @Query("SELECT * FROM glucose_readings WHERE timestampEpochMs >= :sinceEpochMs AND isError = 0 ORDER BY timestampEpochMs ASC")
    suspend fun getAllValidReadingsSince(sinceEpochMs: Long): List<GlucoseEntity>

    @Query("SELECT * FROM glucose_readings WHERE timestampEpochMs BETWEEN :startMs AND :endMs ORDER BY timestampEpochMs ASC")
    suspend fun getReadingsBetween(startMs: Long, endMs: Long): List<GlucoseEntity>

    @Query("SELECT * FROM glucose_readings WHERE isCalibration = 1 ORDER BY timestampEpochMs DESC LIMIT 10")
    suspend fun getRecentCapillaries(): List<GlucoseEntity>

    @Query("DELETE FROM glucose_readings WHERE timestampEpochMs = :timestampEpochMs AND isCalibration = 1")
    suspend fun deleteByTimestamp(timestampEpochMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(readings: List<GlucoseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reading: GlucoseEntity)

    @Query("SELECT * FROM glucose_readings ORDER BY timestampEpochMs DESC LIMIT 1")
    suspend fun getLatestReading(): GlucoseEntity?

    @Query("SELECT * FROM glucose_readings WHERE isError = 0 ORDER BY timestampEpochMs DESC LIMIT :limit")
    suspend fun getRecentValidReadings(limit: Int): List<GlucoseEntity>

    @Query("DELETE FROM glucose_readings WHERE timestampEpochMs < :cutoffEpochMs")
    suspend fun deleteOlderThan(cutoffEpochMs: Long): Int
}

@Dao
interface MealDao {
    @Query("SELECT * FROM meal_events WHERE timestampEpochMs >= :sinceEpochMs ORDER BY timestampEpochMs DESC")
    suspend fun getMealsSince(sinceEpochMs: Long): List<MealEntity>

    @Query("SELECT * FROM meal_events ORDER BY timestampEpochMs DESC LIMIT 10")
    suspend fun getRecentMeals(): List<MealEntity>

    @Query("SELECT timestampEpochMs FROM meal_events")
    suspend fun getAllTimestamps(): List<Long>

    @Query("SELECT * FROM meal_events")
    suspend fun getAllMeals(): List<MealEntity>

    @Query("SELECT * FROM meal_events WHERE timestampEpochMs BETWEEN :startMs AND :endMs ORDER BY timestampEpochMs ASC")
    suspend fun getMealsBetween(startMs: Long, endMs: Long): List<MealEntity>

    @Insert
    suspend fun insert(meal: MealEntity): Long

    @Insert
    suspend fun insertAll(meals: List<MealEntity>)

    @Update
    suspend fun updateAll(meals: List<MealEntity>)

    @Query("DELETE FROM meal_events WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM meal_events WHERE source = :source AND timestampEpochMs BETWEEN :startMs AND :endMs")
    suspend fun deleteBySourceInWindow(source: String, startMs: Long, endMs: Long)
}

@Dao
interface InsulinDao {
    @Query("SELECT * FROM insulin_events WHERE timestampEpochMs >= :sinceEpochMs ORDER BY timestampEpochMs DESC")
    suspend fun getInsulinsSince(sinceEpochMs: Long): List<InsulinEntity>

    @Query("SELECT * FROM insulin_events ORDER BY timestampEpochMs DESC LIMIT 10")
    suspend fun getRecentInsulins(): List<InsulinEntity>

    @Query("SELECT timestampEpochMs || '|' || type FROM insulin_events")
    suspend fun getExistingKeys(): List<String>

    @Query("SELECT * FROM insulin_events")
    suspend fun getAllInsulins(): List<InsulinEntity>

    @Query("SELECT * FROM insulin_events WHERE timestampEpochMs BETWEEN :startMs AND :endMs ORDER BY timestampEpochMs ASC")
    suspend fun getInsulinsBetween(startMs: Long, endMs: Long): List<InsulinEntity>

    @Insert
    suspend fun insert(insulin: InsulinEntity): Long

    @Insert
    suspend fun insertAll(insulins: List<InsulinEntity>)

    @Update
    suspend fun updateAll(insulins: List<InsulinEntity>)

    @Query("DELETE FROM insulin_events WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM insulin_events WHERE source = :source AND timestampEpochMs BETWEEN :startMs AND :endMs")
    suspend fun deleteBySourceInWindow(source: String, startMs: Long, endMs: Long)
}

@Dao
interface ContextEventDao {
    @Query("SELECT * FROM context_events ORDER BY timestampEpochMs DESC LIMIT 10")
    suspend fun getRecentEvents(): List<ContextEventEntity>

    @Query("SELECT * FROM context_events WHERE timestampEpochMs >= :sinceEpochMs ORDER BY timestampEpochMs DESC")
    suspend fun getEventsSince(sinceEpochMs: Long): List<ContextEventEntity>

    @Query("SELECT * FROM context_events WHERE timestampEpochMs BETWEEN :startMs AND :endMs ORDER BY timestampEpochMs ASC")
    suspend fun getEventsBetween(startMs: Long, endMs: Long): List<ContextEventEntity>

    @Query("SELECT timestampEpochMs || '|' || eventType FROM context_events")
    suspend fun getExistingKeys(): List<String>

    @Query("SELECT * FROM context_events")
    suspend fun getAllEvents(): List<ContextEventEntity>

    @Insert
    suspend fun insert(event: ContextEventEntity): Long

    @Insert
    suspend fun insertAll(events: List<ContextEventEntity>)

    @Query("DELETE FROM context_events WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM metabolic_profiles WHERE id = 1")
    suspend fun getProfile(): MetabolicProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: MetabolicProfileEntity)
}

@Dao
interface TacoDao {
    @Query("SELECT COUNT(*) FROM taco_chunks")
    suspend fun countChunks(): Int

    @Insert
    suspend fun insertChunks(chunks: List<TacoChunkEntity>)

    @Query("DELETE FROM taco_chunks")
    suspend fun clearChunks()

    @Query(
        """
        SELECT taco_chunks.content FROM taco_chunks
        JOIN taco_chunks_fts ON taco_chunks.rowid = taco_chunks_fts.rowid
        WHERE taco_chunks_fts MATCH :ftsQuery
        LIMIT 12
        """
    )
    suspend fun searchFts(ftsQuery: String): List<String>
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_sessions ORDER BY updatedAtMs DESC")
    fun observeSessions(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): ChatSessionEntity?

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    fun observeMessagesForSession(sessionId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    suspend fun getMessagesForSession(sessionId: String): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_sessions ORDER BY updatedAtMs DESC")
    suspend fun getAllSessions(): List<ChatSessionEntity>

    @Query("SELECT * FROM chat_messages ORDER BY timestampMs ASC")
    suspend fun getAllMessages(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessageIfAbsent(message: ChatMessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSessionIfAbsent(session: ChatSessionEntity): Long

    @Query("UPDATE chat_sessions SET title = :title, updatedAtMs = :updatedAtMs WHERE id = :sessionId")
    suspend fun updateSessionMetadata(sessionId: String, title: String, updatedAtMs: Long)

    @Transaction
    suspend fun upsertSession(session: ChatSessionEntity) {
        val inserted = insertSessionIfAbsent(session)
        if (inserted == -1L) {
            updateSessionMetadata(session.id, session.title, session.updatedAtMs)
        }
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("DELETE FROM chat_sessions")
    suspend fun clearAllSessions()

    @Query("DELETE FROM chat_messages WHERE sessionId NOT IN (SELECT id FROM chat_sessions)")
    suspend fun deleteOrphanedMessages(): Int
}

@Dao
interface InsightDao {
    @Query("SELECT * FROM insights WHERE status = 'ACTIVE' ORDER BY createdAtMs DESC")
    fun observeActiveInsights(): Flow<List<InsightEntity>>

    @Query("SELECT * FROM insights WHERE status = 'ACTIVE' ORDER BY createdAtMs DESC")
    suspend fun getActiveInsights(): List<InsightEntity>

    @Query("SELECT * FROM insights WHERE status = 'VETOED' ORDER BY updatedAtMs DESC")
    fun observeVetoedInsights(): Flow<List<InsightEntity>>

    @Query("SELECT * FROM insights WHERE status = 'VETOED' ORDER BY updatedAtMs DESC")
    suspend fun getVetoedInsights(): List<InsightEntity>

    @Query("SELECT * FROM insights WHERE status = 'DENIED' ORDER BY updatedAtMs DESC LIMIT 15")
    suspend fun getRecentDeniedInsights(): List<InsightEntity>

    @Query("SELECT * FROM insights WHERE status IN ('ACCEPTED', 'DENIED', 'CANCELLED') AND (expiresAtMs IS NULL OR expiresAtMs > :nowMs)")
    suspend fun getActiveSuppressions(nowMs: Long): List<InsightEntity>

    @Query("SELECT * FROM insights WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): InsightEntity?

    @Query("SELECT * FROM insights ORDER BY createdAtMs DESC")
    suspend fun getAllInsights(): List<InsightEntity>

    @Insert
    suspend fun insert(insight: InsightEntity): Long

    @Insert
    suspend fun insertAll(insights: List<InsightEntity>)

    @Update
    suspend fun update(insight: InsightEntity)

    @Query("DELETE FROM insights WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM insights WHERE status IN ('ACCEPTED', 'DENIED', 'CANCELLED') AND expiresAtMs IS NOT NULL AND expiresAtMs < :cutoffMs")
    suspend fun deleteExpiredTransient(cutoffMs: Long): Int

    @Query("DELETE FROM insights WHERE status IN ('ACCEPTED', 'DENIED', 'CANCELLED') AND updatedAtMs < :olderThanMs")
    suspend fun deleteOldResolved(olderThanMs: Long): Int
}

@Database(
    entities = [
        GlucoseEntity::class,
        MealEntity::class,
        InsulinEntity::class,
        ContextEventEntity::class,
        MetabolicProfileEntity::class,
        TacoChunkEntity::class,
        TacoChunkFtsEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        InsightEntity::class
    ],
    version = 8,
    exportSchema = true
)
abstract class MetabolicDatabase : RoomDatabase() {
    abstract fun glucoseDao(): GlucoseDao
    abstract fun mealDao(): MealDao
    abstract fun insulinDao(): InsulinDao
    abstract fun contextEventDao(): ContextEventDao
    abstract fun profileDao(): ProfileDao
    abstract fun tacoDao(): TacoDao
    abstract fun chatDao(): ChatDao
    abstract fun insightDao(): InsightDao
}
