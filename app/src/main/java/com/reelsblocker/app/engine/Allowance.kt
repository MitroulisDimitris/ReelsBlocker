package com.reelsblocker.app.engine

import java.time.LocalDate

/**
 * A daily allowance of Reels, spent automatically: while minutes are left, Reels just
 * play and the clock runs only while a reel is on screen. When it's used up the usual
 * block screen comes back. It resets at midnight; unused time doesn't carry over.
 *
 * Using the allowance never wilts a garden plant: it's time the user chose to allow.
 *
 * Lowering the allowance applies at once; raising it waits [DELAY_MS], like other changes
 * that would loosen the block, so a weak moment can't undo it.
 */
class Allowance(private val store: Store, private val today: () -> LocalDate = LocalDate::now) {

    /** Where the allowance lives; preferences in the app, a plain object in tests. */
    interface Store {
        var minutes: Int
        var day: String?
        var usedMs: Long
        var pendingMinutes: Int?
        var pendingAt: Long
    }

    sealed class Change {
        object Applied : Change()
        data class Staged(val appliesAt: Long) : Change()
    }

    /** Today's allowance in minutes, after promoting a raise that has waited long enough. */
    fun minutes(nowMs: Long = System.currentTimeMillis()): Int {
        val p = store.pendingMinutes
        if (p != null && nowMs >= store.pendingAt + DELAY_MS) {
            store.minutes = p
            store.pendingMinutes = null
        }
        return store.minutes
    }

    fun usedMs(): Long = if (store.day == today().toString()) store.usedMs else 0L

    fun remainingMs(nowMs: Long = System.currentTimeMillis()): Long =
        (minutes(nowMs) * 60_000L - usedMs()).coerceAtLeast(0L)

    /** Counts [ms] of watching against today. Returns what's left. */
    fun spend(ms: Long, nowMs: Long = System.currentTimeMillis()): Long {
        if (ms > 0) {
            val d = today().toString()
            store.usedMs = (if (store.day == d) store.usedMs else 0L) + ms
            store.day = d
        }
        return remainingMs(nowMs)
    }

    fun change(newMinutes: Int, nowMs: Long = System.currentTimeMillis()): Change {
        val current = minutes(nowMs)
        if (newMinutes <= current) {
            store.minutes = newMinutes
            store.pendingMinutes = null
            return Change.Applied
        }
        store.pendingMinutes = newMinutes
        store.pendingAt = nowMs
        return Change.Staged(nowMs + DELAY_MS)
    }

    fun cancelPending() { store.pendingMinutes = null }

    val pending: Int? get() = store.pendingMinutes
    val pendingAppliesAt: Long get() = store.pendingAt + DELAY_MS

    companion object {
        const val DEFAULT_MINUTES = 20
        val CHOICES = listOf(0, 15, 20, 30)
        const val DELAY_MS = 24 * 60 * 60 * 1000L
    }
}
