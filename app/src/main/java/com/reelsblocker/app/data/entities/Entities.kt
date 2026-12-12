package com.reelsblocker.app.data.entities

import androidx.room.Entity
import androidx.room.PrimaryKey

/** One blocked Reels encounter — used to compute "time saved" stats. */
@Entity(tableName = "block_events")
data class BlockEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val contextType: String,        // BlockContext.name
    val durationSavedMs: Long = 0   // Estimated time saved (avg Reels session = 15 min)
)

/** An intention submitted during the Intention Unlock flow. */
@Entity(tableName = "intentions")
data class IntentionEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val intentionText: String,
    val plannedMinutes: Int,
    val accessGranted: Boolean
)

/** A "struggling" tap — logged privately, never deletes. */
@Entity(tableName = "struggling_log")
data class StrugglingEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val note: String = ""           // Optional (future: free-text reflection)
)
