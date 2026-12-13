package com.reelsblocker.app.engine

import android.content.Context
import com.reelsblocker.app.data.AppPreferences
import java.time.LocalTime

/**
 * Answers one question: "Is Reels access allowed right now?"
 *
 * Two schedule modes (set in AppPreferences):
 *   SESSION  → access only during an unlocked session (counted down by SessionPill)
 *   WINDOW   → access within a recurring daily time window (e.g. 21:00–22:00), or
 *              during an unlocked session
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
        // An unlocked session (the reason + breathing flow) counts in every schedule mode.
        if (prefs.sessionActiveUntil > System.currentTimeMillis()) return true
        return when (prefs.scheduleMode) {
            ScheduleMode.SESSION -> false
            ScheduleMode.WINDOW -> isWithin(LocalTime.now(), prefs.windowStart, prefs.windowEnd)
        }
    }

    /**
     * Would Reels be open at any point between [fromMs] and [toMs] without an unlock?
     * A garden stretch must not grow through that time, or it would grow while Reels play.
     */
    fun reelsOpenDuring(fromMs: Long, toMs: Long): Boolean {
        if (prefs.sessionActiveUntil > fromMs) return true
        if (prefs.scheduleMode != ScheduleMode.WINDOW) return false
        val zone = java.time.ZoneId.systemDefault()
        var t = fromMs
        while (t <= toMs) {
            val time = java.time.Instant.ofEpochMilli(t).atZone(zone).toLocalTime()
            if (isWithin(time, prefs.windowStart, prefs.windowEnd)) return true
            t += 60_000L
        }
        return false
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
