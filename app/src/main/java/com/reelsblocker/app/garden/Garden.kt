package com.reelsblocker.app.garden

import android.content.Context
import com.reelsblocker.app.data.AppDatabase

/** The app's single garden engine, backed by Room. */
object Garden {
    @Volatile private var engine: GardenEngine? = null

    fun engine(context: Context): GardenEngine = engine ?: synchronized(this) {
        engine ?: GardenEngine(RoomGardenStore(AppDatabase.get(context))).also { engine = it }
    }
}
