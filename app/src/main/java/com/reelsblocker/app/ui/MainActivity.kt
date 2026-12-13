package com.reelsblocker.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.reelsblocker.app.R
import com.reelsblocker.app.data.AppDatabase
import com.reelsblocker.app.data.AppPreferences
import com.reelsblocker.app.data.BlockMode
import com.reelsblocker.app.data.Stats
import com.reelsblocker.app.service.ReelsAccessibilityService
import com.reelsblocker.app.databinding.ActivityMainBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.reelsblocker.app.garden.Garden
import com.reelsblocker.app.garden.GardenEngine
import com.reelsblocker.app.garden.GardenRules
import com.reelsblocker.app.garden.GardenSync
import com.reelsblocker.app.ui.garden.GardenText
import com.reelsblocker.app.garden.PlantShapes
import com.reelsblocker.app.garden.SpeciesCatalog
import com.reelsblocker.app.garden.Stretch
import com.reelsblocker.app.ui.garden.GardenSceneView
import com.reelsblocker.app.ui.garden.SeedPickerSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private lateinit var db: AppDatabase
    private var statsJob: kotlinx.coroutines.Job? = null
    private var gardenJob: kotlinx.coroutines.Job? = null
    private var tickJob: kotlinx.coroutines.Job? = null
    private lateinit var engine: GardenEngine
    private var snapshot: GardenEngine.Snapshot? = null
    /** Page of the garden being looked at; null follows the newest clearing. */
    private var viewPage: Int? = null
    private var lastWaitingId: Long? = null
    /** Set after planting, until the screen is left, to show "Planted." */
    private var justPlanted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPreferences(this)
        db = AppDatabase.get(this)

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.btnStrugglingLog.setOnClickListener {
            startActivity(Intent(this, StrugglingLogActivity::class.java))
        }

        engine = Garden.engine(this)
        binding.btnSettingsIcon.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnAlbum.setOnClickListener {
            startActivity(Intent(this, AlbumActivity::class.java))
        }
        binding.btnPlantSeed.setOnClickListener { openSeedPicker() }
        binding.btnGiveUp.setOnClickListener { confirmGiveUp() }
        binding.scene.onSpotTapped = { spot -> plantAt(spot) }
        binding.btnPagePrev.setOnClickListener { showPage(binding.scene.page - 1) }
        binding.btnPageNext.setOnClickListener { showPage(binding.scene.page + 1) }
        pickerRequested = intent?.getBooleanExtra(EXTRA_OPEN_PICKER, false) == true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_PICKER, false)) {
            pickerRequested = true
            // Re-read first: a bloom may have arrived while the app was in the background.
            lifecycleScope.launch { refreshGarden() }
        }
    }

    /** The block screen and the widget can ask for the seed picker. */
    private var pickerRequested = false

    private fun openPickerIfRequested() {
        val snap = snapshot ?: return // asked again once the garden has loaded
        if (!pickerRequested) return
        pickerRequested = false
        // A bloom waiting to be planted comes first: the garden is already showing
        // its glowing spots, so a picker on top would only hide them.
        if (snap.growing == null && snap.waiting.isEmpty()) openSeedPicker()
    }

    override fun onStart() {
        super.onStart()
        // Keeps the widget and the bloom reminder in step whenever the app is opened.
        GardenSync.changed(this)
        // Re-read the garden whenever its tables change, and keep the growing card ticking.
        gardenJob = lifecycleScope.launch {
            Garden.dao(this@MainActivity).changes().collectLatest { refreshGarden() }
        }
        tickJob = lifecycleScope.launch {
            while (isActive) {
                delay(1_000)
                tickGrowing()
            }
        }
    }

    override fun onStop() {
        gardenJob?.cancel()
        tickJob?.cancel()
        justPlanted = false
        viewPage = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        binding.tvGreeting.text = greeting()
        refreshPermissionStatus()
        refreshStatus()
        refreshStats()
    }

    /** "Saturday evening" */
    private fun greeting(): String {
        val now = java.time.LocalDateTime.now()
        val day = now.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
        val part = when (now.hour) {
            in 5..11 -> "morning"
            in 12..16 -> "afternoon"
            in 17..21 -> "evening"
            else -> "night"
        }
        return "$day $part"
    }

    // ── Garden ───────────────────────────────────────────────────────────────────

    private suspend fun refreshGarden() {
        val snap = withContext(Dispatchers.IO) { engine.snapshot() }
        snapshot = snap
        renderGarden(snap)
        if (snap.waiting.isEmpty()) GardenSync.clearBloomNotification(this)
        openPickerIfRequested()
    }

    private fun renderGarden(snap: GardenEngine.Snapshot) {
        val season = snap.season
        val fmt = DateTimeFormatter.ofPattern("MMM d")
        binding.tvGardenTitle.text = "${season.kind.label} garden"
        val count = snap.plants.size
        binding.tvGardenSub.text =
            "${season.start.format(fmt)} – ${season.end.format(fmt)} · $count plant${if (count == 1) "" else "s"}"

        // The newest clearing is the last open one; all earlier ones are full.
        val newest = snap.openClearings - 1
        val newestPage = GardenSceneView.pageOf(newest * GardenRules.CLEARING_SIZE)
        val waiting = snap.waiting.firstOrNull()
        // A new bloom brings the view back to where it can be planted.
        if (waiting != null && waiting.id != lastWaitingId) viewPage = null
        lastWaitingId = waiting?.id
        val page = (viewPage ?: newestPage).coerceIn(0, newestPage)
        binding.scene.setGarden(snap.plants, snap.freeSpots, waiting?.speciesId, page)
        binding.btnPagePrev.visibility = if (page > 0) View.VISIBLE else View.GONE
        binding.btnPageNext.visibility = if (page < newestPage) View.VISIBLE else View.GONE

        // Waiting to be planted.
        binding.cardWaiting.visibility = if (waiting != null) View.VISIBLE else View.GONE
        if (waiting != null) {
            val name = nameOf(waiting.speciesId)
            binding.plantWaiting.set(waiting.speciesId,
                state = if (waiting.mended) PlantShapes.State.MENDED else PlantShapes.State.GROWING, soil = false)
            binding.tvWaitingTitle.text = if (waiting.mended) "Your $name recovered" else "Your $name bloomed"
            val more = snap.waiting.size - 1
            binding.tvWaitingDetail.text = "Tap a glowing spot to plant it" +
                if (more > 0) " · $more more waiting" else ""
        }

        // Just planted.
        val inNewest = snap.plants.count { it.spot / GardenRules.CLEARING_SIZE == newest }
        binding.cardPlanted.visibility = if (justPlanted && waiting == null) View.VISIBLE else View.GONE
        binding.tvPlantedDetail.text = when {
            inNewest == 0 -> "That filled the clearing. A new one just opened."
            else -> "${GardenRules.CLEARING_SIZE - inNewest} spots left in ${clearingName(newest).lowercase()}"
        }

        // Growing.
        renderGrowing(snap.growing?.stretch)

        // Clearing progress.
        binding.tvClearingTitle.text = "${clearingName(newest)} · $inNewest of ${GardenRules.CLEARING_SIZE}"
        binding.progressClearing.max = GardenRules.CLEARING_SIZE
        binding.progressClearing.progress = inNewest
        binding.tvClearingDetail.text = if (newest == 0) {
            "Fill it and the next clearing opens."
        } else {
            "${newest} clearing${if (newest == 1) "" else "s"} filled this season. Fill this one and another opens."
        }

        // Nursery.
        val wilted = snap.nursery
        binding.cardNursery.visibility = if (wilted.isEmpty()) View.GONE else View.VISIBLE
        wilted.firstOrNull()?.let { w ->
            binding.plantNursery.set(w.speciesId, growth = w.progressAt(w.endedAt ?: w.startedAt).coerceAtLeast(0.3f),
                state = PlantShapes.State.WILTED)
            binding.tvNurseryTitle.text = if (wilted.size == 1) {
                "Nursery · your ${nameOf(w.speciesId)} wilted"
            } else {
                "Nursery · ${wilted.size} wilted sprouts"
            }
        }

        binding.btnPlantSeed.visibility = if (snap.growing == null) View.VISIBLE else View.GONE
    }

    private fun renderGrowing(s: Stretch?) {
        binding.cardGrowing.visibility = if (s != null) View.VISIBLE else View.GONE
        if (s == null) return
        val now = System.currentTimeMillis()
        val p = s.progressAt(now)
        val name = nameOf(s.speciesId)
        binding.plantGrowing.set(s.speciesId, growth = p, soil = true)
        binding.tvGrowingTitle.text = "Your $name is growing"
        val at = Instant.ofEpochMilli(s.endsAt).atZone(ZoneId.systemDefault()).toLocalTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
        binding.tvGrowingDetail.text = "Blooms at $at · ${GardenText.left(s.endsAt - now)} left"
        binding.progressGrowing.progress = (p * 1000).toInt()
    }

    private fun tickGrowing() {
        val s = snapshot?.growing?.stretch ?: return
        if (System.currentTimeMillis() >= s.endsAt) {
            lifecycleScope.launch { refreshGarden() }
        } else {
            renderGrowing(s)
        }
    }

    private fun nameOf(id: String) = (SpeciesCatalog[id]?.name ?: id).lowercase()

    private fun clearingName(index: Int) = if (index % 2 == 0) "The meadow" else "The pond clearing"

    private fun showPage(page: Int) {
        val snap = snapshot ?: return
        viewPage = page
        renderGarden(snap)
    }

    private fun openSeedPicker() {
        val snap = snapshot ?: return
        SeedPickerSheet(this, engine, lifecycleScope, snap.season) {
            GardenSync.changed(this)
            askForNotifications()
            lifecycleScope.launch { refreshGarden() }
        }.show()
    }

    private fun plantAt(spot: Int) {
        val stretch = snapshot?.waiting?.firstOrNull() ?: return
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { engine.plant(stretch.id, spot) }
            if (result is GardenEngine.PlantResult.Planted) justPlanted = true
            GardenSync.changed(this@MainActivity)
            refreshGarden()
        }
    }

    private fun confirmGiveUp() {
        val s = snapshot?.growing?.stretch ?: return
        val name = nameOf(s.speciesId)
        MaterialAlertDialogBuilder(this)
            .setTitle("Stop growing your $name?")
            .setMessage("It will wilt. Your next finished stretch nurses it back.")
            .setNegativeButton("Keep growing", null)
            .setPositiveButton("Stop") { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { engine.giveUp() }
                    GardenSync.changed(this@MainActivity)
                    refreshGarden()
                }
            }
            .show()
    }

    /** Asked once, at the first stretch: the only thing we notify about is a bloom. */
    private fun askForNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val asked = getSharedPreferences("rb_settings", MODE_PRIVATE)
        if (asked.getBoolean(KEY_ASKED_NOTIFICATIONS, false)) return
        asked.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    companion object {
        const val EXTRA_OPEN_PICKER = "open_picker"
        private const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
    }

    // ── Status and stats ─────────────────────────────────────────────────────────

    private fun refreshStatus() {
        val ready = isAccessibilityEnabled() && Settings.canDrawOverlays(this)
        binding.tvStatusTitle.text = if (ready) "Watching over Reels" else "Not watching yet"
        binding.tvStatusDetail.text = when {
            !ready -> "Give the two permissions below to start"
            prefs.sessionActiveUntil > System.currentTimeMillis() -> {
                val min = ((prefs.sessionActiveUntil - System.currentTimeMillis()) / 60_000) + 1
                "Unlocked for about $min more min"
            }
            prefs.blockMode == BlockMode.INTENTION_UNLOCK -> "Reels are blocked · unlock with a reason"
            else -> "Reels are blocked · full block"
        }
    }

    private fun refreshPermissionStatus() {
        val accessibilityGranted = isAccessibilityEnabled()
        val overlayGranted = Settings.canDrawOverlays(this)

        binding.cardPermissions.visibility =
            if (accessibilityGranted && overlayGranted) View.GONE else View.VISIBLE

        binding.tvPermissionAccessibility.text =
            if (accessibilityGranted) "Accessibility · on" else "Accessibility · needed to notice Reels"
        binding.tvPermissionOverlay.text =
            if (overlayGranted) "Draw over apps · on" else "Draw over apps · needed to cover Reels"

        binding.btnGrantAccessibility.visibility = if (accessibilityGranted) View.GONE else View.VISIBLE
        binding.btnGrantOverlay.visibility = if (overlayGranted) View.GONE else View.VISIBLE

        binding.btnGrantAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.btnGrantOverlay.setOnClickListener {
            startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ))
        }
    }

    private fun refreshStats() {
        statsJob?.cancel()
        statsJob = lifecycleScope.launch {
            launch {
                Stats.today(db).collect {
                    binding.tvAttemptsToday.text = it.attempts.toString()
                    binding.tvAttemptsLabelToday.text = "${it.pausedLabel} today"
                    binding.tvChipSaved.text = it.savedChip
                    binding.tvHeadline.text =
                        if (it.attempts == 0) "Nice and calm today" else "Good pauses today"
                }
            }
            launch {
                Stats.last7Days(db).collect {
                    binding.tvAttemptsWeek.text = it.attempts.toString()
                    binding.tvAttemptsLabelWeek.text = "${it.pausedLabel} in 7 days"
                    binding.tvDetailWeek.text = it.unlockLine?.let { line -> "$line in 7 days" } ?: ""
                    binding.tvDetailWeek.visibility = if (it.unlockLine == null) View.GONE else View.VISIBLE
                }
            }
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        // The setting may hold the short (pkg/.Cls) or full (pkg/pkg.Cls) form; compare parsed names.
        val ours = android.content.ComponentName(this, ReelsAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { android.content.ComponentName.unflattenFromString(it) == ours }
    }
}
