package com.reelsblocker.app.ui.garden

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleCoroutineScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.GardenEngine
import com.reelsblocker.app.garden.GardenRules
import com.reelsblocker.app.garden.Season
import com.reelsblocker.app.garden.Species
import com.reelsblocker.app.garden.SpeciesCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** "Plant a seed": pick a plant and how long to protect it, then start the stretch. */
class SeedPickerSheet(
    context: Context,
    private val engine: GardenEngine,
    private val scope: LifecycleCoroutineScope,
    season: Season,
    private val onStarted: () -> Unit
) : BottomSheetDialog(context) {

    private val seeds: List<Species> = SpeciesCatalog.forSeason(season)
    private var seed: Species = seeds.first { it.id == "lavender" }
    private var minutes = 60
    private val seedViews = mutableMapOf<String, View>()
    private val minuteIds = mutableMapOf<Int, Int>()
    private val root = LayoutInflater.from(context).inflate(R.layout.sheet_seed_picker, null)
    private val plantButton: TextView = root.findViewById(R.id.btn_plant)
    private val error: TextView = root.findViewById(R.id.tv_picker_error)
    private val group: RadioGroup = root.findViewById(R.id.rg_minutes)
    private var syncing = false

    init {
        setContentView(root)
        // Our sheet draws its own rounded background.
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true

        buildSeeds()
        buildMinutes()
        root.findViewById<View>(R.id.btn_not_now).setOnClickListener { dismiss() }
        plantButton.setOnClickListener { start() }
        render()
    }

    private fun buildSeeds() {
        val grid = root.findViewById<LinearLayout>(R.id.grid_seeds)
        val inflater = LayoutInflater.from(context)
        val gap = (8 * context.resources.displayMetrics.density).toInt()
        seeds.chunked(4).forEachIndexed { r, rowSeeds ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { if (r > 0) topMargin = gap })
            for (i in 0 until 4) {
                val sp = rowSeeds.getOrNull(i)
                val cell = inflater.inflate(R.layout.item_seed, row, false)
                (cell.layoutParams as LinearLayout.LayoutParams).marginEnd = if (i < 3) gap else 0
                row.addView(cell)
                if (sp == null) {
                    cell.visibility = View.INVISIBLE
                    continue
                }
                cell.findViewById<PlantView>(R.id.plant).set(sp.id, soil = false)
                cell.findViewById<TextView>(R.id.tv_name).text = sp.name.removeSuffix(" tree")
                cell.findViewById<TextView>(R.id.tv_tag).apply {
                    when {
                        sp.rare -> { text = "Rare · 4 h"; setTextColor(0xFF8A5A2B.toInt()) }
                        sp.season != null -> {
                            text = sp.season.name.lowercase().replaceFirstChar { it.uppercase() }
                            setTextColor(0xFF3F6F86.toInt())
                        }
                        else -> text = ""
                    }
                }
                cell.setOnClickListener { pickSeed(sp) }
                seedViews[sp.id] = cell
            }
        }
    }

    private fun buildMinutes() {
        val gap = (8 * context.resources.displayMetrics.density).toInt()
        GardenRules.DURATIONS.forEachIndexed { i, m ->
            val rb = RadioButton(context, null, 0, R.style.Rb_Choice).apply {
                id = View.generateViewId()
                text = if (m < 60) "$m min" else "${m / 60} h"
                // Built without the default radio style, so it must be made tappable here.
                isClickable = true
                isFocusable = true
            }
            minuteIds[rb.id] = m
            group.addView(rb, RadioGroup.LayoutParams(0, (48 * context.resources.displayMetrics.density).toInt(), 1f)
                .apply { if (i < GardenRules.DURATIONS.size - 1) marginEnd = gap })
        }
        group.setOnCheckedChangeListener { _, id ->
            if (syncing) return@setOnCheckedChangeListener
            val m = minuteIds[id] ?: return@setOnCheckedChangeListener
            minutes = m
            // A rare seed needs the longest stretch; choosing less falls back to an everyday one.
            if (seed.rare && m < GardenRules.RARE_MIN_MINUTES) seed = seeds.first { it.id == "lavender" }
            render()
        }
    }

    private fun pickSeed(sp: Species) {
        seed = sp
        if (sp.rare) minutes = GardenRules.RARE_MIN_MINUTES
        render()
    }

    private fun render() {
        error.visibility = View.GONE
        seedViews.forEach { (id, v) -> v.isSelected = id == seed.id }
        syncing = true
        minuteIds.entries.firstOrNull { it.value == minutes }?.let { group.check(it.key) }
        syncing = false
        val end = Instant.ofEpochMilli(System.currentTimeMillis() + minutes * engine.minuteMs)
            .atZone(ZoneId.systemDefault()).toLocalTime()
        val name = seed.name.lowercase()
        plantButton.text = "Plant $name · blooms at ${end.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        plantButton.contentDescription = "Plant $name for ${label(minutes)}"
    }

    private fun label(m: Int) = if (m < 60) "$m minutes" else if (m == 60) "1 hour" else "${m / 60} hours"

    private fun start() {
        val sp = seed
        val m = minutes
        // A stretch must not grow while Reels are open, or it would reward watching.
        val now = System.currentTimeMillis()
        val schedule = com.reelsblocker.app.engine.ScheduleEngine(context)
        if (schedule.reelsOpenDuring(now, now + m * engine.minuteMs)) {
            val prefs = com.reelsblocker.app.data.AppPreferences(context)
            showError(
                if (prefs.sessionActiveUntil > now) {
                    "Reels are unlocked until ${GardenText.hhmm(prefs.sessionActiveUntil)}. Plant once that time is up."
                } else {
                    "Your Reels window opens during this stretch. Pick a shorter one, or plant after it."
                }
            )
            return
        }
        plantButton.isEnabled = false
        scope.launch {
            val result = withContext(Dispatchers.IO) { engine.startStretch(sp.id, m) }
            plantButton.isEnabled = true
            when (result) {
                is GardenEngine.StartResult.Started, is GardenEngine.StartResult.AlreadyGrowing -> {
                    dismiss()
                    onStarted()
                }
                GardenEngine.StartResult.NotAvailable -> showError("${sp.name} can't grow from a stretch this short.")
                else -> showError("That didn't work. Try another seed.")
            }
        }
    }

    private fun showError(msg: String) {
        error.text = msg
        error.visibility = View.VISIBLE
        error.setTextColor(ContextCompat.getColor(context, R.color.rb_error))
    }
}
