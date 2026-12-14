package com.reelsblocker.app.engine

import java.time.LocalDate

/**
 * The minutes bought by unlocking with a reason. Like the daily allowance they run down
 * only while a reel is on screen, so stepping away doesn't waste them. Whatever is left
 * lapses at midnight, and planting a seed ends it (a plant must not grow while Reels are
 * open).
 */
class UnlockBudget(private val store: Store, private val today: () -> LocalDate = LocalDate::now) {

    interface Store {
        var leftMs: Long
        var day: String?
    }

    /** What's left to watch, 0 if nothing is unlocked. */
    fun leftMs(): Long {
        if (store.day != today().toString()) return 0L
        return store.leftMs.coerceAtLeast(0L)
    }

    /** A new unlock replaces whatever was left of the last one. */
    fun start(minutes: Int) {
        store.day = today().toString()
        store.leftMs = minutes * 60_000L
    }

    /** Spends [ms] of watching. Returns what's left. */
    fun spend(ms: Long): Long {
        val left = (leftMs() - ms.coerceAtLeast(0L)).coerceAtLeast(0L)
        store.leftMs = left
        return left
    }

    fun end() {
        store.leftMs = 0L
    }
}
