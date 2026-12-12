package com.reelsblocker.app.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the stats screens show for one period.
 *
 * [attempts] is the honest, measured number: how many times the user reached for
 * Reels and was stopped (bounces between tabs within 15 min count once).
 * [estimatedSavedMs] is only an estimate (15 min per attempt) and is labelled as such.
 * [unlocks]/[unlockedMinutes] is time the user chose to give themselves via the
 * intention flow — shown, not hidden.
 */
data class PeriodStats(
    val attempts: Int,
    val estimatedSavedMs: Long,
    val unlocks: Int,
    val unlockedMinutes: Int
) {
    /** "time you paused" / "times you paused" — followed by the period, e.g. " today". */
    val pausedLabel: String get() = if (attempts == 1) "time you paused" else "times you paused"

    /** Clearly an estimate: 15 min per pause, counted at most once per 15 min. */
    val savedChip: String get() = "≈ ${formatMinutes(estimatedSavedMs / 60_000)} back · estimate"

    /** Time the user chose to give themselves; null when there was none. */
    val unlockLine: String? get() =
        if (unlocks == 0) null
        else "You unlocked ${unlocks}× · ${formatMinutes(unlockedMinutes.toLong())}"
}

object Stats {
    fun today(db: AppDatabase): Flow<PeriodStats> = since(db, startOfDay(0))

    /** Today plus the 6 days before it. */
    fun last7Days(db: AppDatabase): Flow<PeriodStats> = since(db, startOfDay(6))

    private fun since(db: AppDatabase, start: Long): Flow<PeriodStats> = combine(
        db.blockEventDao().attemptsSince(start),
        db.blockEventDao().savedMsSince(start),
        db.intentionDao().unlocksSince(start)
    ) { attempts, savedMs, unlocks ->
        PeriodStats(attempts, savedMs, unlocks.count, unlocks.minutes)
    }

    private fun startOfDay(daysAgo: Long): Long =
        LocalDate.now().minusDays(daysAgo)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

fun formatMinutes(totalMin: Long): String = when {
    totalMin < 60 -> "$totalMin min"
    totalMin % 60 == 0L -> "${totalMin / 60} h"
    else -> "${totalMin / 60} h ${totalMin % 60} min"
}
