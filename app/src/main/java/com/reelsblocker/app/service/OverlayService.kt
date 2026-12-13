package com.reelsblocker.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.reelsblocker.app.R
import com.reelsblocker.app.data.AppDatabase
import com.reelsblocker.app.data.AppPreferences
import com.reelsblocker.app.data.BlockMode
import com.reelsblocker.app.data.PeriodStats
import com.reelsblocker.app.data.Stats
import com.reelsblocker.app.data.entities.IntentionEntry
import com.reelsblocker.app.data.entities.StrugglingEntry
import com.reelsblocker.app.engine.BlockContext
import com.reelsblocker.app.ui.BreathingOverlayView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.reelsblocker.app.garden.Garden
import com.reelsblocker.app.garden.GardenEngine
import com.reelsblocker.app.garden.GardenRules
import com.reelsblocker.app.garden.GardenSync
import com.reelsblocker.app.garden.Stretch
import com.reelsblocker.app.ui.garden.ForestPainter
import com.reelsblocker.app.ui.garden.ForestView
import com.reelsblocker.app.ui.garden.GardenText
import java.time.LocalDate
import java.time.ZoneId

/**
 * Foreground service that owns the block overlay window.
 *
 * Flow (INTENTION_UNLOCK mode):
 *   OverlayService.show() → block screen with "Turn back" (Step 0)
 *                         → BreathingOverlayView (Step 1 — 6s)
 *                         → intention form (Step 2)
 *                         → validation (Step 3)
 *                         → timer starts, overlay hides (Step 4)
 *
 * Flow (FULL_BLOCK mode):
 *   OverlayService.show() → stats screen with no unlock path
 */
