package com.reelsblocker.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AllowanceTest {
    private class Mem : Allowance.Store {
        override var minutes = Allowance.DEFAULT_MINUTES
        override var day: String? = null
        override var usedMs = 0L
        override var pendingMinutes: Int? = null
        override var pendingAt = 0L
    }

    private val min = 60_000L
    private var date = LocalDate.of(2026, 12, 13)
    private val store = Mem()
    private val a = Allowance(store) { date }

    @Test fun startsWithTheFullAllowance() {
        assertEquals(20 * min, a.remainingMs(0))
    }

    @Test fun onlyWatchingIsCounted() {
        a.spend(5 * min, 0)
        a.spend(30_000, 0)
        assertEquals(14 * min + 30_000, a.remainingMs(0))
    }

    @Test fun neverBelowZero() {
        assertEquals(0L, a.spend(25 * min, 0))
    }

    @Test fun resetsAtMidnight() {
        a.spend(20 * min, 0)
        assertEquals(0L, a.remainingMs(0))
        date = date.plusDays(1)
        assertEquals(20 * min, a.remainingMs(0))
        a.spend(min, 0)
        assertEquals(19 * min, a.remainingMs(0))
    }

    @Test fun loweringAppliesAtOnce() {
        assertTrue(a.change(15, 0) is Allowance.Change.Applied)
        assertEquals(15, a.minutes(0))
        assertTrue(a.change(0, 0) is Allowance.Change.Applied)
        assertEquals(0L, a.remainingMs(0))
    }

    @Test fun raisingWaitsADay() {
        val c = a.change(30, 1_000L)
        assertEquals(Allowance.Change.Staged(1_000L + Allowance.DELAY_MS), c)
        assertEquals(20, a.minutes(1_000L + Allowance.DELAY_MS - 1))
        assertEquals(30, a.minutes(1_000L + Allowance.DELAY_MS))
        assertNull(a.pending)
    }

    @Test fun loweringCancelsAWaitingRaise() {
        a.change(30, 0)
        a.change(15, 10)
        assertNull(a.pending)
        assertEquals(15, a.minutes(Allowance.DELAY_MS * 2))
    }
}
