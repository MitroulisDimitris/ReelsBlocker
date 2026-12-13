package com.reelsblocker.app.garden

import java.time.LocalDate
import java.time.Month

/**
 * A garden season. Seasons follow the meteorological calendar: winter is
 * December to February and is named after the year it starts in, so
 * January 2027 still belongs to "Winter 2026".
 */
data class Season(val year: Int, val kind: Kind) {

    enum class Kind(val label: String) { WINTER("Winter"), SPRING("Spring"), SUMMER("Summer"), AUTUMN("Autumn") }

    /** Stable id stored with each plant, e.g. "2026-winter". */
    val id: String get() = "$year-${kind.name.lowercase()}"

    val label: String get() = "${kind.label} $year"

    /** First day of the season. */
    val start: LocalDate
        get() = when (kind) {
            Kind.WINTER -> LocalDate.of(year, Month.DECEMBER, 1)
            Kind.SPRING -> LocalDate.of(year, Month.MARCH, 1)
            Kind.SUMMER -> LocalDate.of(year, Month.JUNE, 1)
            Kind.AUTUMN -> LocalDate.of(year, Month.SEPTEMBER, 1)
        }

    /** Last day of the season (inclusive). */
    val end: LocalDate get() = start.plusMonths(3).minusDays(1)

    companion object {
        fun of(date: LocalDate): Season = when (date.month) {
            Month.DECEMBER -> Season(date.year, Kind.WINTER)
            Month.JANUARY, Month.FEBRUARY -> Season(date.year - 1, Kind.WINTER)
            Month.MARCH, Month.APRIL, Month.MAY -> Season(date.year, Kind.SPRING)
            Month.JUNE, Month.JULY, Month.AUGUST -> Season(date.year, Kind.SUMMER)
            else -> Season(date.year, Kind.AUTUMN)
        }

        fun parse(id: String): Season {
            val (y, k) = id.split('-', limit = 2)
            return Season(y.toInt(), Kind.valueOf(k.uppercase()))
        }
    }
}
