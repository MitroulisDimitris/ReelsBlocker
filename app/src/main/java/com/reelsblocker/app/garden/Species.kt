package com.reelsblocker.app.garden

/**
 * What can be planted. Everyday plants are always there; seasonal ones only in
 * their season; rare ones only grow from the longest stretch.
 */
data class Species(
    val id: String,
    val name: String,
    val season: Season.Kind? = null,
    val rare: Boolean = false
) {
    fun availableIn(season: Season, minutes: Int): Boolean =
        (this.season == null || this.season == season.kind) &&
            (!rare || minutes >= GardenRules.RARE_MIN_MINUTES)
}

object SpeciesCatalog {
    val all: List<Species> = listOf(
        Species("daisy", "Daisy"),
        Species("tulip", "Tulip"),
        Species("lavender", "Lavender"),
        Species("sunflower", "Sunflower"),
        Species("fern", "Fern"),
        Species("basil", "Basil"),
        Species("snowdrop", "Snowdrop", season = Season.Kind.WINTER),
        Species("cyclamen", "Cyclamen", season = Season.Kind.WINTER),
        Species("crocus", "Crocus", season = Season.Kind.SPRING),
        Species("poppy", "Poppy", season = Season.Kind.SUMMER),
        Species("aster", "Aster", season = Season.Kind.AUTUMN),
        Species("olive", "Olive tree", rare = true),
        Species("lemon", "Lemon tree", rare = true)
    )

    private val byId = all.associateBy { it.id }

    operator fun get(id: String): Species? = byId[id]

    /** Everything the seed picker can offer this season (rare ones need the longest stretch). */
    fun forSeason(season: Season): List<Species> =
        all.filter { it.season == null || it.season == season.kind }

    /** The wild plants a fresh season starts with: two that suit the season. */
    fun wildStarters(season: Season): List<Species> = when (season.kind) {
        Season.Kind.WINTER -> listOf(get("snowdrop")!!, get("fern")!!)
        Season.Kind.SPRING -> listOf(get("crocus")!!, get("daisy")!!)
        Season.Kind.SUMMER -> listOf(get("poppy")!!, get("basil")!!)
        Season.Kind.AUTUMN -> listOf(get("aster")!!, get("fern")!!)
    }
}

object GardenRules {
    /** Stretch lengths the user can pick, in minutes. */
    val DURATIONS = listOf(30, 60, 120, 240)

    /** Rare plants only grow from a stretch at least this long. */
    const val RARE_MIN_MINUTES = 240

    /** Spots per clearing. Filling one opens the next. */
    const val CLEARING_SIZE = 9

    /** Spots the wild starter plants take in the first clearing. */
    val WILD_SPOTS = listOf(2, 6)
}
