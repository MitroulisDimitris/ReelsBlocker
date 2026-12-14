package com.reelsblocker.app.data

import android.content.Context
import com.reelsblocker.app.engine.ScheduleMode
import java.time.LocalTime

/**
 * All app settings stored in SharedPreferences.
 *
 * IMPORTANT — 24h delay mechanism:
 * Every setting has a "pending" twin. When the user requests a change,
 * the new value is written to the pending key along with a timestamp.
 * PendingChangesWorker (WorkManager) promotes pending values to live
 * values exactly 24 hours later.
 *
 * Reading always returns the LIVE value, never the pending one.
 */
class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("rb_settings", Context.MODE_PRIVATE)

    // ── Block mode ────────────────────────────────────────────────────────────

    var blockMode: BlockMode
        get() = BlockMode.valueOf(prefs.getString(KEY_BLOCK_MODE, BlockMode.INTENTION_UNLOCK.name)!!)
        set(value) = prefs.edit().putString(KEY_BLOCK_MODE, value.name).apply()

    var pendingBlockMode: PendingChange<BlockMode>?
        get() {
            val name = prefs.getString(KEY_PENDING_BLOCK_MODE, null) ?: return null
            val ts = prefs.getLong(KEY_PENDING_BLOCK_MODE_TS, 0L)
            return PendingChange(BlockMode.valueOf(name), ts)
        }
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_PENDING_BLOCK_MODE).remove(KEY_PENDING_BLOCK_MODE_TS).apply()
            } else {
                prefs.edit()
                    .putString(KEY_PENDING_BLOCK_MODE, value.value.name)
                    .putLong(KEY_PENDING_BLOCK_MODE_TS, value.scheduledAt)
                    .apply()
            }
        }

    // ── Schedule ──────────────────────────────────────────────────────────────

    var scheduleMode: ScheduleMode
        get() = ScheduleMode.valueOf(prefs.getString(KEY_SCHEDULE_MODE, ScheduleMode.SESSION.name)!!)
        set(value) = prefs.edit().putString(KEY_SCHEDULE_MODE, value.name).apply()

    var sessionDurationMinutes: Int
        get() = prefs.getInt(KEY_SESSION_DURATION, 5)
        set(value) = prefs.edit().putInt(KEY_SESSION_DURATION, value).apply()

    /** The minutes bought by unlocking with a reason; spent only while watching. */
    val unlock: com.reelsblocker.app.engine.UnlockBudget by lazy {
        com.reelsblocker.app.engine.UnlockBudget(object : com.reelsblocker.app.engine.UnlockBudget.Store {
            override var leftMs: Long
                get() = prefs.getLong("unlock_left_ms", 0L)
                set(v) { prefs.edit().putLong("unlock_left_ms", v).apply() }
            override var day: String?
                get() = prefs.getString("unlock_day", null)
                set(v) { prefs.edit().putString("unlock_day", v).apply() }
        })
    }

    /** True while the block screen has muted media; written synchronously so a crash can't lose it. */
    var mutedByBlock: Boolean
        get() = prefs.getBoolean("muted_by_block", false)
        set(value) { prefs.edit().putBoolean("muted_by_block", value).commit() }

    var windowStart: LocalTime
        get() = LocalTime.of(
            prefs.getInt(KEY_WINDOW_START_H, 21),
            prefs.getInt(KEY_WINDOW_START_M, 0)
        )
        set(value) = prefs.edit()
            .putInt(KEY_WINDOW_START_H, value.hour)
            .putInt(KEY_WINDOW_START_M, value.minute)
            .apply()

    var windowEnd: LocalTime
        get() = LocalTime.of(
            prefs.getInt(KEY_WINDOW_END_H, 22),
            prefs.getInt(KEY_WINDOW_END_M, 0)
        )
        set(value) = prefs.edit()
            .putInt(KEY_WINDOW_END_H, value.hour)
            .putInt(KEY_WINDOW_END_M, value.minute)
            .apply()

    // ── Daily allowance ───────────────────────────────────────────────────────

    /** The daily Reels allowance, kept in these preferences. */
    val allowance: com.reelsblocker.app.engine.Allowance by lazy {
        com.reelsblocker.app.engine.Allowance(object : com.reelsblocker.app.engine.Allowance.Store {
            override var minutes: Int
                get() = prefs.getInt("allowance_minutes", com.reelsblocker.app.engine.Allowance.DEFAULT_MINUTES)
                set(v) { prefs.edit().putInt("allowance_minutes", v).apply() }
            override var day: String?
                get() = prefs.getString("allowance_day", null)
                set(v) { prefs.edit().putString("allowance_day", v).apply() }
            override var usedMs: Long
                get() = prefs.getLong("allowance_used_ms", 0L)
                set(v) { prefs.edit().putLong("allowance_used_ms", v).apply() }
            override var pendingMinutes: Int?
                get() = prefs.getInt("allowance_pending", -1).takeIf { it >= 0 }
                set(v) { prefs.edit().putInt("allowance_pending", v ?: -1).apply() }
            override var pendingAt: Long
                get() = prefs.getLong("allowance_pending_at", 0L)
                set(v) { prefs.edit().putLong("allowance_pending_at", v).apply() }
        })
    }

    // ── Grayscale ─────────────────────────────────────────────────────────────

    var grayscaleEnabled: Boolean
        get() = prefs.getBoolean(KEY_GRAYSCALE, false)
        set(value) = prefs.edit().putBoolean(KEY_GRAYSCALE, value).apply()

    // ── Pending schedule changes ───────────────────────────────────────────────

    var pendingScheduleChange: PendingScheduleChange?
        get() {
            val raw = prefs.getString(KEY_PENDING_SCHEDULE, null) ?: return null
            val ts = prefs.getLong(KEY_PENDING_SCHEDULE_TS, 0L)
            return PendingScheduleChange.fromJson(raw, ts)
        }
        set(value) {
            if (value == null) {
                prefs.edit().remove(KEY_PENDING_SCHEDULE).remove(KEY_PENDING_SCHEDULE_TS).apply()
            } else {
                prefs.edit()
                    .putString(KEY_PENDING_SCHEDULE, value.toJson())
                    .putLong(KEY_PENDING_SCHEDULE_TS, value.scheduledAt)
                    .apply()
            }
        }

    // ── First run / onboarding ─────────────────────────────────────────────────

    var onboardingComplete: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING, value).apply()

    // ── Stats ──────────────────────────────────────────────────────────────────

    /** When a block last earned "time saved" credit. Used for the credit cooldown. */
    var lastCreditedBlockAt: Long
        get() = prefs.getLong(KEY_LAST_CREDITED_BLOCK, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CREDITED_BLOCK, value).apply()

    companion object {
        private const val KEY_LAST_CREDITED_BLOCK     = "last_credited_block_at"
        private const val KEY_BLOCK_MODE              = "block_mode"
        private const val KEY_PENDING_BLOCK_MODE      = "pending_block_mode"
        private const val KEY_PENDING_BLOCK_MODE_TS   = "pending_block_mode_ts"
        private const val KEY_SCHEDULE_MODE           = "schedule_mode"
        private const val KEY_SESSION_DURATION        = "session_duration_min"
        private const val KEY_WINDOW_START_H          = "window_start_h"
        private const val KEY_WINDOW_START_M          = "window_start_m"
        private const val KEY_WINDOW_END_H            = "window_end_h"
        private const val KEY_WINDOW_END_M            = "window_end_m"
        private const val KEY_GRAYSCALE               = "grayscale_enabled"
        private const val KEY_PENDING_SCHEDULE        = "pending_schedule"
        private const val KEY_PENDING_SCHEDULE_TS     = "pending_schedule_ts"
        private const val KEY_ONBOARDING              = "onboarding_complete"
    }
}

