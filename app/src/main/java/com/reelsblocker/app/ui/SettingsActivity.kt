package com.reelsblocker.app.ui

import android.app.TimePickerDialog
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.reelsblocker.app.data.AppPreferences
import com.reelsblocker.app.data.BlockMode
import com.reelsblocker.app.data.PendingChange
import com.reelsblocker.app.data.PendingScheduleChange
import com.reelsblocker.app.databinding.ActivitySettingsBinding
import com.reelsblocker.app.engine.ScheduleMode
import com.reelsblocker.app.service.PendingChangesWorker
import java.time.LocalTime

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPreferences
    private var pendingCountdownTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupHeader("Settings")
        listOf(binding.rbIntentionUnlock, binding.rbFullBlock, binding.rbSession, binding.rbWindow)
            .forEach { it.styleTitleAndDetail() }

        prefs = AppPreferences(this)
        buildAllowanceChoices()
        renderCurrentSettings()
        renderPendingChanges()
        setupListeners()
    }

    private fun renderCurrentSettings() {
        // Block mode
        when (prefs.blockMode) {
            BlockMode.FULL_BLOCK       -> binding.rgBlockMode.check(binding.rbFullBlock.id)
            BlockMode.INTENTION_UNLOCK -> binding.rgBlockMode.check(binding.rbIntentionUnlock.id)
        }

        // Schedule mode
        when (prefs.scheduleMode) {
            ScheduleMode.SESSION -> {
                binding.rgScheduleMode.check(binding.rbSession.id)
                binding.layoutSessionDuration.visibility = View.VISIBLE
                binding.layoutWindowPicker.visibility    = View.GONE
            }
            ScheduleMode.WINDOW -> {
                binding.rgScheduleMode.check(binding.rbWindow.id)
                binding.layoutSessionDuration.visibility = View.GONE
                binding.layoutWindowPicker.visibility    = View.VISIBLE
            }
        }


        val start = prefs.windowStart
        val end   = prefs.windowEnd
        binding.tvWindowStart.text = "%02d:%02d".format(start.hour, start.minute)
        binding.tvWindowEnd.text   = "%02d:%02d".format(end.hour, end.minute)

        binding.switchGrayscale.isChecked = prefs.grayscaleEnabled && com.reelsblocker.app.service.Grayscale.canWrite(this)

        syncingAllowance = true
        allowanceIds.entries.firstOrNull { it.value == prefs.allowance.minutes() }?.let { binding.rgAllowance.check(it.key) }
        syncingAllowance = false
    }

    private val allowanceIds = mutableMapOf<Int, Int>()
    private var syncingAllowance = false

    private fun buildAllowanceChoices() {
        val d = resources.displayMetrics.density
        val choices = com.reelsblocker.app.engine.Allowance.CHOICES
        choices.forEachIndexed { i, m ->
            val rb = android.widget.RadioButton(this, null, 0, com.reelsblocker.app.R.style.Rb_Choice).apply {
                id = View.generateViewId()
                text = if (m == 0) "Off" else "$m min"
                isClickable = true
                isFocusable = true
            }
            allowanceIds[rb.id] = m
            binding.rgAllowance.addView(rb, android.widget.RadioGroup.LayoutParams(0, (48 * d).toInt(), 1f)
                .apply { if (i < choices.size - 1) marginEnd = (8 * d).toInt() })
        }
        binding.rgAllowance.setOnCheckedChangeListener { _, id ->
            if (syncingAllowance) return@setOnCheckedChangeListener
            val m = allowanceIds[id] ?: return@setOnCheckedChangeListener
            when (prefs.allowance.change(m)) {
                com.reelsblocker.app.engine.Allowance.Change.Applied ->
                    binding.tvAllowanceNote.text = if (m == 0) "Saved. No free Reels time each day." else "Saved. $m min a day, from now."
                is com.reelsblocker.app.engine.Allowance.Change.Staged -> {
                    showStagedToast("$m min a day will apply in 24 hours.")
                    // The live value stays selected until then.
                    renderCurrentSettings()
                }
            }
            renderPendingChanges()
        }
    }

    private fun renderPendingChanges() {
        val pending = listOfNotNull(
            prefs.pendingScheduleChange?.let {
                val remaining = (it.scheduledAt + PendingChange.DELAY_MS) - System.currentTimeMillis()
                val what = when (it.mode) {
                    ScheduleMode.SESSION -> "No free time"
                    ScheduleMode.WINDOW -> "Daily window %02d:%02d–%02d:%02d".format(
                        it.windowStartH, it.windowStartM, it.windowEndH, it.windowEndM)
                }
                what to remaining
            },
            prefs.allowance.pending?.let {
                "Daily allowance $it min" to (prefs.allowance.pendingAppliesAt - System.currentTimeMillis())
            }
        )

        if (pending.isEmpty()) {
            binding.layoutPending.visibility = View.GONE
            return
        }

        binding.layoutPending.visibility = View.VISIBLE
        val label = pending.joinToString("\n") { (desc, ms) ->
            val hours = ms / 3_600_000
            val mins  = (ms % 3_600_000) / 60_000
            "$desc · applies in ${hours}h ${mins}m"
        }
        binding.tvPendingChanges.text = label

        binding.btnCancelPending.setOnClickListener {
            prefs.pendingScheduleChange = null
            prefs.allowance.cancelPending()
            PendingChangesWorker.cancel(this)
            renderPendingChanges()
            renderCurrentSettings()
        }
    }

    private fun setupListeners() {
        binding.rgBlockMode.setOnCheckedChangeListener { _, _ -> applyBlockMode() }
        binding.btnSaveSchedule.setOnClickListener  { stageScheduleChange() }

        binding.rgScheduleMode.setOnCheckedChangeListener { _, id ->
            binding.layoutSessionDuration.visibility =
                if (id == binding.rbSession.id) View.VISIBLE else View.GONE
            binding.layoutWindowPicker.visibility =
                if (id == binding.rbWindow.id) View.VISIBLE else View.GONE
        }

        binding.tvWindowStart.setOnClickListener {
            val t = prefs.windowStart
            TimePickerDialog(this, { _, h, m ->
                binding.tvWindowStart.text = "%02d:%02d".format(h, m)
            }, t.hour, t.minute, true).show()
        }

        binding.tvWindowEnd.setOnClickListener {
            val t = prefs.windowEnd
            TimePickerDialog(this, { _, h, m ->
                binding.tvWindowEnd.text = "%02d:%02d".format(h, m)
            }, t.hour, t.minute, true).show()
        }

        binding.switchGrayscale.setOnCheckedChangeListener { sw, checked ->
            if (checked && !com.reelsblocker.app.service.Grayscale.canWrite(this)) {
                // Android only lets a computer grant this; explain instead of pretending it works.
                sw.isChecked = false
                showGrayscaleSetup()
                return@setOnCheckedChangeListener
            }
            prefs.grayscaleEnabled = checked
            if (!checked) com.reelsblocker.app.service.Grayscale.restore(this)
        }
    }

    private fun showGrayscaleSetup() {
        val cmd = com.reelsblocker.app.service.Grayscale.GRANT_COMMAND
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("Grayscale needs one setup step")
            .setMessage(
                "Android only lets an app change screen colours after a one-time permission " +
                    "from a computer. Connect the phone with USB debugging on, then run:\n\n$cmd\n\n" +
                    "Then turn Grayscale on here. Instagram goes grey while it's open, and your " +
                    "own colour settings come back when you leave it."
            )
            .setPositiveButton("Copy command") { _, _ ->
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Grant command", cmd))
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    /**
     * Block mode applies immediately, in both directions: the garden needs "unlock with
     * a reason", and switching to full block only makes things stricter.
     */
    private fun applyBlockMode() {
        val newMode = when (binding.rgBlockMode.checkedRadioButtonId) {
            binding.rbFullBlock.id       -> BlockMode.FULL_BLOCK
            binding.rbIntentionUnlock.id -> BlockMode.INTENTION_UNLOCK
            else                          -> return
        }
        prefs.pendingBlockMode = null
        if (newMode == prefs.blockMode) return
        prefs.blockMode = newMode
        binding.tvBlockModeNote.text = when (newMode) {
            BlockMode.INTENTION_UNLOCK -> "Saved. The block screen now offers an unlock with a reason."
            BlockMode.FULL_BLOCK -> "Saved. After today’s allowance, Reels stay closed."
        }
    }

    /** Stages a schedule change — takes effect in 24h. */
    private fun stageScheduleChange() {
        val schedMode = when (binding.rgScheduleMode.checkedRadioButtonId) {
            binding.rbSession.id -> ScheduleMode.SESSION
            binding.rbWindow.id  -> ScheduleMode.WINDOW
            else                  -> return
        }

        val startParts = binding.tvWindowStart.text.split(":").map { it.toInt() }
        val endParts   = binding.tvWindowEnd.text.split(":").map { it.toInt() }

        prefs.pendingScheduleChange = PendingScheduleChange(
            mode = schedMode,
            sessionDuration = prefs.sessionDurationMinutes,
            windowStartH = startParts[0], windowStartM = startParts[1],
            windowEndH = endParts[0],     windowEndM = endParts[1],
            scheduledAt = System.currentTimeMillis()
        )
        PendingChangesWorker.schedule(this)
        renderPendingChanges()
        showStagedToast("Schedule change will apply in 24 hours.")
    }

    private fun showStagedToast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        pendingCountdownTimer?.cancel()
    }
}
