package com.reelsblocker.app.garden

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.migration.Migration
import com.reelsblocker.app.data.AppDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface GardenDao {
    @Query("SELECT * FROM stretches WHERE id = :id")
    fun stretch(id: Long): Stretch?

    @Query("SELECT * FROM stretches WHERE status = :status")
    fun stretchesWithStatus(status: String): List<Stretch>

    @Insert
    fun insertStretch(stretch: Stretch): Long

    @Update
    fun updateStretch(stretch: Stretch)

    @Query("SELECT * FROM plants WHERE season = :season")
    fun plantsInSeason(season: String): List<Plant>

    @Insert
    fun insertPlant(plant: Plant): Long

    @Query("SELECT DISTINCT season FROM plants ORDER BY plantedAt DESC")
    fun seasons(): List<String>

    /** Emits whenever the garden changes, so screens can re-read the snapshot. */
    @Query("SELECT (SELECT COUNT(*) FROM stretches) + (SELECT COUNT(*) FROM plants) + " +
           "(SELECT COALESCE(SUM(LENGTH(status)), 0) FROM stretches)")
    fun changes(): Flow<Int>
}

class RoomGardenStore(private val db: AppDatabase) : GardenStore {
    private val dao = db.gardenDao()
    override fun <T> transaction(block: () -> T): T = db.runInTransaction<T> { block() }
    override fun stretch(id: Long) = dao.stretch(id)
    override fun stretchesWithStatus(status: Stretch.Status) = dao.stretchesWithStatus(status.name)
    override fun insertStretch(stretch: Stretch) = dao.insertStretch(stretch)
    override fun updateStretch(stretch: Stretch) = dao.updateStretch(stretch)
    override fun plantsInSeason(season: String) = dao.plantsInSeason(season)
    override fun insertPlant(plant: Plant) = dao.insertPlant(plant)
    override fun seasons() = dao.seasons()
}

/** v1 → v2: adds the garden. Existing stats and logs are untouched. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `stretches` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`speciesId` TEXT NOT NULL, `startedAt` INTEGER NOT NULL, " +
                "`durationMin` INTEGER NOT NULL, `endsAt` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL, `endedAt` INTEGER, `mended` INTEGER NOT NULL, " +
                "`revivedBy` INTEGER)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `plants` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `stretchId` INTEGER, " +
                "`speciesId` TEXT NOT NULL, `season` TEXT NOT NULL, `spot` INTEGER NOT NULL, " +
                "`plantedAt` INTEGER NOT NULL, `mended` INTEGER NOT NULL, `wild` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_plants_season_spot` ON `plants` (`season`, `spot`)")
    }
}
