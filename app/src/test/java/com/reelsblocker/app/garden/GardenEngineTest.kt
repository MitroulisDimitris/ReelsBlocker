package com.reelsblocker.app.garden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class MemoryStore : GardenStore {
    val stretches = linkedMapOf<Long, Stretch>()
    val plants = linkedMapOf<Long, Plant>()
    private var nextId = 1L
    override fun <T> transaction(block: () -> T): T = block()
    override fun stretch(id: Long) = stretches[id]
    override fun stretchesWithStatus(status: Stretch.Status) = stretches.values.filter { it.state == status }
    override fun insertStretch(stretch: Stretch): Long { val id = nextId++; stretches[id] = stretch.copy(id = id); return id }
    override fun updateStretch(stretch: Stretch) { stretches[stretch.id] = stretch }
    override fun plantsInSeason(season: String) = plants.values.filter { it.season == season }
    override fun insertPlant(plant: Plant): Long {
        check(plants.values.none { it.season == plant.season && it.spot == plant.spot }) { "unique index" }
        val id = nextId++; plants[id] = plant.copy(id = id); return id
    }
    override fun seasons() = plants.values.sortedByDescending { it.plantedAt }.map { it.season }.distinct()
}

class GardenEngineTest {
    private val min = 60_000L
    private lateinit var store: MemoryStore
    private var now = at(2026, 12, 13, 20, 0)
    private lateinit var engine: GardenEngine

    private fun at(y: Int, m: Int, d: Int, h: Int, mi: Int) =
        LocalDateTime.of(y, m, d, h, mi).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Before fun setUp() {
        store = MemoryStore()
        engine = GardenEngine(store, clock = { now }, zone = ZoneOffset.UTC)
    }

    /** Starts a seed; with only [minutes], one of that length (each plant is its own time). */
    private fun start(species: String? = null, minutes: Int = 60): Stretch {
        val id = species ?: SpeciesCatalog.all.first { it.minutes == minutes && it.season == null }.id
        return (engine.startStretch(id) as GardenEngine.StartResult.Started).stretch
    }

    // ── growing and blooming ──────────────────────────────────────────────────

    @Test fun stretchGrowsWithTime() {
        start(minutes = 120)
        now += 30 * min
        val g = engine.snapshot().growing!!
        assertEquals(0.25f, g.progress, 0.001f)
        assertEquals(90 * min, g.remainingMs)
    }

    @Test fun bloomsWhenTimeIsReached() {
        val s = start(minutes = 30)
        now += 30 * min
        val settled = engine.reconcile()
        assertEquals(listOf(s.id), settled.bloomed.map { it.id })
        val snap = engine.snapshot()
        assertNull(snap.growing)
        assertEquals(listOf(s.id), snap.waiting.map { it.id })
    }

    @Test fun bloomsEvenIfNobodyLookedForHours() {
        start(minutes = 30)
        now += 9 * 60 * min  // phone off overnight
        assertEquals(1, engine.snapshot().waiting.size)
    }

    @Test fun onlyOneStretchAtATime() {
        val first = start()
        val r = engine.startStretch("daisy")
        assertTrue(r is GardenEngine.StartResult.AlreadyGrowing)
        assertEquals(first.id, (r as GardenEngine.StartResult.AlreadyGrowing).stretch.id)
    }

    @Test fun canStartAgainAfterBloom() {
        start(minutes = 30)
        now += 31 * min
        assertTrue(engine.startStretch("daisy") is GardenEngine.StartResult.Started)
    }

    @Test fun rejectsUnknownSpecies() {
        assertTrue(engine.startStretch("cactus") is GardenEngine.StartResult.UnknownSpecies)
    }

    // ── species availability ──────────────────────────────────────────────────

    @Test fun eachStretchLastsItsSeedsTime() {
        for ((id, minutes) in listOf("daisy" to 30, "tulip" to 60, "lavender" to 120, "olive" to 240)) {
            val s = (engine.startStretch(id) as GardenEngine.StartResult.Started).stretch
            assertEquals(minutes, s.durationMin)
            assertEquals(s.startedAt + minutes * min, s.endsAt)
            now += minutes * min
            engine.reconcile()
        }
    }