class OverlayService : Service() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.Main + job)

    private lateinit var wm: WindowManager
    private lateinit var prefs: AppPreferences
    private lateinit var db: AppDatabase

    private var overlayView: android.view.View? = null
    private var statsJob: kotlinx.coroutines.Job? = null
    private var gardenJob: kotlinx.coroutines.Job? = null
    /** The stretch growing while the block screen is up, if any. */
    private var growing: Stretch? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = AppPreferences(this)
        db = AppDatabase.get(this)
        startForeground(NOTIFICATION_ID, buildNotification())
        // If we crashed while blocking, give the user their sound back.
        releaseMediaPause()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                val context = BlockContext.valueOf(
                    intent.getStringExtra(EXTRA_CONTEXT) ?: BlockContext.NONE.name
                )
                val mode = BlockMode.valueOf(
                    intent.getStringExtra(EXTRA_MODE) ?: BlockMode.FULL_BLOCK.name
                )
                val tabBarTop = intent.getIntExtra(EXTRA_TAB_BAR_TOP, -1).takeIf { it >= 0 }
                if (context != BlockContext.NONE) showOverlay(context, mode, tabBarTop)
            }
            ACTION_HIDE -> hideOverlay()
        }
        return START_STICKY
    }

    // ── Overlay lifecycle ─────────────────────────────────────────────────────

    private fun showOverlay(context: BlockContext, mode: BlockMode, tabBarTop: Int?) {
        overlayView?.let { existing ->
            // Already showing — just follow Instagram's tab bar if it moved/appeared.
            val lp = existing.layoutParams as WindowManager.LayoutParams
            val h = computeOverlayHeight(tabBarTop)
            if (lp.height != h) {
                lp.height = h
                try { wm.updateViewLayout(existing, lp) } catch (_: Exception) { }
            }
            return
        }
        if (!Settings.canDrawOverlays(this)) return

        // Root that catches Back while the intention form has keyboard focus.
        val themed = android.view.ContextThemeWrapper(this, R.style.Theme_ReelsBLocker)
        val view = object : android.widget.FrameLayout(themed) {
            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                    if (event.action == android.view.KeyEvent.ACTION_UP) backToStats(this)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        LayoutInflater.from(themed).inflate(R.layout.overlay_block, view, true)
        overlayView = view

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            computeOverlayHeight(tabBarTop),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        wm.addView(view, params)
        pauseBackgroundMedia()
        bindOverlayData(view, mode)
    }

    private fun bindOverlayData(view: android.view.View, mode: BlockMode) {
        // Live: the block that triggered this overlay is written to the DB a moment
        // after it shows, and the numbers update when it lands.
        statsJob?.cancel()
        statsJob = scope.launch {
            launch { Stats.today(db).collect { bindToday(view, it) } }
        }
        bindGarden(view, mode)

        view.findViewById<android.view.View>(R.id.btn_turn_back).setOnClickListener { turnBack() }

        // "Having a hard moment?" — logs the moment and says so; nothing else changes.
        view.findViewById<TextView>(R.id.btn_struggling).setOnClickListener { btn ->
            scope.launch(Dispatchers.IO) { db.strugglingDao().insert(StrugglingEntry()) }
            (btn as TextView).text = "Noted. Be gentle with yourself."
            btn.isEnabled = false
        }

        view.findViewById<android.view.View>(R.id.btn_plant_seed).setOnClickListener { plantSeed() }

        val unlock = view.findViewById<android.view.View>(R.id.btn_unlock)
        if (mode == BlockMode.INTENTION_UNLOCK) {
            unlock.visibility = android.view.View.VISIBLE
            unlock.setOnClickListener { startBreathingFlow(view) }
        } else {
            unlock.visibility = android.view.View.GONE
        }
    }

    private fun bindToday(view: android.view.View, stats: PeriodStats) {
        val paused = "${stats.attempts} ${stats.pausedLabel} today"
        // The block screen only shows once the allowance is used up; say so.
        val minutes = com.reelsblocker.app.data.AppPreferences(this).allowance.minutes()
        view.findViewById<TextView>(R.id.tv_paused_line).text =
            if (minutes > 0) "Today’s $minutes min of Reels are used\n$paused" else paused
    }

    // ── Garden ────────────────────────────────────────────────────────────────

    /**
     * Fills in the garden after the screen is already up, so blocking stays fast.
     * While a stretch grows, the sprout ticks along and the unlock button says what
     * it would cost.
     */
    private fun bindGarden(view: android.view.View, mode: BlockMode) {
        gardenJob?.cancel()
        gardenJob = scope.launch {
            val engine = Garden.engine(applicationContext)
            while (true) {
                val snap = withContext(Dispatchers.IO) { engine.snapshot() }
                growing = snap.growing?.stretch
                renderGarden(view, mode, snap)
                val s = growing ?: break
                // Tick the sprout until it blooms, then show the garden it joins.
                while (System.currentTimeMillis() < s.endsAt) {
                    renderSprout(view, s)
                    delay(if (engine.minuteMs < 60_000L) 500L else 5_000L)
                }
            }
        }
    }

    private fun renderGarden(view: android.view.View, mode: BlockMode, snap: GardenEngine.Snapshot) {
        val s = snap.growing?.stretch
        val grow = view.findViewById<android.view.View>(R.id.layout_growing)
        val idle = view.findViewById<android.view.View>(R.id.layout_idle)
        val plant = view.findViewById<TextView>(R.id.btn_plant_seed)
        val back = view.findViewById<TextView>(R.id.btn_turn_back)
        val unlock = view.findViewById<TextView>(R.id.btn_unlock)
        grow.visibility = if (s != null) android.view.View.VISIBLE else android.view.View.GONE
        idle.visibility = if (s == null) android.view.View.VISIBLE else android.view.View.GONE
        plant.visibility = if (s == null) android.view.View.VISIBLE else android.view.View.GONE

        // With a sprout to protect, turning back is the main action; otherwise planting is.
        if (s == null) {
            back.setBackgroundResource(R.drawable.bg_btn_outline)
            back.setTextColor(getColor(R.color.rb_ink))
        } else {
            back.setBackgroundResource(R.drawable.bg_btn_primary)
            back.setTextColor(getColor(R.color.rb_on_sage))
        }
        if (mode == BlockMode.INTENTION_UNLOCK) {
            unlock.text = if (s != null) "Unlock anyway · your ${GardenText.name(s.speciesId)} will wilt"
                          else "I have a reason to watch"
        }

        if (s != null) {
            view.findViewById<TextView>(R.id.tv_growing_chip).text =
                "${GardenText.title(s.speciesId)} · ${GardenText.duration(s.durationMin)} stretch"
            view.findViewById<TextView>(R.id.tv_growing_title).text = "Your ${GardenText.name(s.speciesId)} is growing"
            view.findViewById<TextView>(R.id.tv_planted_at).text = "Planted ${GardenText.hhmm(s.startedAt)}"
            view.findViewById<TextView>(R.id.tv_blooms_at).text = "Blooms ${GardenText.hhmm(s.endsAt)}"
            view.findViewById<ForestView>(R.id.forest_sprout).set(snap.plants, null)
            renderSprout(view, s)
            return
        }

        val season = snap.season
        val count = snap.plants.size
        view.findViewById<TextView>(R.id.tv_garden_name).text = "Your ${season.kind.label.lowercase()} garden"
        view.findViewById<TextView>(R.id.tv_garden_count).text = "$count plant${if (count == 1) "" else "s"}"
        view.findViewById<ForestView>(R.id.forest_garden).apply {
            radius = 18f * resources.displayMetrics.density
            set(snap.plants, null)
        }
        val waiting = snap.waiting.firstOrNull()
        view.findViewById<TextView>(R.id.btn_plant_seed).text =
            if (waiting != null) "Plant your ${GardenText.name(waiting.speciesId)}" else "Plant a seed"
        val newest = snap.openClearings - 1
        val inNewest = snap.plants.count { it.spot / GardenRules.CLEARING_SIZE == newest }
        val left = GardenRules.CLEARING_SIZE - inNewest
        view.findViewById<TextView>(R.id.tv_garden_note).text = when {
            waiting != null -> "Your ${GardenText.name(waiting.speciesId)} bloomed. Find it a spot in your garden."
            else -> "$left spot${if (left == 1) "" else "s"} left in the ${if (newest % 2 == 0) "meadow" else "pond clearing"}"
        }
    }

    private fun renderSprout(view: android.view.View, s: Stretch) {
        val now = System.currentTimeMillis()
        val p = s.progressAt(now)
        val left = s.endsAt - now
        view.findViewById<ForestView>(R.id.forest_sprout).setSprout(ForestPainter.Sprout(s.speciesId, p))
        view.findViewById<TextView>(R.id.tv_growing_body).text =
            (if (left < 60_000L) "Less than a minute and it blooms." else "${GardenText.left(left)} more and it blooms.") +
                "\nTurning back keeps it safe."
        view.findViewById<android.widget.ProgressBar>(R.id.progress_sprout).progress = (p * 1000).toInt()
    }

    /** "Plant a seed": open the app's seed picker and step away from Instagram. */
    private fun plantSeed() {
        startActivity(Intent(this, com.reelsblocker.app.ui.MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(com.reelsblocker.app.ui.MainActivity.EXTRA_OPEN_PICKER, true)
        })
        hideOverlay()
    }

    /** "Turn back": back to where the user was in Instagram (see [ReelsAccessibilityService.turnBack]). */
    private fun turnBack() {
        overlayView?.let {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .hideSoftInputFromWindow(it.windowToken, 0)
        }
        inUnlockFlow = false
        val service = ReelsAccessibilityService.instance
        if (service != null) {
            // Instagram must get the Back, not our window (the intention form takes focus).
            overlayView?.let { setOverlayFocusable(it, false) }
            // The service hides the block screen once the reel is gone.
            service.turnBack()
            return
        }
        startActivity(Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        hideOverlay()
    }

    /** Step 1 — 6-second breathing animation, then shows intention form. */
    private fun startBreathingFlow(parent: android.view.View) {
        inUnlockFlow = true
        val container = parent.findViewById<android.view.ViewGroup>(R.id.container_breathing)
        container.visibility = android.view.View.VISIBLE
        parent.findViewById<android.view.View>(R.id.layout_stats).visibility =
            android.view.View.GONE

        val breathingView = BreathingOverlayView(parent.context)
        container.addView(breathingView)
        breathingView.findViewById<android.view.View>(R.id.btn_breathing_cancel)
            .setOnClickListener { backToStats(parent) }
        breathingView.start {
            // Breathing complete → show intention form, unless the overlay was
            // dismissed or reset in the meantime.
            if (breathingView.parent == null || overlayView !== parent) return@start
            container.removeView(breathingView)
            showIntentionForm(parent)
        }
    }

    /** Step 2 + 3 — Intention form with validation. */
    private fun showIntentionForm(parent: android.view.View) {
        parent.findViewById<android.view.View>(R.id.container_breathing).visibility =
            android.view.View.GONE
        val formLayout = parent.findViewById<android.view.View>(R.id.layout_intention_form)
        formLayout.visibility = android.view.View.VISIBLE

        val etIntention = parent.findViewById<android.widget.EditText>(R.id.et_intention)
        setOverlayFocusable(parent, true)
        etIntention.requestFocus()
        // The window only gets focus after updateViewLayout is applied; open the
        // keyboard once it has it.
        val showKeyboard = {
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(etIntention, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
        if (etIntention.hasWindowFocus()) showKeyboard() else {
            etIntention.viewTreeObserver.addOnWindowFocusChangeListener(
                object : android.view.ViewTreeObserver.OnWindowFocusChangeListener {
                    override fun onWindowFocusChanged(hasFocus: Boolean) {
                        if (!hasFocus) return
                        etIntention.viewTreeObserver.removeOnWindowFocusChangeListener(this)
                        showKeyboard()
                    }
                })
        }
        parent.findViewById<TextView>(R.id.tv_wilt_warning).apply {
            val s = growing
            visibility = if (s != null) android.view.View.VISIBLE else android.view.View.GONE
            if (s != null) text = "Opening Reels now wilts your ${GardenText.name(s.speciesId)}. " +
                "Your next finished stretch can nurse it back."
        }
        val rgDuration  = parent.findViewById<android.widget.RadioGroup>(R.id.rg_duration)
        val btnSubmit   = parent.findViewById<TextView>(R.id.btn_submit_intention)
        val tvError     = parent.findViewById<TextView>(R.id.tv_intention_error)

        val minutesFor = { id: Int ->
            when (id) {
                R.id.rb_5  -> 5
                R.id.rb_10 -> 10
                R.id.rb_15 -> 15
                else       -> 0
            }
        }
        val label = { btnSubmit.text = "Open Reels for ${minutesFor(rgDuration.checkedRadioButtonId)} min" }
        label()
        rgDuration.setOnCheckedChangeListener { _, _ -> label() }
        parent.findViewById<android.view.View>(R.id.btn_skip).setOnClickListener { turnBack() }

        btnSubmit.setOnClickListener {
            val text = etIntention.text.toString().trim()
            val minutes = minutesFor(rgDuration.checkedRadioButtonId)

            scope.launch {
                val error = validateIntention(text, minutes)
                if (error != null) {
                    tvError.text = error
                    tvError.visibility = android.view.View.VISIBLE
                } else {
                    tvError.visibility = android.view.View.GONE
                    grantAccess(text, minutes)
                }
            }
        }
    }

    /** Step 3 — Validation rules. Returns error string or null if valid. */
    private suspend fun validateIntention(text: String, minutes: Int): String? {
        if (text.length < 20) return "A little more detail, please (at least 20 characters)."
        if (minutes == 0) return "Pick how long you’ll stay."
        val recent = db.intentionDao().lastNTexts(3)
        if (recent.any { it.equals(text, ignoreCase = true) }) {
            return "You used this reason recently. What’s different this time?"
        }
        return null
    }

    /** Step 4 — Log the intention, start timer, hide overlay. */
    private fun grantAccess(text: String, minutes: Int) {
        scope.launch(Dispatchers.IO) {
            db.intentionDao().insert(IntentionEntry(
                intentionText = text,
                plannedMinutes = minutes,
                accessGranted = true
            ))
        }
        val until = System.currentTimeMillis() + (minutes * 60_000L)
        prefs.sessionActiveUntil = until

        // Countdown pill over Instagram; blocks again the moment the session ends.
        ReelsAccessibilityService.instance?.startSession(until)

        // Unlocking is the garden's stake: a sprout that's still growing wilts.
        val appContext = applicationContext
        scope.launch(Dispatchers.IO) {
            Garden.engine(appContext).onUnlock()
            GardenSync.syncNow(appContext)
        }

        hideOverlay()
    }

    /**
     * The overlay is normally not focusable, so Instagram keeps key focus and Back works
     * as usual. The intention form needs focus for the keyboard; while it has it, Back
     * returns to the stats screen instead.
     */
    private fun setOverlayFocusable(view: android.view.View, focusable: Boolean) {
        val lp = view.layoutParams as? WindowManager.LayoutParams ?: return
        lp.flags = if (focusable) lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                   else lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        lp.softInputMode = if (focusable) WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                           else WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
        try { wm.updateViewLayout(view, lp) } catch (_: Exception) { }
    }

    private fun backToStats(root: android.view.View) {
        inUnlockFlow = false
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(root.windowToken, 0)
        root.findViewById<android.view.View>(R.id.layout_intention_form).visibility = android.view.View.GONE
        root.findViewById<android.view.ViewGroup>(R.id.container_breathing).apply {
            removeAllViews()
            visibility = android.view.View.GONE
        }
        root.findViewById<android.view.View>(R.id.tv_intention_error).visibility = android.view.View.GONE
        root.findViewById<android.view.View>(R.id.layout_stats).visibility = android.view.View.VISIBLE
        setOverlayFocusable(root, false)
    }

    private fun hideOverlay() {
        inUnlockFlow = false
        statsJob?.cancel()
        statsJob = null
        gardenJob?.cancel()
        gardenJob = null
        growing = null
        releaseMediaPause()
        overlayView?.let {
            try { wm.removeView(it) } catch (_: Exception) { }
            overlayView = null
        }
    }

    // ── Background audio ──────────────────────────────────────────────────────

    // Instagram keeps playing the Reel underneath the overlay. Taking transient
    // audio focus makes it pause; releasing focus on hide lets it carry on normally.
    private val focusRequest by lazy {
        android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setOnAudioFocusChangeListener { }
            .build()
    }
    private var holdingFocus = false

    /**
     * Silences Reels while the block screen is up. Audio focus alone isn't reliable:
     * Instagram sometimes keeps the sound going behind the overlay. So the media
     * stream is muted as well, but only if the user hadn't muted it already, and it's
     * restored on hide. The flag is persisted so a crash can't leave the phone muted.
     */
    private fun pauseBackgroundMedia() {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        holdingFocus = am.requestAudioFocus(focusRequest) ==
            android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!am.isStreamMute(android.media.AudioManager.STREAM_MUSIC)) {
            try {
                am.adjustStreamVolume(
                    android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_MUTE, 0
                )
                prefs.mutedByBlock = true
            } catch (_: SecurityException) { } // Do Not Disturb can refuse volume changes
        }
    }

    private fun releaseMediaPause() {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        if (prefs.mutedByBlock) {
            try {
                am.adjustStreamVolume(
                    android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_UNMUTE, 0
                )
            } catch (_: SecurityException) { }
            prefs.mutedByBlock = false
        }
        if (holdingFocus) {
            am.abandonAudioFocusRequest(focusRequest)
            holdingFocus = false
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Overlay height: from just below the status bar down to the top of Instagram's
     * bottom tab bar (so the tabs stay usable), or to the bottom of the screen when
     * Instagram hides its tab bar (fullscreen Reel viewer).
     */
    @Suppress("DEPRECATION")
    private fun computeOverlayHeight(tabBarTop: Int?): Int {
        val statusTop = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.windowInsets
                .getInsets(android.view.WindowInsets.Type.statusBars()).top
        } else {
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            if (id > 0) resources.getDimensionPixelSize(id) else 0
        }
        if (tabBarTop != null && tabBarTop > statusTop) return tabBarTop - statusTop

        // No tab bar on screen: cover everything down to the system nav bar.
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val insets = metrics.windowInsets.getInsets(android.view.WindowInsets.Type.systemBars())
            metrics.bounds.height() - insets.top - insets.bottom
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            val navId = resources.getIdentifier("navigation_bar_height", "dimen", "android")
            val navH  = if (navId > 0) resources.getDimensionPixelSize(navId) else 0
            dm.heightPixels - statusTop - navH
        }
    }

    private fun buildNotification(): Notification {
        val channelId = "rb_overlay"
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(channelId) == null) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Reels Blocker", NotificationManager.IMPORTANCE_MIN)
            )
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("Reels Blocker active")
            .setSmallIcon(R.drawable.ic_shield)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        hideOverlay()
        job.cancel()
    }

    companion object {
        /** True while the breathing pause or the reason form is on screen. */
        @Volatile var inUnlockFlow = false
            private set

        const val ACTION_SHOW           = "rb.SHOW"
        const val ACTION_HIDE           = "rb.HIDE"
        const val EXTRA_CONTEXT         = "context"
        const val EXTRA_MODE            = "mode"
        const val EXTRA_TAB_BAR_TOP     = "tab_bar_top"
        private const val NOTIFICATION_ID = 1001

        fun show(context: Context, blockContext: BlockContext, mode: BlockMode, tabBarTop: Int? = null) {
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = ACTION_SHOW
                putExtra(EXTRA_CONTEXT, blockContext.name)
                putExtra(EXTRA_MODE, mode.name)
                putExtra(EXTRA_TAB_BAR_TOP, tabBarTop ?: -1)
            })
        }

        fun hide(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).apply {
                action = ACTION_HIDE
            })
        }
    }
}
