package com.reelsblocker.app.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.Garden
import com.reelsblocker.app.garden.GardenEngine
import com.reelsblocker.app.garden.PlantShapes
import com.reelsblocker.app.garden.SpeciesCatalog
import com.reelsblocker.app.ui.garden.PlantView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Your seasons": every season's garden, newest first. */
class AlbumActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_album)
        setupHeader("Your seasons")
        val engine = Garden.engine(this)
        lifecycleScope.launch {
            val seasons = withContext(Dispatchers.IO) { engine.album() }
            val list = findViewById<LinearLayout>(R.id.list_seasons)
            seasons.forEach { list.addView(card(list, it)) }
        }
    }

    private fun card(parent: LinearLayout, s: GardenEngine.SeasonSummary): View {
        val v = LayoutInflater.from(this).inflate(R.layout.item_season, parent, false)
        if (s.isCurrent) v.setBackgroundResource(R.drawable.bg_card_sage)
        v.findViewById<TextView>(R.id.tv_season_title).text = s.season.label
        v.findViewById<TextView>(R.id.tv_season_tag).apply {
            text = if (s.isCurrent) "Growing now" else "Finished"
            setTextColor(if (s.isCurrent) 0xFF3E5A45.toInt() else ContextCompat.getColor(context, R.color.rb_muted))
        }

        // Up to five plants: the user's newest first, then the wild ones.
        val shown = (s.plants.filter { !it.wild }.sortedByDescending { it.plantedAt } +
            s.plants.filter { it.wild }).take(5)
        val strip = v.findViewById<LinearLayout>(R.id.strip)
        val d = resources.displayMetrics.density
        for (p in shown) {
            val pv = PlantView(this).apply {
                set(p.speciesId, state = if (p.mended) PlantShapes.State.MENDED else PlantShapes.State.GROWING)
            }
            strip.addView(pv, LinearLayout.LayoutParams(0, (67 * d).toInt(), 1f))
        }
        strip.contentDescription = if (shown.isEmpty()) "No plants yet" else
            shown.joinToString(prefix = "Plants: ") { SpeciesCatalog[it.speciesId]?.name ?: it.speciesId }

        val parts = mutableListOf<String>()
        parts += "${s.plants.size} plant${if (s.plants.size == 1) "" else "s"}"
        if (s.clearings > 1) parts += "${s.clearings} clearings"
        if (s.longestMin > 0) {
            parts += "longest stretch " + if (s.longestMin < 60) "${s.longestMin} min" else "${s.longestMin / 60} h"
        }
        if (s.rarePlants > 0) parts += "${s.rarePlants} rare"
        v.findViewById<TextView>(R.id.tv_season_stats).text = parts.joinToString(" · ")
        return v
    }
}
