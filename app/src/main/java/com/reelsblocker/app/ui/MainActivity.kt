package com.reelsblocker.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.reelsblocker.app.R
import com.reelsblocker.app.data.AppDatabase
import com.reelsblocker.app.data.AppPreferences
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
        refreshPermissionStatus()
        refreshStats()
    }

    private fun refreshPermissionStatus() {
        val accessibilityGranted = isAccessibilityEnabled()
        val overlayGranted = Settings.canDrawOverlays(this)

        binding.tvPermissionAccessibility.text =
            if (accessibilityGranted) "✓ Accessibility permission granted"
            else "✗ Accessibility permission needed"

        binding.tvPermissionOverlay.text =
            if (overlayGranted) "✓ Draw over apps permission granted"
            else "✗ Draw over apps permission needed"

        binding.btnGrantAccessibility.visibility =
            if (!accessibilityGranted) android.view.View.VISIBLE else android.view.View.GONE
        binding.btnGrantOverlay.visibility =
            if (!overlayGranted) android.view.View.VISIBLE else android.view.View.GONE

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
                    binding.tvAttemptsLabelToday.text = it.attemptsLabel
                    binding.tvDetailToday.text = it.detail
                }
            }
            launch {
                Stats.last7Days(db).collect {
                    binding.tvAttemptsWeek.text = it.attempts.toString()
                    binding.tvAttemptsLabelWeek.text = it.attemptsLabel
                    binding.tvDetailWeek.text = it.detail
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
