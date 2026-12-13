package com.reelsblocker.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.reelsblocker.app.data.dao.BlockEventDao
import com.reelsblocker.app.data.dao.IntentionDao
import com.reelsblocker.app.data.dao.StrugglingDao
import com.reelsblocker.app.data.entities.BlockEvent
import com.reelsblocker.app.data.entities.IntentionEntry
import com.reelsblocker.app.data.entities.StrugglingEntry
import com.reelsblocker.app.garden.GardenDao
import com.reelsblocker.app.garden.MIGRATION_1_2
import com.reelsblocker.app.garden.Plant
import com.reelsblocker.app.garden.Stretch

@Database(
    entities = [BlockEvent::class, IntentionEntry::class, StrugglingEntry::class, Stretch::class, Plant::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun blockEventDao(): BlockEventDao
    abstract fun intentionDao(): IntentionDao
    abstract fun strugglingDao(): StrugglingDao
    abstract fun gardenDao(): GardenDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "reels_blocker.db"
            ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
        }
    }
}
