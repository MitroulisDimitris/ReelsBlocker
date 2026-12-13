package com.reelsblocker.app.garden

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.floor

/** The garden follows the real clock: dawn mist, daylight, a dusk sky, then night. */
enum class TimeOfDay {
    DAWN, DAY, DUSK, NIGHT;

    companion object {
        /**
         * Rough times for the middle of each season in Europe, in hours. They only set the
         * mood, so they don't need sunrise tables.
         */
        private val TIMES = mapOf(
            //                          dawn  day  dusk  night
            Season.Kind.WINTER to floatArrayOf(6.5f, 8f, 16.5f, 18f),
            Season.Kind.SPRING to floatArrayOf(5.5f, 7f, 19f, 20.5f),
            Season.Kind.SUMMER to floatArrayOf(5f, 6.5f, 20f, 21.5f),
            Season.Kind.AUTUMN to floatArrayOf(6f, 7.5f, 17.5f, 19f)
        )

        fun at(time: LocalDateTime): TimeOfDay {
            val t = TIMES.getValue(Season.of(time.toLocalDate()).kind)
            val h = time.hour + time.minute / 60f
            return when {
                h < t[0] || h >= t[3] -> NIGHT
                h < t[1] -> DAWN
                h < t[2] -> DAY
                else -> DUSK
            }
        }
    }
}

object Moon {
    private const val SYNODIC_DAYS = 29.530588853
    /** A known new moon: 6 Jan 2000, 18:14 UTC. */
    private val NEW_MOON_MS = LocalDateTime.of(2000, 1, 6, 18, 14).toInstant(ZoneOffset.UTC).toEpochMilli()

    /** 0 = new moon, 0.5 = full moon, back to 1. Accurate to about a day, which is all a garden needs. */
    fun phase(atMs: Long): Double {
        val days = (atMs - NEW_MOON_MS) / 86_400_000.0
        val p = days / SYNODIC_DAYS
        return p - floor(p)
    }

    fun phase(date: LocalDate): Double =
        phase(date.atTime(21, 0).toInstant(ZoneOffset.UTC).toEpochMilli())

    /** Within about a day of full. */
    fun isFull(date: LocalDate): Boolean = kotlin.math.abs(phase(date) - 0.5) < 1.0 / SYNODIC_DAYS
}