    @Test fun everySpeciesIsOneOfThePromiseLengths() {
        for (sp in SpeciesCatalog.all) assertTrue(sp.id, sp.minutes in GardenRules.DURATIONS)
        // Trees are the rare ones, and the longest promise.
        for (sp in SpeciesCatalog.all.filter { it.rare }) assertEquals(sp.id, 240, sp.minutes)
        // Every season offers a seed of every length.
        for (kind in Season.Kind.values()) {
            val season = SpeciesCatalog.all.filter { it.season == null || it.season == kind }
            assertEquals(kind.name, GardenRules.DURATIONS, season.map { it.minutes }.distinct().sorted())
        }
    }

    @Test fun seasonalPlantsOnlyInTheirSeason() {
        assertTrue(engine.startStretch("poppy") is GardenEngine.StartResult.NotAvailable) // summer, now winter
        assertTrue(engine.startStretch("snowdrop") is GardenEngine.StartResult.Started)
    }

    // ── the stake: unlocking ──────────────────────────────────────────────────

    @Test fun unlockingWiltsAGrowingSprout() {
        val s = start()
        now += 10 * min
        val w = engine.onUnlock()!!
        assertEquals(s.id, w.id)
        val snap = engine.snapshot()
        assertNull(snap.growing)
        assertEquals(listOf(s.id), snap.nursery.map { it.id })
    }

    @Test fun unlockingAfterTheEndTimeDoesNotWilt() {
        start(minutes = 30)
        now += 31 * min  // bloomed while nobody looked, then the user unlocks
        assertNull(engine.onUnlock())
        assertEquals(1, engine.snapshot().waiting.size)
        assertTrue(engine.snapshot().nursery.isEmpty())
    }

    @Test fun unlockingWithNothingGrowingDoesNothing() {
        assertNull(engine.onUnlock())
    }

    @Test fun givingUpWiltsToo() {
        start()
        assertEquals(Stretch.Status.WILTED, engine.giveUp()!!.state)
    }

    // ── nursing a wilted sprout back ──────────────────────────────────────────

    @Test fun nextCompletedStretchRevivesTheWiltedOne() {
        val wilted = start("basil")
        engine.onUnlock()
        val next = start("daisy", 30)
        now += 30 * min
        val settled = engine.reconcile()
        assertEquals(listOf(next.id), settled.bloomed.map { it.id })
        assertEquals(listOf(wilted.id), settled.revived.map { it.id })
        val revived = store.stretch(wilted.id)!!
        assertTrue(revived.mended)
        assertEquals(next.id, revived.revivedBy)
        val snap = engine.snapshot()
        assertEquals(2, snap.waiting.size)
        assertTrue(snap.nursery.isEmpty())
    }

    @Test fun oneCompletionRevivesOnlyTheOldestWilted() {
        val a = start("basil"); now += min; engine.onUnlock()
        val b = start("fern"); now += min; engine.onUnlock()
        start("daisy", 30); now += 30 * min
        val settled = engine.reconcile()
        assertEquals(listOf(a.id), settled.revived.map { it.id })
        assertEquals(listOf(b.id), engine.snapshot().nursery.map { it.id })
    }

    @Test fun aWiltedStretchStaysInTheNurseryUntilSomethingCompletes() {
        start(); engine.onUnlock()
        now += 3 * 24 * 60 * min
        assertEquals(1, engine.snapshot().nursery.size)
    }

    // ── planting ──────────────────────────────────────────────────────────────

    @Test fun aFreshSeasonStartsWithTwoWildPlants() {
        val snap = engine.snapshot()
        assertEquals(2, snap.plants.size)
        assertTrue(snap.plants.all { it.wild })
        assertEquals(0, snap.ownPlants)
        assertEquals(GardenRules.WILD_SPOTS, snap.plants.map { it.spot })
        assertEquals(1, snap.openClearings)
        assertEquals(7, snap.freeSpots.size)
    }

