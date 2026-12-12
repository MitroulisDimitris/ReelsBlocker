package com.reelsblocker.app.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL

/**
 * Loads the node-label config JSON from a remote URL and caches it locally.
 * Falls back to the cached version if the network is unavailable, and to
 * bundled defaults if no cache exists yet.
 *
 * CONFIG FORMAT (hosted JSON). Every key is optional; missing keys use the
 * bundled defaults in NodeMatcher. Entries are exact view IDs; a bare name like
 * "clips_tab" means "com.instagram.android:id/clips_tab".
 * {
 *   "version": 5,
 *   "reels_tab_ids":   ["clips_tab"],                  // bottom-nav Reels tab (must be selected)
 *   "reel_viewer_ids": ["clips_viewer_view_pager"],    // fullscreen Reel viewer (must be visible)
 *   "tab_bar_ids":     ["tab_bar"]                     // bottom nav, used to size the overlay
 * }
 *
 * Host this file anywhere (GitHub raw, Firebase Remote Config, your own CDN).
 * Update REMOTE_CONFIG_URL below to match.
 */
object ConfigFetcher {

    // ── Change this URL to wherever you host the config ──────────────────────
    private const val REMOTE_CONFIG_URL =
        "https://gist.githubusercontent.com/MitroulisDimitris/2cfeb30c31841c380bf40c1831a2f67a/raw/369c1bac7e71d268fe75a1d6341ab75cd95ae0fb/node_labels.json"
    // ─────────────────────────────────────────────────────────────────────────

    private const val PREFS_KEY_CONFIG = "node_label_config"
    private const val PREFS_KEY_VERSION = "node_label_version"
    private const val PREFS_NAME = "rb_config"

    /** Bundled safe defaults — used only before the first successful fetch. */
    private val DEFAULTS = JSONObject().apply { put("version", 1) }

    /**
     * Returns the best available config: remote > cached > defaults.
     * Always resolves; never throws.
     */
    suspend fun load(context: Context): JSONObject = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // Try remote fetch
        try {
            val raw = URL(REMOTE_CONFIG_URL).readText(Charsets.UTF_8)
            val remote = JSONObject(raw)
            // Only store if version is newer
            val cachedVersion = prefs.getInt(PREFS_KEY_VERSION, 0)
            val remoteVersion = remote.optInt("version", 0)
            if (remoteVersion >= cachedVersion) {
                prefs.edit()
                    .putString(PREFS_KEY_CONFIG, raw)
                    .putInt(PREFS_KEY_VERSION, remoteVersion)
                    .apply()
            }
            return@withContext remote
        } catch (_: Exception) { /* Network unavailable — fall through */ }

        // Use cache
        prefs.getString(PREFS_KEY_CONFIG, null)?.let {
            return@withContext JSONObject(it)
        }

        // Use bundled defaults
        return@withContext DEFAULTS
    }
}
