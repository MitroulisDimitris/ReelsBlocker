package com.reelsblocker.app.garden

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One stretch: a seed the user chose to protect for [durationMin] minutes.
 *
 * Status moves GROWING → BLOOMED (time reached) → PLANTED (placed in the garden),
 * or GROWING → WILTED (unlocked Reels or gave up). A wilted stretch waits in the
 * nursery; the next completed stretch nurses it back (BLOOMED, [mended] = true).
 */
@Entity(tableName = "stretches")
data class Stretch(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val speciesId: String,
    val startedAt: Long,
    val durationMin: Int,
    val endsAt: Long,
    val status: String = Status.GROWING.name,
    /** When it bloomed, wilted or was revived. */
    val endedAt: Long? = null,
    val mended: Boolean = false,
    /** The stretch whose completion revived this one. */
    val revivedBy: Long? = null
) {
    val state: Status get() = Status.valueOf(status)

    fun progressAt(now: Long): Float =
        ((now - startedAt).toFloat() / (endsAt - startedAt)).coerceIn(0f, 1f)

    enum class Status { GROWING, BLOOMED, WILTED, PLANTED }
}

/** A plant standing in a season's garden. Wild starters have no stretch and aren't the user's. */
@Entity(
    tableName = "plants",
    indices = [Index(value = ["season", "spot"], unique = true)]
)
data class Plant(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val stretchId: Long?,
    val speciesId: String,
    val season: String,
    val spot: Int,
    val plantedAt: Long,
    val mended: Boolean = false,
    val wild: Boolean = false
)

/** Persistence the engine needs. Room in the app, an in-memory map in tests. Blocking calls. */
interface GardenStore {
    fun <T> transaction(block: () -> T): T
    fun stretch(id: Long): Stretch?
    fun stretchesWithStatus(status: Stretch.Status): List<Stretch>
    fun insertStretch(stretch: Stretch): Long
    fun updateStretch(stretch: Stretch)
    fun plantsInSeason(season: String): List<Plant>
    fun insertPlant(plant: Plant): Long
    /** Seasons that have at least one plant, newest first. */
    fun seasons(): List<String>
}
