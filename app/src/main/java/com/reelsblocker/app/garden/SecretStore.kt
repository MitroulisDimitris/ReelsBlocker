package com.reelsblocker.app.garden

import android.content.Context

/**
 * What the user has found, kept in its own small preferences file (no database change):
 * found secrets with the time they were found, which ones the garden has whispered about,
 * and the visit count that paces the whispers.
 */
class SecretStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("rb_secrets", Context.MODE_PRIVATE)

    /** Found secrets and when, oldest first. */
    fun found(): Map<Secret, Long> = Secret.values()
        .mapNotNull { s -> prefs.getLong(KEY_FOUND + s.name, 0L).takeIf { it > 0 }?.let { s to it } }
        .sortedBy { it.second }
        .toMap()

    /** Records a find. False if it was already found. */
    fun markFound(s: Secret, atMs: Long): Boolean {
        if (prefs.getLong(KEY_FOUND + s.name, 0L) > 0) return false
        prefs.edit().putLong(KEY_FOUND + s.name, atMs).apply()
        return true
    }

    fun hinted(): Set<Secret> = prefs.getStringSet(KEY_HINTED, emptySet())!!
        .mapNotNull { runCatching { Secret.valueOf(it) }.getOrNull() }.toSet()

    val visits: Int get() = prefs.getInt(KEY_VISITS, 0)

    /** Counts a visit to the garden and returns the new count. */
    fun countVisit(): Int {
        val n = prefs.getInt(KEY_VISITS, 0) + 1
        prefs.edit().putInt(KEY_VISITS, n).apply()
        return n
    }

    val lastWhisperAt: Long get() = prefs.getLong(KEY_LAST_WHISPER, 0L)

    fun whispered(s: Secret, atMs: Long) {
        prefs.edit()
            .putStringSet(KEY_HINTED, hinted().map { it.name }.toSet() + s.name)
            .putLong(KEY_LAST_WHISPER, atMs)
            .apply()
    }

    private companion object {
        const val KEY_FOUND = "found_"
        const val KEY_HINTED = "hinted"
        const val KEY_VISITS = "visits"
        const val KEY_LAST_WHISPER = "last_whisper_at"
    }
}
