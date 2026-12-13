package com.reelsblocker.app.garden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class SkyTest {
    private fun at(m: Int, d: Int, h: Int, mi: Int = 0) = TimeOfDay.at(LocalDateTime.of(2026, m, d, h, mi))

    @Test fun winterDaysAreShort() {
        assertEquals(TimeOfDay.NIGHT, at(12, 13, 6))
        assertEquals(TimeOfDay.DAWN, at(12, 13, 7))
        assertEquals(TimeOfDay.DAY, at(12, 13, 12))
        assertEquals(TimeOfDay.DUSK, at(12, 13, 17))
        assertEquals(TimeOfDay.NIGHT, at(12, 13, 18))
        assertEquals(TimeOfDay.NIGHT, at(12, 13, 2))
    }

    @Test fun summerEveningsAreLong() {
        assertEquals(TimeOfDay.DAY, at(7, 1, 19))
        assertEquals(TimeOfDay.DUSK, at(7, 1, 20, 30))
        assertEquals(TimeOfDay.NIGHT, at(7, 1, 22))
        assertEquals(TimeOfDay.DAWN, at(7, 1, 5, 30))
    }

    @Test fun moonPhaseMatchesKnownDates() {
        // Full moons: 3 Mar 2026 and 24 Dec 2026. New moon: 9 Dec 2026.
        assertTrue(Moon.isFull(LocalDate.of(2026, 3, 3)))
        assertTrue(Moon.isFull(LocalDate.of(2026, 12, 24)))
        assertFalse(Moon.isFull(LocalDate.of(2026, 12, 13)))
        val newMoon = Moon.phase(LocalDate.of(2026, 12, 9))
        assertTrue("phase $newMoon", newMoon < 0.05 || newMoon > 0.95)
    }
}
