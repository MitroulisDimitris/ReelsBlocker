package com.reelsblocker.app.ui.garden

import com.reelsblocker.app.garden.SpeciesCatalog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Wording shared by the garden screens, the block screen, the widget and notifications. */
object GardenText {
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

    /** "lavender", "olive tree" */
    fun name(speciesId: String) = (SpeciesCatalog[speciesId]?.name ?: speciesId).lowercase()

    /** "Lavender", "Olive tree" */
    fun title(speciesId: String) = SpeciesCatalog[speciesId]?.name ?: speciesId

    fun hhmm(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().format(HHMM)

    /** "30 min", "2 h" */
    fun duration(minutes: Int) = if (minutes < 60) "$minutes min" else "${minutes / 60} h"

    /** "1 h 12 min", "8 min", "40 s" */
    fun left(ms: Long): String {
        val sec = (ms / 1000).coerceAtLeast(0)
        if (sec < 60) return "$sec s"
        val min = (sec + 59) / 60
        return if (min < 60) "$min min" else if (min % 60 == 0L) "${min / 60} h" else "${min / 60} h ${min % 60} min"
    }
}