    @Test fun plantABloomInAFreeSpot() {
        val s = start(minutes = 30); now += 30 * min
        val r = engine.plant(s.id, 0) as GardenEngine.PlantResult.Planted
        assertEquals(s.speciesId, r.plant.speciesId)
        assertEquals("2026-winter", r.plant.season)
        assertEquals(Stretch.Status.PLANTED, store.stretch(s.id)!!.state)
        assertEquals(1, engine.snapshot().ownPlants)
    }

    @Test fun cannotPlantSomethingStillGrowingOrWilted() {
        val s = start()
        assertTrue(engine.plant(s.id, 0) is GardenEngine.PlantResult.NotABloom)
        engine.onUnlock()
        assertTrue(engine.plant(s.id, 0) is GardenEngine.PlantResult.NotABloom)
    }

    @Test fun cannotPlantTwiceOrOnATakenSpot() {
        val s = start(minutes = 30); now += 30 * min
        assertTrue(engine.plant(s.id, GardenRules.WILD_SPOTS[0]) is GardenEngine.PlantResult.SpotTaken)
        assertTrue(engine.plant(s.id, 0) is GardenEngine.PlantResult.Planted)
        assertTrue(engine.plant(s.id, 1) is GardenEngine.PlantResult.NotABloom)
    }

    @Test fun mendedStaysVisibleOnThePlant() {
        val w = start("basil"); engine.onUnlock()
        start("daisy", 30); now += 30 * min
        val p = engine.plant(w.id, 0) as GardenEngine.PlantResult.Planted
        assertTrue(p.plant.mended)
    }

    @Test fun fillingAClearingOpensTheNext() {
        assertTrue(engine.plant(bloom(), 9) is GardenEngine.PlantResult.SpotClosed)
        // 2 wild + 7 own fill clearing 1
        repeat(7) { i -> plantNext() }
        val snap = engine.snapshot()
        assertEquals(2, snap.openClearings)
        assertEquals((9..17).toList(), snap.freeSpots)
        assertTrue(engine.plant(bloom(), 9) is GardenEngine.PlantResult.Planted)
    }

    private fun bloom(): Long {
        val s = start("daisy", 30); now += 30 * min; engine.reconcile(); return s.id
    }

    private fun plantNext() {
        val id = bloom()
        val spot = engine.snapshot().freeSpots.first()
        assertTrue(engine.plant(id, spot) is GardenEngine.PlantResult.Planted)
    }

    // ── seasons ───────────────────────────────────────────────────────────────

    @Test fun seasonsFollowTheCalendar() {
        fun s(m: Int, d: Int, y: Int = 2027) = Season.of(java.time.LocalDate.of(y, m, d)).id
        assertEquals("2026-winter", s(12, 1, 2026))
        assertEquals("2026-winter", s(2, 28))
        assertEquals("2027-spring", s(3, 1))
        assertEquals("2027-summer", s(8, 31))
        assertEquals("2027-autumn", s(11, 30))
        assertEquals("Winter 2026", Season.parse("2026-winter").label)
    }

    @Test fun aNewSeasonStartsAFreshGardenAndKeepsTheOld() {
        val s = start(minutes = 30); now += 30 * min
        engine.plant(s.id, 0)
        now = at(2027, 3, 2, 9, 0)
        val spring = engine.snapshot()
        assertEquals("2027-spring", spring.season.id)
        assertEquals(0, spring.ownPlants)
        assertEquals(1, store.plantsInSeason("2026-winter").count { !it.wild })
    }

    @Test fun aBloomFromLastSeasonIsPlantedInTheNewOne() {
        now = at(2027, 2, 28, 23, 30)
        val s = start(minutes = 60)
        now = at(2027, 3, 1, 8, 0)
        val p = engine.plant(s.id, 0) as GardenEngine.PlantResult.Planted
        assertEquals("2027-spring", p.plant.season)
    }

    // ── restarts ──────────────────────────────────────────────────────────────

