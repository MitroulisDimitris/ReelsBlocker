package com.reelsblocker.app.data.dao

import androidx.room.*
import com.reelsblocker.app.data.entities.BlockEvent
import com.reelsblocker.app.data.entities.IntentionEntry
import com.reelsblocker.app.data.entities.StrugglingEntry
import kotlinx.coroutines.flow.Flow

@Dao
interface BlockEventDao {
    @Insert
    suspend fun insert(event: BlockEvent)

    /** Total estimated milliseconds saved today (midnight–now). */
    @Query("SELECT SUM(durationSavedMs) FROM block_events WHERE timestamp >= :since")
    suspend fun totalSavedMsSince(since: Long): Long?

    @Query("SELECT * FROM block_events ORDER BY timestamp DESC LIMIT 100")
    fun recent(): Flow<List<BlockEvent>>
}

@Dao
interface IntentionDao {
    @Insert
    suspend fun insert(entry: IntentionEntry)

    /** Returns the last N intention texts — used for duplicate detection. */
    @Query("SELECT intentionText FROM intentions ORDER BY timestamp DESC LIMIT :n")
    suspend fun lastNTexts(n: Int): List<String>

    @Query("SELECT * FROM intentions ORDER BY timestamp DESC")
    fun all(): Flow<List<IntentionEntry>>
}

@Dao
interface StrugglingDao {
    @Insert
    suspend fun insert(entry: StrugglingEntry)

    @Query("SELECT * FROM struggling_log ORDER BY timestamp DESC")
    fun all(): Flow<List<StrugglingEntry>>
}
