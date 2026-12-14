package com.reelsblocker.app.engine

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONObject

/**
 * Block contexts, in detection priority order.
 *   REELS_TAB  → user is on the main Reels feed (bottom-nav Reels tab selected)
 *   HOME_REEL  → a fullscreen Reel viewer opened from anywhere else
 *                (feed, Explore, profile, DM, shared link), or the preview a long
 *                press on a reel opens in Search or on a profile
 */
enum class BlockContext {
    NONE,
    REELS_TAB,
    HOME_REEL
}

/**
 * Result of one evaluation. [tabBarTop] is the y of Instagram's bottom nav, or null if hidden.
 * [inChat] is true when no reel is showing and a direct-message chat is on screen.
 * [feedVideos] are the screen bounds of the videos showing in the home feed, if that's
 * where the user is.
 */
data class Evaluation(
    val context: BlockContext,
    val tabBarTop: Int?,
    val inChat: Boolean = false,
    val feedVideos: List<Rect> = emptyList(),
    val inHomeFeed: Boolean = false
)

/**
 * Detects Reels in Instagram's accessibility tree.
 *
 * All lookups use [AccessibilityNodeInfo.findAccessibilityNodeInfosByViewId], which is
 * one IPC answered inside Instagram's process. The older approach walked the whole
 * tree node by node (one IPC per node): on screens with no match that took up to
 * ~4 s per check, which is what made the overlay lag behind navigation.
 *
 * View IDs come from the remote config (keys below) with bundled defaults, so an
 * Instagram rename can be fixed without an app release. Entries without a ':' are
 * treated as Instagram IDs ("clips_tab" → "com.instagram.android:id/clips_tab").
 */
class NodeMatcher(config: JSONObject) {

    private val reelsTabIds   = config.ids("reels_tab_ids", DEFAULT_REELS_TAB_IDS)
    private val reelViewerIds = config.ids("reel_viewer_ids", DEFAULT_REEL_VIEWER_IDS)
    private val tabBarIds     = config.ids("tab_bar_ids", DEFAULT_TAB_BAR_IDS)
    private val chatIds       = config.ids("direct_thread_ids", DEFAULT_CHAT_IDS)
    private val homeTabIds    = config.ids("home_tab_ids", DEFAULT_HOME_TAB_IDS)
    private val feedVideoIds  = config.ids("feed_video_ids", DEFAULT_FEED_VIDEO_IDS)
    private val peekIds       = config.ids("peek_ids", DEFAULT_PEEK_IDS)
    private val peekSoundIds  = config.ids("peek_sound_ids", DEFAULT_PEEK_SOUND_IDS)
    private val peekPhotoIds  = config.ids("peek_photo_ids", DEFAULT_PEEK_PHOTO_IDS)

    fun evaluate(root: AccessibilityNodeInfo): Evaluation {
        val tabBarTop = tabBarTop(root)

        // 1. Reels tab selected in the bottom nav.
        if (reelsTabIds.any { id -> root.find(id).any { it.isSelected || it.isChecked } }) {
            return Evaluation(BlockContext.REELS_TAB, tabBarTop)
        }

        // 2. A fullscreen Reel viewer that's actually on screen. The viewer's pager
        //    is kept (offscreen) in the fragment tree of other tabs, so visibility matters.
        if (reelViewerIds.any { id -> root.find(id).any { it.isVisibleToUser } }) {
            return Evaluation(BlockContext.HOME_REEL, tabBarTop)
        }

        // 3. A long-press preview of a reel (Search, profiles). It plays inline, muted.
        if (isReelPreview(root)) return Evaluation(BlockContext.HOME_REEL, null)

        // 4. No reel: note whether a chat is open, so a reel opened from it can be let through.
        val inChat = chatIds.any { id -> root.find(id).any { it.isVisibleToUser } }
        val home = !inChat && homeTabIds.any { id -> root.find(id).any { it.isSelected } }
        return Evaluation(BlockContext.NONE, tabBarTop, inChat, if (home) videosOnScreen(root) else emptyList(), home)
    }

    /**
     * A long press on a grid tile opens a preview ("peek") over the grid; it lives in
     * Instagram's main window, under the pop-up menu. A video preview has a sound toggle;
     * a photo preview has the photo view instead (a photo with music has both).
     */
    fun isReelPreview(root: AccessibilityNodeInfo): Boolean {
        if (peekIds.none { id -> root.find(id).any { it.isVisibleToUser } }) return false
        if (peekPhotoIds.any { id -> root.find(id).any { it.isVisibleToUser } }) return false
        return peekSoundIds.any { id -> root.find(id).any { it.isVisibleToUser } }
    }

    /**
     * The home feed's video bounds (nested containers share bounds; kept once), for following a scroll: one lookup, so it's fast. Only
     * call it while the home feed is known to be showing.
     */
    fun videosOnScreen(root: AccessibilityNodeInfo): List<Rect> {
        val out = ArrayList<Rect>()
        for (id in feedVideoIds) for (n in root.find(id)) {
            if (!n.isVisibleToUser) continue
            val r = Rect()
            n.getBoundsInScreen(r)
            if (r.height() > 0 && out.none { it == r }) out += r
        }
        return out
    }

    private fun tabBarTop(root: AccessibilityNodeInfo): Int? {
        for (id in tabBarIds) {
            val bar = root.find(id).firstOrNull { it.isVisibleToUser } ?: continue
            val r = Rect()
            bar.getBoundsInScreen(r)
            if (r.height() > 0) return r.top
        }
        return null
    }

    private fun AccessibilityNodeInfo.find(id: String): List<AccessibilityNodeInfo> =
        try { findAccessibilityNodeInfosByViewId(id) ?: emptyList() } catch (_: Exception) { emptyList() }

    private fun JSONObject.ids(key: String, defaults: List<String>): List<String> {
        val arr = optJSONArray(key) ?: return defaults
        val list = (0 until arr.length()).map { arr.getString(it) }
            .filter { it.isNotBlank() }
            .map { if (':' in it) it else "$IG_ID_PREFIX$it" }
        return list.ifEmpty { defaults }
    }

    companion object {
        private const val IG_ID_PREFIX = "com.instagram.android:id/"
        private val DEFAULT_REELS_TAB_IDS   = listOf("${IG_ID_PREFIX}clips_tab")
        private val DEFAULT_REEL_VIEWER_IDS = listOf("${IG_ID_PREFIX}clips_viewer_view_pager")
        private val DEFAULT_TAB_BAR_IDS     = listOf("${IG_ID_PREFIX}tab_bar")
        private val DEFAULT_HOME_TAB_IDS    = listOf("${IG_ID_PREFIX}feed_tab")
        private val DEFAULT_FEED_VIDEO_IDS  = listOf("${IG_ID_PREFIX}video_container")
        private val DEFAULT_PEEK_IDS        = listOf("${IG_ID_PREFIX}peek_container")
        private val DEFAULT_PEEK_SOUND_IDS  = listOf("${IG_ID_PREFIX}indicator")
        private val DEFAULT_PEEK_PHOTO_IDS  = listOf("${IG_ID_PREFIX}row_feed_photo_imageview")
        private val DEFAULT_CHAT_IDS        = listOf(
            "${IG_ID_PREFIX}direct_thread_header", "${IG_ID_PREFIX}thread_view_root"
        )
    }
}
