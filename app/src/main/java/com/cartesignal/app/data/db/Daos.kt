package com.cartesignal.app.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    fun flowAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE active = 1 LIMIT 1")
    fun flowActive(): Flow<SessionEntity?>

    @Query("SELECT * FROM sessions WHERE id = :id")
    fun flowById(id: Long): Flow<SessionEntity?>

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getById(id: Long): SessionEntity?

    @Insert
    suspend fun insert(s: SessionEntity): Long

    @Update
    suspend fun update(s: SessionEntity)

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SampleDao {
    @Insert
    suspend fun insert(s: SampleEntity): Long

    @Query("SELECT * FROM samples WHERE source = :source ORDER BY timestamp ASC")
    fun flowBySource(source: String): Flow<List<SampleEntity>>

    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    fun flowBySession(sessionId: Long): Flow<List<SampleEntity>>

    @Query("SELECT * FROM samples WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun listBySession(sessionId: Long): List<SampleEntity>

    @Query("SELECT * FROM samples WHERE source = :source ORDER BY timestamp ASC")
    suspend fun listBySource(source: String): List<SampleEntity>

    @Query("SELECT * FROM samples ORDER BY timestamp ASC")
    suspend fun listAll(): List<SampleEntity>

    @Query("SELECT * FROM samples ORDER BY timestamp DESC LIMIT :limit")
    suspend fun listRecent(limit: Int): List<SampleEntity>

    @Query("SELECT * FROM samples ORDER BY timestamp DESC LIMIT 1")
    fun flowLast(): Flow<SampleEntity?>

    @Query("SELECT * FROM samples WHERE id = :id")
    fun flowById(id: Long): Flow<SampleEntity?>

    @Query("SELECT * FROM samples WHERE id = :id")
    suspend fun getByIdSuspend(id: Long): SampleEntity?

    @Query("SELECT COUNT(*) FROM samples WHERE sessionId = :sessionId")
    fun flowCountBySession(sessionId: Long): Flow<Int>

    @Query("UPDATE samples SET lat = :lat, lon = :lon WHERE id = :id")
    suspend fun updatePosition(id: Long, lat: Double, lon: Double)

    @Query("DELETE FROM samples WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM samples")
    suspend fun countAllSuspend(): Long

    @Query("DELETE FROM samples WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)

    @Query("DELETE FROM samples")
    suspend fun deleteAll()
}

@Dao
interface WifiDao {
    @Insert
    suspend fun insertAll(list: List<WifiScanEntity>)

    @Query("SELECT * FROM wifi_scans WHERE sessionId = :sessionId ORDER BY timestamp DESC")
    fun flowBySession(sessionId: Long): Flow<List<WifiScanEntity>>

    @Query("SELECT * FROM wifi_scans ORDER BY timestamp DESC LIMIT 1")
    fun flowLast(): Flow<WifiScanEntity?>

    @Query("SELECT COUNT(DISTINCT bssid) FROM wifi_scans WHERE sessionId = :sessionId")
    suspend fun uniqueCountBySession(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM wifi_scans WHERE sessionId = :sessionId")
    fun flowCountBySession(sessionId: Long): Flow<Int>

    @Query("DELETE FROM wifi_scans WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)

    @Query("DELETE FROM wifi_scans")
    suspend fun deleteAll()
}

@Dao
interface BtDao {
    @Insert
    suspend fun insertAll(list: List<BtScanEntity>)

    @Query("SELECT * FROM bt_scans WHERE sessionId = :sessionId ORDER BY timestamp DESC")
    fun flowBySession(sessionId: Long): Flow<List<BtScanEntity>>

    @Query("SELECT COUNT(DISTINCT address) FROM bt_scans WHERE sessionId = :sessionId")
    suspend fun uniqueCountBySession(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM bt_scans WHERE sessionId = :sessionId")
    fun flowCountBySession(sessionId: Long): Flow<Int>

    @Query("DELETE FROM bt_scans WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)

    @Query("DELETE FROM bt_scans")
    suspend fun deleteAll()
}

@Dao
interface OfflineMapDao {
    @Insert
    suspend fun insert(m: OfflineMapEntity): Long

    @Update
    suspend fun update(m: OfflineMapEntity)

    @Delete
    suspend fun delete(m: OfflineMapEntity)

    @Query("SELECT * FROM offline_maps ORDER BY createdAt DESC")
    fun flowAll(): Flow<List<OfflineMapEntity>>

    @Query("SELECT * FROM offline_maps WHERE id = :id")
    fun flowById(id: Long): Flow<OfflineMapEntity?>

    @Query("SELECT * FROM offline_maps WHERE id = :id")
    suspend fun getById(id: Long): OfflineMapEntity?

    @Query("DELETE FROM offline_maps WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM offline_maps")
    suspend fun deleteAll()
}

@Dao
interface TransportEventDao {
    @Insert
    suspend fun insert(e: TransportEventEntity): Long

    @Query("SELECT * FROM transport_events WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    fun flowBySession(sessionId: Long): Flow<List<TransportEventEntity>>

    @Query("SELECT * FROM transport_events WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun listBySession(sessionId: Long): List<TransportEventEntity>

    @Query("DELETE FROM transport_events WHERE sessionId = :sessionId")
    suspend fun deleteBySession(sessionId: Long)

    @Query("DELETE FROM transport_events")
    suspend fun deleteAll()
}
