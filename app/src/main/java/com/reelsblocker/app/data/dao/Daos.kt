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


    /** Attempts = blocks that earned credit (the first block in each 15-min window). */
    @Query("SELECT COUNT(*) FROM block_events WHERE timestamp >= :since AND durationSavedMs > 0")
    fun attemptsSince(since: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(durationSavedMs), 0) FROM block_events WHERE timestamp >= :since")
    fun savedMsSince(since: Long): Flow<Long>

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

    @Query("SELECT COUNT(*) AS count, COALESCE(SUM(plannedMinutes), 0) AS minutes " +
           "FROM intentions WHERE timestamp >= :since AND accessGranted = 1")
    fun unlocksSince(since: Long): Flow<UnlockSummary>

    @Query("SELECT * FROM intentions ORDER BY timestamp DESC")
    fun all(): Flow<List<IntentionEntry>>
}

data class UnlockSummary(val count: Int, val minutes: Int)

@Dao
interface StrugglingDao {
    @Insert
    suspend fun insert(entry: StrugglingEntry)

    @Query("SELECT * FROM struggling_log ORDER BY timestamp DESC")
    fun all(): Flow<List<StrugglingEntry>>
}
