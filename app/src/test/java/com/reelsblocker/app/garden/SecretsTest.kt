package com.reelsblocker.app.garden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretsTest {
    private val fresh = GardenFacts(ownPlants = 0, filledClearing = false, cameBack = false, keptFourHours = false)
    private val h = 60 * 60 * 1000L

    @Test fun fiveSecretsAtTheStart() {
        assertEquals(
            listOf(Secret.FROG, Secret.CAT, Secret.OWL, Secret.FIREFLIES, Secret.SHOOTING_STAR),
            SecretRules.unlocked(fresh)
        )
    }

    @Test fun moreAppearAsTheGardenGrows() {
        val five = SecretRules.unlocked(fresh.copy(ownPlants = 5))
        assertTrue(Secret.FOX in five && Secret.PLANT_STORY in five)
        assertTrue(Secret.KOI !in five)
        assertTrue(Secret.KOI in SecretRules.unlocked(fresh.copy(ownPlants = 20)))
        assertTrue(Secret.LANTERN in SecretRules.unlocked(fresh.copy(filledClearing = true)))
        assertTrue(Secret.RAINBOW in SecretRules.unlocked(fresh.copy(cameBack = true)))
        assertTrue(Secret.DEER in SecretRules.unlocked(fresh.copy(keptFourHours = true)))
        assertEquals(Secret.values().size, SecretRules.unlocked(GardenFacts(20, true, true, true)).size)
    }

    private fun whisper(
        found: Set<Secret> = emptySet(), hinted: Set<Secret> = emptySet(), visit: Int = 3,
        last: Long = 0L, tod: TimeOfDay = TimeOfDay.DAY, unlocked: List<Secret> = SecretRules.unlocked(fresh)
    ) = SecretRules.whisper(unlocked, found, hinted, visit, nowMs = 100 * h, lastWhisperMs = last, tod = tod)

    @Test fun quietOnTheFirstVisitAndNotTooOften() {
        assertNull(whisper(visit = 1))
        assertTrue(whisper(visit = 2) != null)
        assertNull(whisper(last = 100 * h - 1 * h))
    }

    @Test fun onceEverythingWasHintedItWhispersOnlyEveryFewVisits() {
        val all = SecretRules.unlocked(fresh).toSet()
        assertNull(whisper(hinted = all, visit = 4))
        assertTrue(whisper(hinted = all, visit = 6) != null)
    }

    @Test fun neverHintsAtFoundOnesAndStopsWhenAllAreFound() {
        val all = SecretRules.unlocked(fresh).toSet()
        assertNull(whisper(found = all))
        val left = whisper(found = all - Secret.CAT)
        assertEquals(Secret.CAT, left)
    }

    @Test fun aNewUnlockIsHintedFirst() {
        val start = SecretRules.unlocked(fresh).toSet()
        val now = SecretRules.unlocked(fresh.copy(keptFourHours = true))
        assertEquals(Secret.DEER, whisper(hinted = start, unlocked = now, visit = 4))
    }

    @Test fun prefersHintsThatFitTheHour() {
        val owlOnly = whisper(hinted = setOf(Secret.FROG, Secret.CAT, Secret.FIREFLIES, Secret.SHOOTING_STAR), tod = TimeOfDay.NIGHT)
        assertEquals(Secret.OWL, owlOnly)
        // At midday the owl hint doesn't fit; a fitting one comes first.
        val day = whisper(tod = TimeOfDay.DAY)!!
        assertTrue(day.times == null || TimeOfDay.DAY in day.times!!)
    }
}
