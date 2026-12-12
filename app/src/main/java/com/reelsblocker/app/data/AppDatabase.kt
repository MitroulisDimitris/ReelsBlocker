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

@Database(
    entities = [BlockEvent::class, IntentionEntry::class, StrugglingEntry::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun blockEventDao(): BlockEventDao
    abstract fun intentionDao(): IntentionDao
    abstract fun strugglingDao(): StrugglingDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "reels_blocker.db"
            ).build().also { INSTANCE = it }
        }
    }
}
