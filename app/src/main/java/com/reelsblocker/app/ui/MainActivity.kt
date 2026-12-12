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
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private lateinit var db: AppDatabase
    private var statsJob: kotlinx.coroutines.Job? = null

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
    }

    override fun onResume() {
        super.onResume()
        binding.imgScene.clipToOutline = true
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
