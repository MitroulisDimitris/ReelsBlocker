package com.reelsblocker.app.garden

import android.content.Context
import android.content.pm.ApplicationInfo
import com.reelsblocker.app.data.AppDatabase

/** The app's single garden engine, backed by Room. */
object Garden {
    @Volatile private var engine: GardenEngine? = null

    /**
     * Debug builds only: with the "garden_fast_clock" preference set, a garden minute lasts
     * one second, so a 30-min stretch blooms in 30 s. Read once, when the process starts.
     */
    private const val FAST_CLOCK_KEY = "garden_fast_clock"

    fun engine(context: Context): GardenEngine = engine ?: synchronized(this) {
        engine ?: run {
            val app = context.applicationContext
            val debuggable = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
            val fast = debuggable && app.getSharedPreferences("rb_settings", Context.MODE_PRIVATE)
                .getBoolean(FAST_CLOCK_KEY, false)
            GardenEngine(RoomGardenStore(AppDatabase.get(app)), minuteMs = if (fast) 1_000L else 60_000L)
        }.also { engine = it }
    }

    fun dao(context: Context): GardenDao = AppDatabase.get(context).gardenDao()

    /**
     * The time of day the garden shows: the real clock, unless a debug build has the
     * "garden_tod" preference set (DAWN, DAY, DUSK or NIGHT) for testing.
     */
    fun timeOfDay(context: Context): TimeOfDay {
        val app = context.applicationContext
        if (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            app.getSharedPreferences("rb_settings", Context.MODE_PRIVATE).getString("garden_tod", null)
                ?.let { runCatching { TimeOfDay.valueOf(it) }.getOrNull() }?.let { return it }
        }
        return TimeOfDay.at(java.time.LocalDateTime.now())
    }
}
