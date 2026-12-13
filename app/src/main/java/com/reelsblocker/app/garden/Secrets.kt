package com.reelsblocker.app.garden

/**
 * Hidden things in the garden. They come from time away and from looking closely, never
 * from Reels: nothing here can be found on the block screen, and none of it rewards
 * opening Instagram.
 *
 * A few are there from the start; more appear as the garden grows. Nothing announces a
 * new one: the next whisper from the garden hints at it.
 */
enum class Secret(
    val title: String,
    /** Shown as a whisper, and under the silhouette in field notes. */
    val hint: String,
    /** Shown when it's found. */
    val line: String,
    val unlock: Unlock,
    /** When a whisper about it makes sense; null means any time. */
    val times: Set<TimeOfDay>? = null
) {
    FROG("The pond frog", "The pond is quiet. Is it, though?",
        "It was there all along. Some things only show up when you look twice.", Unlock.START),
    CAT("The bench cat", "Something naps on the bench.",
        "It naps here most days. It seems to like your company.", Unlock.START),
    OWL("The pine owl", "Who's awake in the pines?",
        "Awake while you rest. It has been watching the garden grow.", Unlock.START, setOf(TimeOfDay.NIGHT)),
    FIREFLIES("Fireflies", "Visit after dusk.",
        "They come out when the day goes quiet.", Unlock.START, setOf(TimeOfDay.DAY, TimeOfDay.DUSK)),
    SHOOTING_STAR("Shooting star", "Look up on a clear night.",
        "Gone in a blink. You were looking up at the right moment.", Unlock.START, setOf(TimeOfDay.DUSK, TimeOfDay.NIGHT)),

    FOX("The dusk fox", "Someone crosses the path at dusk…",
        "It uses your path now. Gardens bring visitors.", Unlock.PLANTS_5, setOf(TimeOfDay.DAY, TimeOfDay.DUSK)),
    PLANT_STORY("A plant's story", "Say hello to something you planted.",
        "Every plant remembers the time you kept for it.", Unlock.PLANTS_5),
    FULL_MOON("Full moon", "Once a month, the night is brighter.",
        "The whole garden is silver tonight.", Unlock.PLANTS_5, setOf(TimeOfDay.DUSK, TimeOfDay.NIGHT)),
    NEW_YEAR("New Year's sky", "Stay up for the turn of the year.",
        "A new year, with your garden in it.", Unlock.PLANTS_5),
    PETALS("Spring petals", "When day and night are even, in spring.",
        "Day and night are even. Spring is on its way.", Unlock.PLANTS_5),

    LANTERN("The path lantern", "Fill a clearing. Wait for dark.",
        "A full clearing, and a light to see it by.", Unlock.CLEARING),
    RAINBOW("A rainbow", "After a hard day, look up.",
        "You came back after a wilt. That counts for more than you think.", Unlock.COMEBACK),
    DEER("The shy deer", "A long promise brings a shy guest, at dawn or dusk.",
        "Long quiet brings shy guests.", Unlock.FOUR_HOURS),
    KOI("The leaping koi", "The pond runs deeper.",
        "The pond was deeper than it looked.", Unlock.PLANTS_20, setOf(TimeOfDay.DAWN, TimeOfDay.DAY, TimeOfDay.DUSK)),
    GUST("A gust of wind", "Sometimes the whole meadow sighs.",
        "The whole meadow leaned together, just for a moment.", Unlock.PLANTS_20);

    enum class Unlock { START, PLANTS_5, CLEARING, COMEBACK, FOUR_HOURS, PLANTS_20 }
}

/** What the garden has been through, all seasons together. */
data class GardenFacts(
    /** Plants the user grew, every season. */
    val ownPlants: Int,
    /** Some clearing has ever been filled. */
    val filledClearing: Boolean,
    /** A wilted sprout has ever been nursed back. */
    val cameBack: Boolean,
    /** A 4 h promise has ever been kept. */
    val keptFourHours: Boolean,
    /** When a wilted sprout was last nursed back; the rainbow shows for a day after. */
    val lastComebackAt: Long? = null
)

object SecretRules {
    fun isUnlocked(s: Secret, f: GardenFacts): Boolean = when (s.unlock) {
        Secret.Unlock.START -> true
        Secret.Unlock.PLANTS_5 -> f.ownPlants >= 5
        Secret.Unlock.CLEARING -> f.filledClearing
        Secret.Unlock.COMEBACK -> f.cameBack
        Secret.Unlock.FOUR_HOURS -> f.keptFourHours
        Secret.Unlock.PLANTS_20 -> f.ownPlants >= 20
    }

    fun unlocked(f: GardenFacts): List<Secret> = Secret.values().filter { isUnlocked(it, f) }

    /** Visits between whispers: the garden doesn't talk every time. */
    const val VISITS_PER_WHISPER = 3
    /** And never twice within this many hours. */
    const val WHISPER_GAP_MS = 3 * 60 * 60 * 1000L

    /**
     * Whether this visit gets a whisper, and about what. Only secrets that are unlocked
     * and not found yet are hinted at; ones never hinted at before go first, so a new
     * unlock is announced quietly by the next whisper. Hints that fit the time of day are
     * preferred ("Who's awake in the pines?" at night).
     */
    fun whisper(
        unlocked: List<Secret>,
        found: Set<Secret>,
        hinted: Set<Secret>,
        visit: Int,
        nowMs: Long,
        lastWhisperMs: Long,
        tod: TimeOfDay
    ): Secret? {
        if (visit < 2) return null
        if (nowMs - lastWhisperMs < WHISPER_GAP_MS) return null
        val open = unlocked.filter { it !in found }
        if (open.isEmpty()) return null
        val fresh = open.filter { it !in hinted }
        if (fresh.isEmpty() && visit % VISITS_PER_WHISPER != 0) return null
        val pool = fresh.ifEmpty { open }
        val fits = pool.filter { it.times == null || tod in it.times }
        return (fits.ifEmpty { pool }).let { it[visit % it.size] }
    }
}
