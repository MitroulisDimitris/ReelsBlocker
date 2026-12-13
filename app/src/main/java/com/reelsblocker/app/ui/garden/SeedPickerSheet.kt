package com.reelsblocker.app.ui.garden

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleCoroutineScope
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.GardenEngine
import com.reelsblocker.app.garden.Season
import com.reelsblocker.app.garden.Species
import com.reelsblocker.app.garden.SpeciesCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * "Plant a seed": the seeds come grouped by how long they take, shortest first, and
 * get bigger with each group. Picking one picks its time; there's no separate duration.
 */
class SeedPickerSheet(
    context: Context,
    private val engine: GardenEngine,
    private val scope: LifecycleCoroutineScope,
    season: Season,
    private val onStarted: () -> Unit
) : BottomSheetDialog(context) {

    private val seeds: List<Species> = SpeciesCatalog.forSeason(season)
    private var seed: Species = seeds.firstOrNull { it.id == "tulip" } ?: seeds.first()
    private val seedViews = mutableMapOf<String, View>()
    private val root = LayoutInflater.from(context).inflate(R.layout.sheet_seed_picker, null)
    private val plantButton: TextView = root.findViewById(R.id.btn_plant)
    private val error: TextView = root.findViewById(R.id.tv_picker_error)

    init {
        setContentView(root)
        // Our sheet draws its own rounded background.
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true

        buildSeeds()
        root.findViewById<View>(R.id.btn_not_now).setOnClickListener { dismiss() }
        plantButton.setOnClickListener { start() }
        render()
    }

    private fun buildSeeds() {
        val grid = root.findViewById<LinearLayout>(R.id.grid_seeds)
        val inflater = LayoutInflater.from(context)
        val dp = context.resources.displayMetrics.density
        val gap = (8 * dp).toInt()
        val tiers = seeds.groupBy { it.minutes }.toSortedMap()
        tiers.entries.forEachIndexed { t, (minutes, tierSeeds) ->
            val title = TextView(context, null, 0, R.style.Rb_Label).apply {
                text = tierTitle(minutes)
                setPadding((4 * dp).toInt(), 0, 0, 0)
                androidx.core.view.ViewCompat.setAccessibilityHeading(this, true)
            }
            grid.addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (if (t == 0) 8 else 14) * gap / 8 })
            // Longer promises, bigger plants.
            val plantW = (40 + 6 * t) * dp
            tierSeeds.chunked(4).forEach { rowSeeds ->
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
                for (i in 0 until 4) {
                    val sp = rowSeeds.getOrNull(i)
                    val cell = inflater.inflate(R.layout.item_seed, row, false)
                    (cell.layoutParams as LinearLayout.LayoutParams).marginEnd = if (i < 3) gap else 0
                    row.addView(cell)
                    // Every cell in the row, even an empty one, takes the tier's plant size.
                    val pv = cell.findViewById<PlantView>(R.id.plant)
                    pv.layoutParams = pv.layoutParams.apply { width = plantW.toInt(); height = (plantW * 4 / 3).toInt() }
                    if (sp == null) {
                        cell.visibility = View.INVISIBLE
                        continue
                    }
                    pv.set(sp.id, soil = false)
                    cell.findViewById<TextView>(R.id.tv_name).text = sp.name.removeSuffix(" tree")
                    cell.findViewById<TextView>(R.id.tv_tag).apply {
                        when {
                            sp.rare -> { text = "Rare"; setTextColor(0xFF8A5A2B.toInt()) }
                            sp.season != null -> {
                                text = sp.season.name.lowercase().replaceFirstChar { it.uppercase() }
                                setTextColor(0xFF3F6F86.toInt())
                            }
                            else -> text = ""
                        }
                    }
                    cell.contentDescription = "${sp.name}, ${label(sp.minutes)}"
                    cell.setOnClickListener { pickSeed(sp) }
                    seedViews[sp.id] = cell
                }
            }
        }
    }

    private fun tierTitle(m: Int) = when (m) {
        30 -> "30 min · a short pause"
        60 -> "1 hour"
        120 -> "2 hours"
        else -> "${label(m)} · trees, the rare ones"
    }

    private fun pickSeed(sp: Species) {
        seed = sp
        render()
    }

    private fun render() {
        error.visibility = View.GONE
        seedViews.forEach { (id, v) -> v.isSelected = id == seed.id }
        val minutes = seed.minutes
        val end = Instant.ofEpochMilli(System.currentTimeMillis() + minutes * engine.minuteMs)
            .atZone(ZoneId.systemDefault()).toLocalTime()
        val name = seed.name.lowercase()
        plantButton.text = "Plant $name · blooms at ${end.format(DateTimeFormatter.ofPattern("HH:mm"))}"
        plantButton.contentDescription = "Plant $name for ${label(minutes)}"
    }

    private fun label(m: Int) = if (m < 60) "$m minutes" else if (m == 60) "1 hour" else "${m / 60} hours"

    private fun start() {
        val sp = seed
        val m = sp.minutes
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
            val result = withContext(Dispatchers.IO) { engine.startStretch(sp.id) }
            plantButton.isEnabled = true
            when (result) {
                is GardenEngine.StartResult.Started, is GardenEngine.StartResult.AlreadyGrowing -> {
                    dismiss()
                    onStarted()
                }
                GardenEngine.StartResult.NotAvailable -> showError("${sp.name} doesn't grow in this season.")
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