    @Test fun aNewEngineOnTheSameStoreCarriesOn() {
        start(minutes = 60)
        now += 20 * min
        val restarted = GardenEngine(store, clock = { now }, zone = ZoneOffset.UTC)
        assertEquals(20f / 60f, restarted.snapshot().growing!!.progress, 0.001f)
        now += 40 * min
        assertEquals(1, restarted.snapshot().waiting.size)
    }

    @Test fun shortMinutesForOnDeviceTesting() {
        val fast = GardenEngine(store, clock = { now }, zone = ZoneOffset.UTC, minuteMs = 1_000L)
        fast.startStretch("daisy")
        now += 30_000L
        assertEquals(1, fast.snapshot().waiting.size)
        assertFalse(fast.snapshot().growing != null)
    }

    @Test fun factsForTheHiddenThings() {
        val f0 = engine.facts()
        assertEquals(0, f0.ownPlants)
        assertFalse(f0.filledClearing || f0.cameBack || f0.keptFourHours)
        // A wilt, then a 4 h tree that blooms and nurses it back.
        start("basil"); engine.onUnlock()
        val tree = start("olive"); now += 240 * min
        engine.reconcile()
        engine.plant(tree.id, 0)
        val f = engine.facts()
        assertEquals(1, f.ownPlants)
        assertTrue(f.keptFourHours)
        assertTrue(f.cameBack)
        assertEquals(now, f.lastComebackAt)
        // 2 wild + 7 own fill the first clearing.
        repeat(6) { plantNext() }
        assertTrue(engine.facts().filledClearing)
    }

    @Test fun albumKeepsEverySeasonNewestFirst() {
        val s1 = start("lavender", 120)
        now += 120 * min
        engine.plant(s1.id, 0)
        now = at(2027, 3, 2, 9, 0)  // spring
        val album = engine.album()
        assertEquals(listOf("2027-spring", "2026-winter"), album.map { it.season.id })
        assertTrue(album[0].isCurrent)
        val winter = album[1]
        assertEquals(1, winter.ownPlants)
        assertEquals(3, winter.plants.size)  // two wild starters + lavender
        assertEquals(120, winter.longestMin)
        assertEquals(1, winter.clearings)
    }

    @Test fun everySpeciesHasADrawing() {
        for (sp in SpeciesCatalog.all) {
            assertTrue(sp.id, PlantShapes.knows(sp.id))
            for (g in listOf(0f, 0.05f, 0.5f, 1f)) for (st in PlantShapes.State.values()) {
                val shapes = PlantShapes.build(sp.id, g, st)
                assertTrue(shapes.isNotEmpty())
                // Nothing may be drawn far outside the 120 x 160 box.
                shapes.filterIsInstance<PlantShapes.Shape.Oval>().forEach {
                    assertTrue("${sp.id} $g $st", it.cx in -10f..130f && it.cy in -10f..165f)
                }
                // Every path must parse with our own path parser.
                shapes.filterIsInstance<PlantShapes.Shape.PathShape>().forEach {
                    assertTrue(it.d, PathData.parse(it.d).isNotEmpty())
                }
            }
        }
    }

    @Test fun pathDataParsesTheCommandsWeUse() {
        val cmds = PathData.parse("M-10 0 Q-13 -15 -7 -22 L-2 -13 C1 2 3 4 5 6 Z")
        assertEquals(PathData.Cmd.Move(-10f, 0f), cmds[0])
        assertEquals(PathData.Cmd.Quad(-13f, -15f, -7f, -22f), cmds[1])
        assertEquals(PathData.Cmd.Line(-2f, -13f), cmds[2])
        assertEquals(PathData.Cmd.Cubic(1f, 2f, 3f, 4f, 5f, 6f), cmds[3])
        assertEquals(PathData.Cmd.Close, cmds[4])
        assertEquals(PathData.Cmd.Line(1.5f, .5f), PathData.parse("M0 0 1.5,.5")[1])
    }

    @Test(expected = IllegalArgumentException::class)
    fun pathDataRejectsCommandsWeDontDraw() {
        PathData.parse("M0 0 a5 5 0 0 1 10 0")
    }
}