enum class BlockMode { FULL_BLOCK, INTENTION_UNLOCK }

data class PendingChange<T>(val value: T, val scheduledAt: Long) {
    val appliesAt: Long get() = scheduledAt + DELAY_MS
    val remainingMs: Long get() = appliesAt - System.currentTimeMillis()
    companion object { const val DELAY_MS = 24L * 60 * 60 * 1000 }
}

data class PendingScheduleChange(
    val mode: ScheduleMode,
    val sessionDuration: Int,
    val windowStartH: Int, val windowStartM: Int,
    val windowEndH: Int, val windowEndM: Int,
    val scheduledAt: Long
) {
    fun toJson() = """{"mode":"$mode","dur":$sessionDuration,"sh":$windowStartH,"sm":$windowStartM,"eh":$windowEndH,"em":$windowEndM}"""

    companion object {
        fun fromJson(raw: String, ts: Long): PendingScheduleChange? = try {
            val j = org.json.JSONObject(raw)
            PendingScheduleChange(
                mode = ScheduleMode.valueOf(j.getString("mode")),
                sessionDuration = j.getInt("dur"),
                windowStartH = j.getInt("sh"), windowStartM = j.getInt("sm"),
                windowEndH = j.getInt("eh"), windowEndM = j.getInt("em"),
                scheduledAt = ts
            )
        } catch (_: Exception) { null }
    }
}
