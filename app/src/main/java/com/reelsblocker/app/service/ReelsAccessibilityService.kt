package com.reelsblocker.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.reelsblocker.app.data.AppDatabase
import com.reelsblocker.app.data.AppPreferences
import com.reelsblocker.app.data.entities.BlockEvent
import com.reelsblocker.app.engine.BlockContext
import com.reelsblocker.app.engine.ConfigFetcher
import com.reelsblocker.app.engine.Evaluation
import com.reelsblocker.app.engine.NodeMatcher
import com.reelsblocker.app.engine.ScheduleEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

private const val LOG_TAG = "ReelsBlocker"

/**
 * Receives accessibility events from Instagram, asks [NodeMatcher] whether a Reel
 * is on screen, and tells [OverlayService] to show or hide the block overlay.
 *
 * Instagram sends dozens of content-changed events per second while a video plays.
 * Evaluations are coalesced: at most one is queued on the worker thread at any time,
 * and it always reads the latest screen, so the overlay never lags behind a backlog.
 */
class ReelsAccessibilityService : AccessibilityService() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)

    private lateinit var workerThread: HandlerThread
    private lateinit var workerHandler: Handler

    private lateinit var prefs: AppPreferences
    private lateinit var scheduleEngine: ScheduleEngine
    private lateinit var db: AppDatabase

    // Bundled defaults right away; replaced by the remote config once it loads.
    @Volatile private var nodeMatcher = NodeMatcher(JSONObject())

    private var sessionPill: SessionPill? = null

    // Worker-thread state
    private var lastBlockContext = BlockContext.NONE
    private var lastTabBarTop: Int? = null

    private val evalPending = AtomicBoolean(false)
    private val evalRunnable = Runnable {
        evalPending.set(false)
        evaluateNow()
    }

    // ── Watching time (worker thread) ───────────────────────────────────────────
    /**
     * What's being spent while a reel is on screen: minutes bought by unlocking with a
     * reason, or else today's allowance. Both count only while watching.
     */
    private enum class Budget { UNLOCK, ALLOWANCE }

    private fun budgetLeft(b: Budget): Long = when (b) {
        Budget.UNLOCK -> prefs.unlock.leftMs()
        Budget.ALLOWANCE -> prefs.allowance.remainingMs()
    }

    /** The budget to spend now, if any is left. Unlocked minutes go first. */
    private fun availableBudget(): Budget? = when {
        prefs.unlock.leftMs() > 0L -> Budget.UNLOCK
        prefs.allowance.remainingMs() > 0L -> Budget.ALLOWANCE
        else -> null
    }

    private fun showPill(b: Budget, left: Long) =
        sessionPill?.show(left, if (b == Budget.ALLOWANCE) " today" else "")

    /** elapsedRealtime when the current stretch of watching started counting; 0 = not spending. */
    private var spendingSince = 0L
    private var spending: Budget? = null
    private val spendTick = object : Runnable {
        override fun run() {
            val b = spending ?: return
            val left = charge()
            showPill(b, left)
            if (left <= 0L) {
                // Used up: the next evaluation moves on to the allowance, or blocks.
                stopSpending()
                requestEvaluation()
            } else {
                workerHandler.postDelayed(this, 1000L)
            }
        }
    }

    /** Charges the time since the last charge to the budget being spent. Returns what's left. */
    private fun charge(): Long {
        val b = spending ?: return 0L
        val now = SystemClock.elapsedRealtime()
        val delta = now - spendingSince
        spendingSince = now
        return when (b) {
            Budget.UNLOCK -> prefs.unlock.spend(delta)
            Budget.ALLOWANCE -> prefs.allowance.spend(delta)
        }
    }

    private fun startSpending(b: Budget) {
        if (spending == b) return
        if (spending != null) stopSpending()
        spending = b
        spendingSince = SystemClock.elapsedRealtime()
        showPill(b, budgetLeft(b))
        workerHandler.postDelayed(spendTick, 1000L)
    }

    private fun stopSpending() {
        if (spending == null) return
        charge()
        spending = null
        spendingSince = 0L
        workerHandler.removeCallbacks(spendTick)
        sessionPill?.show(null)
    }

    // Debounced hide for the fullscreen viewer, whose tree briefly drops out
    // between Reels while swiping. Cancelled if a fresh block fires first.
    private var hidePending = false
    private val hideRunnable = Runnable {
        hidePending = false
        if (lastBlockContext != BlockContext.NONE) {
            Log.d(LOG_TAG, "handle: debounced hide fired for $lastBlockContext")
            hideOverlay()
        }
    }

    // Grayscale goes back to colour a moment after leaving Instagram, so a flicker of
    // another window (a system dialog, the share sheet) doesn't flash colour back in.
    private val mainHandler = Handler(android.os.Looper.getMainLooper())
    private val grayscaleOff = Runnable { Grayscale.restore(this) }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = AppPreferences(this)
        // Left grey by a crash or a restart while Instagram was open.
        Grayscale.restore(this)
        scheduleEngine = ScheduleEngine(this)
        db = AppDatabase.get(this)

        workerThread = HandlerThread("rb-accessibility-worker").also { it.start() }
        workerHandler = Handler(workerThread.looper)

        scope.launch {
            nodeMatcher = NodeMatcher(ConfigFetcher.load(this@ReelsAccessibilityService))
        }

        startService(Intent(this, OverlayService::class.java))

        sessionPill = SessionPill(this)
        feedCovers = FeedVideoCovers(this)
        instance = this
    }

    private var feedCovers: FeedVideoCovers? = null
    private var evalReadAt = 0L
    /** True while the home feed is showing with its videos covered. */
    @Volatile private var coversActive = false
    private val coverReadPending = AtomicBoolean(false)
    private var coverTop = 0
    private var coverBottom = 0

    /** Instagram's feed starts below the status bar; videos are cut off there. */
    private val statusBarHeight: Int by lazy { readStatusBarHeight() }

    @android.annotation.SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun readStatusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    @Volatile private var lastScrollAt = 0L

    /** True while the feed is moving (a scroll event in the last moment). */
    private fun feedScrolling() = SystemClock.uptimeMillis() - lastScrollAt < SCROLL_SETTLE_MS

    /**
     * The quick reading while the feed moves: one lookup, just where the videos are now
     * (a few ms, against ~200 for a full reading). It repeats every frame until the feed
     * settles. Worker thread.
     */
    private val coverRead = object : Runnable {
        override fun run() {
            if (!coversActive) { coverReadPending.set(false); return }
            val root = rootInActiveWindow
            if (root != null && root.packageName?.toString() == INSTAGRAM_PACKAGE) {
                val rects = nodeMatcher.videosOnScreen(root)
                if (coversActive) feedCovers?.show(rects, SystemClock.uptimeMillis(), coverTop, coverBottom)
            }
            if (feedScrolling()) workerHandler.postDelayed(this, 16L)
            else coverReadPending.set(false)
        }
    }

    /**
     * Home-feed videos: covered while Reels are closed (no window, no unlocked minutes,
     * none of today's allowance left). Worker thread.
     */
    private fun updateFeedCovers(eval: Evaluation) {
        val closed = eval.feedVideos.isNotEmpty() &&
            !scheduleEngine.isWindowOpenNow() && availableBudget() == null
        // In the feed with Reels closed, keep following the scroll even between videos.
        coversActive = eval.inHomeFeed &&
            !scheduleEngine.isWindowOpenNow() && availableBudget() == null
        coverTop = statusBarHeight
        coverBottom = eval.tabBarTop ?: resources.displayMetrics.heightPixels
        if (closed) {
            // While the feed moves, the quick reading places the covers; this one is stale.
            if (!feedScrolling()) feedCovers?.show(eval.feedVideos, evalReadAt, coverTop, coverBottom)
        } else if (feedCovers?.isShowing == true) {
            feedCovers?.hide()
        }
    }

    /** Called when the user unlocks with a reason: the reel on screen starts spending it. */
    fun onUnlocked() = requestEvaluation()

    /**
     * "Turn back" on the block screen: back to where the user was in Instagram, not out of it.
     * On the Reels tab that's the Home tab. On a reel opened from the feed, a chat or Search,
     * it's one step back. If that still shows Reels, the Home tab; only if that fails too,
     * the phone's home screen. The block screen stays up until the reel is gone.
     */
    fun turnBack() {
        workerHandler.post {
            val ok = if (lastBlockContext == BlockContext.REELS_TAB) clickHomeTab() else false
            if (!ok) performGlobalAction(GLOBAL_ACTION_BACK)
            workerHandler.postDelayed({ afterTurnBack(firstTry = true) }, TURN_BACK_CHECK_MS)
        }
    }

    /** Worker thread. Did turning back leave Reels? If not, try the Home tab, then leave. */
    private fun afterTurnBack(firstTry: Boolean) {
        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != INSTAGRAM_PACKAGE ||
            nodeMatcher.evaluate(root).context == BlockContext.NONE) {
            if (lastBlockContext != BlockContext.NONE) hideOverlay()
            return
        }
        if (firstTry && clickHomeTab()) {
            workerHandler.postDelayed({ afterTurnBack(firstTry = false) }, TURN_BACK_CHECK_MS)
            return
        }
        Log.d(LOG_TAG, "turnBack: still on Reels, leaving Instagram")
        performGlobalAction(GLOBAL_ACTION_HOME)
        hideOverlay()
    }

    /** Taps Instagram's Home tab, if it's on screen. */
    private fun clickHomeTab(): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != INSTAGRAM_PACKAGE) return false
        val tab = root.findAccessibilityNodeInfosByViewId(HOME_TAB_ID).firstOrNull { it.isVisibleToUser }
            ?: return false
        return tab.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString()

        if (pkg != INSTAGRAM_PACKAGE) {
            // Hide only on a real foreground app switch; ignore our own overlay,
            // system UI (notification shade) and system dialogs.
            // Our own screens (not our overlay windows) count as leaving Instagram.
            val ownScreen = pkg == packageName && event.className?.toString() in OWN_SCREENS
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                pkg != null && (ownScreen || pkg !in HIDE_IGNORE_PACKAGES) && !isKeyboard(pkg)) {
                sessionPill?.setInInstagram(false)
                coversActive = false
                feedCovers?.hide()
                workerHandler.post { stopSpending() }
                mainHandler.removeCallbacks(grayscaleOff)
                mainHandler.postDelayed(grayscaleOff, GRAYSCALE_OFF_DELAY_MS)
                workerHandler.post {
                    if (lastBlockContext != BlockContext.NONE) {
                        Log.d(LOG_TAG, "handle: left Instagram (pkg=$pkg), hide")
                        hideOverlay()
                    }
                }
            }
            return
        }

        // The feed's scroll events carry how far it moved: the covers follow at once.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            android.os.Build.VERSION.SDK_INT >= 28 && event.scrollDeltaY != 0) {
            feedCovers?.onScrolled(event.scrollDeltaY)
            // While the feed moves, follow it frame by frame with the quick reading.
            lastScrollAt = SystemClock.uptimeMillis()
            if (coversActive && coverReadPending.compareAndSet(false, true)) workerHandler.post(coverRead)
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            sessionPill?.setInInstagram(true)
            mainHandler.removeCallbacks(grayscaleOff)
            if (prefs.grayscaleEnabled) Grayscale.turnOn(this)
        }
        requestEvaluation()
    }

    /** The keyboard opening over the overlay's intention form is not "leaving Instagram". */
    private fun isKeyboard(pkg: String): Boolean {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == pkg }
    }

    /** Queue one evaluation unless one is already waiting; that one will see the latest screen. */
    private fun requestEvaluation() {
        if (evalPending.compareAndSet(false, true)) workerHandler.post(evalRunnable)
    }

    private fun evaluateNow() {
        val t0 = SystemClock.uptimeMillis()
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != INSTAGRAM_PACKAGE) return
        var eval = nodeMatcher.evaluate(root)
        // When the videos were read: the reading's last step (see FeedVideoCovers).
        evalReadAt = SystemClock.uptimeMillis()
        // A long-press preview sits in Instagram's main window while its pop-up menu is the
        // active one, so look under the pop-up too.
        if (eval.context == BlockContext.NONE && reelPreviewUnderPopup(root)) {
            eval = Evaluation(BlockContext.HOME_REEL, null)
        }
        val dt = SystemClock.uptimeMillis() - t0
        if (dt > SLOW_EVAL_MS) Log.w(LOG_TAG, "slow evaluation: ${dt}ms -> ${eval.context}")
        handle(eval)
    }

    /**
     * Reels opened from a chat aren't blocked or counted, for now: until swiping past the
     * one a friend sent can be blocked on its own, blocking it would block the friend too.
     * Worker thread only.
     */
    private var lastScreenWasChat = false
    private var reelFromChat = false

    /** Instagram's other app windows (under a pop-up), checked for a reel preview. */
    private fun reelPreviewUnderPopup(active: android.view.accessibility.AccessibilityNodeInfo): Boolean {
        val others = try { windows } catch (_: Exception) { return false }
        val activeId = active.windowId
        for (w in others) {
            if (w.type != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (w.id == activeId) continue
            val r = w.root ?: continue
            if (r.packageName?.toString() != INSTAGRAM_PACKAGE) continue
            if (nodeMatcher.isReelPreview(r)) return true
        }
        return false
    }

    private fun handle(eval: Evaluation) {
        val context = eval.context
        if (context == BlockContext.NONE) {
            if (eval.inChat != lastScreenWasChat) Log.d(LOG_TAG, "handle: in a chat = ${eval.inChat}")
            lastScreenWasChat = eval.inChat
            updateFeedCovers(eval)
            // Back in the chat keeps the mark; anywhere else clears it.
            reelFromChat = reelFromChat && eval.inChat
            // No reel on screen: the allowance pauses.
            stopSpending()
            if (lastBlockContext == BlockContext.NONE) return
            val inUnlockFlow = OverlayService.inUnlockFlow
            if (lastBlockContext == BlockContext.HOME_REEL || inUnlockFlow) {
                // Start the grace period once; later NONE results must not restart it.
                // The unlock flow gets a longer one: the keyboard opening makes Instagram
                // re-lay out, and a blip there would throw away what the user typed.
                if (!hidePending) {
                    hidePending = true
                    workerHandler.postDelayed(
                        hideRunnable, if (inUnlockFlow) UNLOCK_FLOW_DEBOUNCE_MS else HIDE_DEBOUNCE_MS
                    )
                }
            } else {
                Log.d(LOG_TAG, "handle: $lastBlockContext → NONE, hide")
                hideOverlay()
            }
            return
        }

        cancelPendingHide()
        coversActive = false
        if (feedCovers?.isShowing == true) feedCovers?.hide()

        // A reel opened from a chat (the chat was on screen moments ago): let it play.
        if (context == BlockContext.HOME_REEL &&
            (reelFromChat || lastScreenWasChat)) {
            if (!reelFromChat) Log.d(LOG_TAG, "handle: reel opened from a chat, let it play")
            reelFromChat = true
            stopSpending()
            if (lastBlockContext != BlockContext.NONE) hideOverlay()
            return
        }
        reelFromChat = false

        // The daily Reels window is open: nothing to block or count.
        if (scheduleEngine.isWindowOpenNow()) {
            stopSpending()
            if (lastBlockContext != BlockContext.NONE) {
                Log.d(LOG_TAG, "handle: access allowed, hide")
                hideOverlay()
            }
            return
        }

        // Unlocked minutes, else today's allowance: Reels just play, and the clock runs
        // only while a reel is on screen.
        val budget = availableBudget()
        if (budget != null) {
            if (lastBlockContext != BlockContext.NONE) hideOverlay()
            startSpending(budget)
            return
        }
        stopSpending()

        if (lastBlockContext != BlockContext.NONE) {
            // Already showing. Only resize if Instagram's tab bar appeared/disappeared/moved.
            lastBlockContext = context
            if (eval.tabBarTop != lastTabBarTop) {
                lastTabBarTop = eval.tabBarTop
                OverlayService.show(this, context, prefs.blockMode, eval.tabBarTop)
            }
            return
        }

        Log.d(LOG_TAG, "handle: NONE → $context, show overlay (tabBarTop=${eval.tabBarTop})")
        lastBlockContext = context
        lastTabBarTop = eval.tabBarTop
        recordBlockEvent(context)
        OverlayService.show(this, context, prefs.blockMode, eval.tabBarTop)
    }

    private fun cancelPendingHide() {
        workerHandler.removeCallbacks(hideRunnable)
        hidePending = false
    }

    private fun hideOverlay() {
        cancelPendingHide()
        OverlayService.hide(this)
        lastBlockContext = BlockContext.NONE
        lastTabBarTop = null
    }

    /**
     * Logs the block. Only the first block in a [CREDIT_COOLDOWN_MS] window earns the
     * "time saved" credit, so bouncing between tabs doesn't add 15 minutes each time.
     */
    private fun recordBlockEvent(context: BlockContext) {
        val now = System.currentTimeMillis()
        val credited = now - prefs.lastCreditedBlockAt >= CREDIT_COOLDOWN_MS
        if (credited) prefs.lastCreditedBlockAt = now
        scope.launch {
            db.blockEventDao().insert(
                BlockEvent(
                    timestamp = now,
                    contextType = context.name,
                    durationSavedMs = if (credited) CREDIT_PER_BLOCK_MS else 0L
                )
            )
        }
    }

    override fun onInterrupt() {
        OverlayService.hide(this)
        feedCovers?.hide()
        Grayscale.restore(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        feedCovers?.hide()
        mainHandler.removeCallbacks(grayscaleOff)
        Grayscale.restore(this)
        if (instance === this) instance = null
        sessionPill?.stop()
        if (::workerHandler.isInitialized) {
            if (spending != null) charge()
            workerHandler.removeCallbacksAndMessages(null)
            workerThread.quitSafely()
        }
        job.cancel()
    }

    companion object {
        const val INSTAGRAM_PACKAGE = "com.instagram.android"

        /** The running service, for the overlay's "Turn back" and unlock session. */
        @Volatile var instance: ReelsAccessibilityService? = null
            private set

        // The fullscreen viewer's tree can drop out for a moment while Instagram
        // re-lays it out. The overlay blocks touches, so the user can't swipe between
        // Reels underneath it; a short grace period is enough to ride out a blip.
        private const val HIDE_DEBOUNCE_MS = 200L
        private const val UNLOCK_FLOW_DEBOUNCE_MS = 600L

        private const val SLOW_EVAL_MS = 150L
        private const val TURN_BACK_CHECK_MS = 600L
        /** The feed counts as moving until this long after its last scroll event. */
        private const val SCROLL_SETTLE_MS = 300L
        private const val HOME_TAB_ID = "com.instagram.android:id/feed_tab"
        private const val GRAYSCALE_OFF_DELAY_MS = 600L

        // A non-zero durationSavedMs marks a block that counts as a pause (the first in
        // each cooldown window). The app no longer shows it as time saved.
        private const val CREDIT_PER_BLOCK_MS = 15 * 60 * 1000L
        private const val CREDIT_COOLDOWN_MS  = 15 * 60 * 1000L

        /** The app's own screens. Its overlay views (block screen, breathing) are not in here. */
        private val OWN_SCREENS = setOf(
            "com.reelsblocker.app.ui.MainActivity",
            "com.reelsblocker.app.ui.SettingsActivity",
            "com.reelsblocker.app.ui.StrugglingLogActivity",
            "com.reelsblocker.app.ui.AlbumActivity",
            "com.reelsblocker.app.ui.FieldNotesActivity"
        )

        private val HIDE_IGNORE_PACKAGES = setOf(
            "com.reelsblocker.app",  // our own overlay window
            "com.android.systemui",  // notification shade / status bar
            "android"                // system dialogs
        )
    }
}
