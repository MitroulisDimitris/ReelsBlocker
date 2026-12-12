package com.reelsblocker.app.engine

import android.content.Context
import com.reelsblocker.app.data.AppPreferences
import java.time.LocalTime

/**
 * Answers one question: "Is Reels access allowed right now?"
 *
 * Two schedule modes (set in AppPreferences):
 *   SESSION  → access only during an active timed session (managed by TimerService)
 *   WINDOW   → access only within a recurring daily time window (e.g. 21:00–22:00)
 *
 * Outside the active schedule, the app is in full block mode.
 */
class ScheduleEngine(private val context: Context) {

    private val prefs = AppPreferences(context)

    /**
     * Returns true if Reels access is permitted at this moment.
     * Does NOT check whether an overlay should show — that is the service's job.
     */
    fun isAccessAllowedNow(): Boolean {
        return when (prefs.scheduleMode) {
            ScheduleMode.SESSION -> {
                // Delegated to TimerService; we just read the shared flag
                prefs.sessionActiveUntil > System.currentTimeMillis()
            }
            ScheduleMode.WINDOW -> {
                val now = LocalTime.now()
                val start = prefs.windowStart
                val end = prefs.windowEnd
                isWithin(now, start, end)
            }
        }
    }

    /** Time-range check handling midnight wrap (e.g. 23:00–01:00). */
    private fun isWithin(now: LocalTime, start: LocalTime, end: LocalTime): Boolean {
        return if (start <= end) {
            now >= start && now <= end
        } else {
            // wraps midnight
            now >= start || now <= end
        }
    }
}

enum class ScheduleMode { SESSION, WINDOW }
