package com.reelsblocker.app.garden

/**
 * What can be planted. Each plant is a promise of a set time: small plants are short
 * promises, trees the longest. Everyday plants are always there; seasonal ones only in
 * their season. Rare ones are the trees, which take the longest stretch.
 */
data class Species(
    val id: String,
    val name: String,
    /** How long a stretch with this seed lasts. */
    val minutes: Int,
    val season: Season.Kind? = null,
    val rare: Boolean = false
) {
    fun availableIn(season: Season): Boolean = this.season == null || this.season == season.kind
}

object SpeciesCatalog {
    val all: List<Species> = listOf(
        Species("daisy", "Daisy", 30),
        Species("basil", "Basil", 30),
        Species("crocus", "Crocus", 30, season = Season.Kind.SPRING),
        Species("tulip", "Tulip", 60),
        Species("fern", "Fern", 60),
        Species("snowdrop", "Snowdrop", 60, season = Season.Kind.WINTER),
        Species("cyclamen", "Cyclamen", 60, season = Season.Kind.WINTER),
        Species("poppy", "Poppy", 60, season = Season.Kind.SUMMER),
        Species("aster", "Aster", 60, season = Season.Kind.AUTUMN),
        Species("lavender", "Lavender", 120),
        Species("sunflower", "Sunflower", 120),
        Species("olive", "Olive tree", 240, rare = true),
        Species("lemon", "Lemon tree", 240, rare = true)
    )

    private val byId = all.associateBy { it.id }

    operator fun get(id: String): Species? = byId[id]

    /** Everything the seed picker can offer this season, shortest promise first. */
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
    /** The promise lengths, in minutes; every species takes one of them. */
    val DURATIONS = listOf(30, 60, 120, 240)

    /** Spots per clearing. Filling one opens the next. */
    const val CLEARING_SIZE = 9

    /** Spots the wild starter plants take in the first clearing. */
    val WILD_SPOTS = listOf(2, 6)
}
