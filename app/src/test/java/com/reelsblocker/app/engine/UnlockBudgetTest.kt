package com.reelsblocker.app.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class UnlockBudgetTest {

    private class Mem : UnlockBudget.Store {
        override var leftMs = 0L
        override var day: String? = null
    }

    private var day = LocalDate.of(2026, 12, 14)
    private val budget = UnlockBudget(Mem()) { day }

    @Test fun nothingUnlockedAtFirst() = assertEquals(0L, budget.leftMs())

    @Test fun onlyWatchingSpendsIt() {
        budget.start(5)
        assertEquals(300_000L, budget.leftMs())
        // Time away from Reels isn't spent: only what the service charges counts.
        budget.spend(60_000L)
        assertEquals(240_000L, budget.leftMs())
    }

    @Test fun neverBelowZero() {
        budget.start(5)
        assertEquals(0L, budget.spend(999_999L))
        assertEquals(0L, budget.leftMs())
    }

    @Test fun lapsesAtMidnight() {
        budget.start(10)
        day = day.plusDays(1)
        assertEquals(0L, budget.leftMs())
    }

    @Test fun aNewUnlockReplacesTheOld() {
        budget.start(10)
        budget.spend(30_000L)
        budget.start(5)
        assertEquals(300_000L, budget.leftMs())
    }

    @Test fun endingClearsIt() {
        budget.start(15)
        budget.end()
        assertEquals(0L, budget.leftMs())
    }
}
