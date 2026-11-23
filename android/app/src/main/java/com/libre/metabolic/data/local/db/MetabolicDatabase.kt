package com.libre.metabolic.data.local.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "glucose_readings")
data class GlucoseEntity(
    @PrimaryKey val timestampEpochMs: Long,
    val remoteId: Long,
    val value: Double,
    val trendArrow: String,
    val isError: Boolean
)

@Dao
interface GlucoseDao {
    @Query("SELECT * FROM glucose_readings ORDER BY timestampEpochMs ASC")
    fun observeAll(): Flow<List<GlucoseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(readings: List<GlucoseEntity>)

    @Query("DELETE FROM glucose_readings WHERE timestampEpochMs < :cutoffEpochMs")
    suspend fun deleteOlderThan(cutoffEpochMs: Long)
}

@Database(entities = [GlucoseEntity::class], version = 1, exportSchema = false)
abstract class MetabolicDatabase : RoomDatabase() {
    abstract fun glucoseDao(): GlucoseDao
}
