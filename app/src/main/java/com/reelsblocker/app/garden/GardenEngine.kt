package com.reelsblocker.app.garden

import java.time.Instant
import java.time.ZoneId

/**
 * The garden's rules, independent of Android so they can be tested on the JVM.
 *
 * Everything is derived from timestamps: a stretch that ended while the phone was
 * off or the app wasn't running is settled the next time anything asks
 * ([reconcile] runs first in every call). Calls block; run them off the main thread.
 */
class GardenEngine(
    private val store: GardenStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** How long one "minute" lasts in ms. Shortened only for testing on a device. */
    val minuteMs: Long = 60_000L
) {
    sealed class StartResult {
        data class Started(val stretch: Stretch) : StartResult()
        data class AlreadyGrowing(val stretch: Stretch) : StartResult()
        object UnknownSpecies : StartResult()
        object NotAvailable : StartResult()
    }

    sealed class PlantResult {
        data class Planted(val plant: Plant) : PlantResult()
        object NotABloom : PlantResult()
        object SpotTaken : PlantResult()
        object SpotClosed : PlantResult()
    }

    /** What changed while reconciling, so callers can notify ("Your lavender bloomed"). */
    data class Settled(val bloomed: List<Stretch>, val revived: List<Stretch>) {
        val isEmpty get() = bloomed.isEmpty() && revived.isEmpty()
    }

    data class Growing(val stretch: Stretch, val progress: Float, val remainingMs: Long)

    data class Snapshot(
        val season: Season,
        val growing: Growing?,
        /** Bloomed, waiting to be planted; oldest first. */
        val waiting: List<Stretch>,
        /** Wilted, waiting for a completed stretch; oldest first. */
        val nursery: List<Stretch>,
        val plants: List<Plant>,
        /** Clearings open this season (the last one may have free spots). */
        val openClearings: Int,
        val freeSpots: List<Int>
    ) {
        /** Plants the user grew this season (wild starters excluded). */
        val ownPlants: Int get() = plants.count { !it.wild }
    }

    /** One season as the album shows it. */
    data class SeasonSummary(
        val season: Season,
        val plants: List<Plant>,
        val ownPlants: Int,
        val clearings: Int,
        val rarePlants: Int,
        /** Longest stretch kept to the end this season, in minutes; 0 if none. */
        val longestMin: Int,
        val isCurrent: Boolean
    )

    fun season(): Season = Season.of(Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate())

    /** Blooms finished stretches and nurses wilted ones back. Safe to call any time. */
    fun reconcile(): Settled = store.transaction { reconcileLocked() }

    /** Starts a stretch with this seed; it lasts the seed's own time ([Species.minutes]). */
    fun startStretch(speciesId: String): StartResult = store.transaction {
        reconcileLocked()
        current()?.let { return@transaction StartResult.AlreadyGrowing(it) }
        val species = SpeciesCatalog[speciesId] ?: return@transaction StartResult.UnknownSpecies
        if (!species.availableIn(season())) return@transaction StartResult.NotAvailable
        val minutes = species.minutes
        val now = clock()
        val s = Stretch(
            speciesId = species.id, startedAt = now, durationMin = minutes,
            endsAt = now + minutes * minuteMs
        )
        StartResult.Started(s.copy(id = store.insertStretch(s)))
    }

    /**
     * The user unlocked Reels. A stretch still growing wilts; one that already
     * reached its end time blooms instead (it was earned before the unlock).
     */
    fun onUnlock(): Stretch? = wiltCurrent()

    /** The user chose to stop the stretch. Same outcome as unlocking. */
    fun giveUp(): Stretch? = wiltCurrent()

    fun plant(stretchId: Long, spot: Int): PlantResult = store.transaction {
        reconcileLocked()
        val s = store.stretch(stretchId)
        if (s == null || s.state != Stretch.Status.BLOOMED) return@transaction PlantResult.NotABloom
        val season = ensureSeason()
        val plants = store.plantsInSeason(season.id)
        if (spot !in 0 until openClearings(plants.size) * GardenRules.CLEARING_SIZE) {
            return@transaction PlantResult.SpotClosed
        }
        if (plants.any { it.spot == spot }) return@transaction PlantResult.SpotTaken
        val p = Plant(
            stretchId = s.id, speciesId = s.speciesId, season = season.id, spot = spot,
            plantedAt = clock(), mended = s.mended
        )
        val id = store.insertPlant(p)
        store.updateStretch(s.copy(status = Stretch.Status.PLANTED.name))
        PlantResult.Planted(p.copy(id = id))
    }

    fun snapshot(): Snapshot = store.transaction {
        reconcileLocked()
        val season = ensureSeason()
        val now = clock()
        val plants = store.plantsInSeason(season.id).sortedBy { it.spot }
        val open = openClearings(plants.size)
        val taken = plants.map { it.spot }.toSet()
        Snapshot(
            season = season,
            growing = current()?.let { Growing(it, it.progressAt(now), (it.endsAt - now).coerceAtLeast(0)) },
            waiting = store.stretchesWithStatus(Stretch.Status.BLOOMED).sortedBy { it.endedAt ?: it.endsAt },
            nursery = store.stretchesWithStatus(Stretch.Status.WILTED).sortedBy { it.endedAt ?: it.startedAt },
            plants = plants,
            openClearings = open,
            freeSpots = (0 until open * GardenRules.CLEARING_SIZE).filter { it !in taken }
        )
    }

    /** Every season with plants, newest first; the current one is always included. */
    fun album(): List<SeasonSummary> = store.transaction {
        reconcileLocked()
        val current = ensureSeason()
        val ids = (listOf(current.id) + store.seasons()).distinct()
            .mapNotNull { runCatching { Season.parse(it) }.getOrNull() }
            .sortedByDescending { it.start }
        ids.map { season ->
            val plants = store.plantsInSeason(season.id).sortedBy { it.spot }
            val own = plants.filter { !it.wild }
            SeasonSummary(
                season = season,
                plants = plants,
                ownPlants = own.size,
                clearings = if (plants.isEmpty()) 0 else plants.maxOf { it.spot } / GardenRules.CLEARING_SIZE + 1,
                rarePlants = own.count { SpeciesCatalog[it.speciesId]?.rare == true },
                // Only stretches that were kept to the end; a revived one wasn't.
                longestMin = own.filter { !it.mended }
                    .mapNotNull { p -> p.stretchId?.let { store.stretch(it)?.durationMin } }.maxOrNull() ?: 0,
                isCurrent = season == current
            )
        }
    }

    fun stretch(id: Long): Stretch? = store.transaction { store.stretch(id) }

    /** What the garden has been through, every season together; it decides which hidden things appear. */
    fun facts(): GardenFacts = store.transaction {
        reconcileLocked()
        val seasons = (listOf(ensureSeason().id) + store.seasons()).distinct()
        val bySeason = seasons.map { store.plantsInSeason(it) }
        val own = bySeason.flatten().filter { !it.wild }
        // Every stretch that bloomed: waiting to be planted, or planted.
        val bloomed = store.stretchesWithStatus(Stretch.Status.BLOOMED) +
            store.stretchesWithStatus(Stretch.Status.PLANTED)
        GardenFacts(
            ownPlants = own.size,
            filledClearing = bySeason.any { it.size >= GardenRules.CLEARING_SIZE },
            cameBack = bloomed.any { it.mended },
            keptFourHours = bloomed.any { !it.mended && it.durationMin >= 240 },
            lastComebackAt = bloomed.filter { it.mended }.mapNotNull { it.endedAt }.maxOrNull()
        )
    }

    // ── internals (call inside a transaction) ───────────────────────────────────

    private fun current(): Stretch? = store.stretchesWithStatus(Stretch.Status.GROWING).firstOrNull()

    private fun wiltCurrent(): Stretch? = store.transaction {
        reconcileLocked()
        val s = current() ?: return@transaction null
        val wilted = s.copy(status = Stretch.Status.WILTED.name, endedAt = clock())
        store.updateStretch(wilted)
        wilted
    }

    private fun reconcileLocked(): Settled {
        val now = clock()
        val bloomed = mutableListOf<Stretch>()
        val revived = mutableListOf<Stretch>()
        val done = store.stretchesWithStatus(Stretch.Status.GROWING)
            .filter { it.endsAt <= now }
            .sortedBy { it.endsAt }
        val nursery = store.stretchesWithStatus(Stretch.Status.WILTED)
            .sortedBy { it.endedAt ?: it.startedAt }
            .toMutableList()
        for (s in done) {
            val b = s.copy(status = Stretch.Status.BLOOMED.name, endedAt = s.endsAt)
            store.updateStretch(b)
            bloomed += b
            // Each completed stretch nurses back the oldest sprout that wilted before it ended.
            val i = nursery.indexOfFirst { (it.endedAt ?: it.startedAt) <= s.endsAt }
            if (i >= 0) {
                val w = nursery.removeAt(i)
                val r = w.copy(
                    status = Stretch.Status.BLOOMED.name, mended = true,
                    revivedBy = s.id, endedAt = s.endsAt
                )
                store.updateStretch(r)
                revived += r
            }
        }
        return Settled(bloomed, revived)
    }

    /** A season's first visit plants two wild starters, so the first clearing never starts empty. */
    private fun ensureSeason(): Season {
        val season = season()
        if (store.plantsInSeason(season.id).isEmpty()) {
            val now = clock()
            SpeciesCatalog.wildStarters(season).zip(GardenRules.WILD_SPOTS).forEach { (sp, spot) ->
                store.insertPlant(
                    Plant(stretchId = null, speciesId = sp.id, season = season.id, spot = spot,
                        plantedAt = now, wild = true)
                )
            }
        }
        return season
    }

    /** One clearing to start; another opens each time all open spots are full. */
    private fun openClearings(plantCount: Int): Int = plantCount / GardenRules.CLEARING_SIZE + 1
}
