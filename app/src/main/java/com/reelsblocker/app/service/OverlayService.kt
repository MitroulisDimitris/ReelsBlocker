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
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * Foreground service that owns the block overlay window.
 *
 * Flow (INTENTION_UNLOCK mode):
 *   OverlayService.show() → stats screen (Step 0)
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

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = AppPreferences(this)
        db = AppDatabase.get(this)
        startForeground(NOTIFICATION_ID, buildNotification())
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
            ACTION_SESSION_EXPIRED -> hideOverlay()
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
        val view = object : android.widget.FrameLayout(this) {
            override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
                if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
                    if (event.action == android.view.KeyEvent.ACTION_UP) backToStats(this)
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        LayoutInflater.from(this).inflate(R.layout.overlay_block, view, true)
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
            launch { Stats.today(db).collect { bindPeriod(view, it, today = true) } }
            launch { Stats.last7Days(db).collect { bindPeriod(view, it, today = false) } }
        }
        scope.launch {
            // "I'm struggling" tap — logs entry silently
            view.findViewById<android.view.View>(R.id.btn_struggling)
                .setOnClickListener {
                    scope.launch(Dispatchers.IO) {
                        db.strugglingDao().insert(StrugglingEntry())
                    }
                }

            if (mode == BlockMode.INTENTION_UNLOCK) {
                view.findViewById<android.view.View>(R.id.btn_unlock)
                    ?.setOnClickListener { startBreathingFlow(view) }
            } else {
                view.findViewById<android.view.View>(R.id.btn_unlock)?.visibility =
                    android.view.View.GONE
            }
        }
    }

    private fun bindPeriod(view: android.view.View, stats: PeriodStats, today: Boolean) {
        val (num, label, detail) = if (today)
            Triple(R.id.tv_attempts_today, R.id.tv_attempts_label_today, R.id.tv_detail_today)
        else
            Triple(R.id.tv_attempts_week, R.id.tv_attempts_label_week, R.id.tv_detail_week)
        view.findViewById<TextView>(num).text = stats.attempts.toString()
        view.findViewById<TextView>(label).text = stats.attemptsLabel
        view.findViewById<TextView>(detail).text = stats.detail
    }

    /** Step 1 — 6-second breathing animation, then shows intention form. */
    private fun startBreathingFlow(parent: android.view.View) {
        val container = parent.findViewById<android.view.ViewGroup>(R.id.container_breathing)
        container.visibility = android.view.View.VISIBLE
        parent.findViewById<android.view.View>(R.id.layout_stats).visibility =
            android.view.View.GONE

        val breathingView = BreathingOverlayView(this)
        container.addView(breathingView)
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
        val rgDuration  = parent.findViewById<android.widget.RadioGroup>(R.id.rg_duration)
        val btnSubmit   = parent.findViewById<android.widget.Button>(R.id.btn_submit_intention)
        val tvError     = parent.findViewById<TextView>(R.id.tv_intention_error)

        btnSubmit.setOnClickListener {
            val text = etIntention.text.toString().trim()
            val minutes = when (rgDuration.checkedRadioButtonId) {
                R.id.rb_5  -> 5
                R.id.rb_10 -> 10
                R.id.rb_15 -> 15
                else       -> 0
            }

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
        if (text.length < 20) return "Please be a bit more specific (at least 20 characters)."
        if (minutes == 0) return "Please select how long you plan to spend."
        val recent = db.intentionDao().lastNTexts(3)
        if (recent.any { it.equals(text, ignoreCase = true) }) {
            return "You used the same intention recently. Please write something more specific."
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

        // Start countdown timer notification
        startService(Intent(this, TimerService::class.java).apply {
            putExtra(TimerService.EXTRA_UNTIL, until)
        })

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
        statsJob?.cancel()
        statsJob = null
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

    private fun pauseBackgroundMedia() {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        holdingFocus = am.requestAudioFocus(focusRequest) ==
            android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun releaseMediaPause() {
        if (!holdingFocus) return
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        am.abandonAudioFocusRequest(focusRequest)
        holdingFocus = false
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
        const val ACTION_SHOW           = "rb.SHOW"
        const val ACTION_HIDE           = "rb.HIDE"
        const val ACTION_SESSION_EXPIRED = "rb.SESSION_EXPIRED"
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
