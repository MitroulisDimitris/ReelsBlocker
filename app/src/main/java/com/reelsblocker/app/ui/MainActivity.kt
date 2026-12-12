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
import com.reelsblocker.app.databinding.ActivityMainBinding
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: AppPreferences
    private lateinit var db: AppDatabase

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
        lifecycleScope.launch {
            val todayStart = LocalDate.now()
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val weekStart = LocalDate.now().minusDays(6)
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

            val todayMs = db.blockEventDao().totalSavedMsSince(todayStart) ?: 0L
            val weekMs  = db.blockEventDao().totalSavedMsSince(weekStart)  ?: 0L

            binding.tvSavedToday.text = formatDuration(todayMs)
            binding.tvSavedWeek.text  = formatDuration(weekMs)
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val service = "$packageName/.service.ReelsAccessibilityService"
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(service)
    }

    private fun formatDuration(ms: Long): String {
        val totalMin = ms / 60_000
        return if (totalMin < 60) "${totalMin}m" else "${totalMin / 60}h ${totalMin % 60}m"
    }
}
