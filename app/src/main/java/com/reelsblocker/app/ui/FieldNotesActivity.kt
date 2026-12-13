package com.reelsblocker.app.ui

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.Garden
import com.reelsblocker.app.garden.SecretRules
import com.reelsblocker.app.garden.SecretStore
import com.reelsblocker.app.ui.garden.SecretIconView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Field notes: what the user has noticed in the garden. Only what the garden has grown
 * into so far is listed: found ones with their date, the rest as a silhouette and a hint.
 * There's no total: a dashed card says more will come.
 */
class FieldNotesActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_field_notes)
        setupHeader("Field notes")
        val store = SecretStore(this)
        lifecycleScope.launch {
            val facts = withContext(Dispatchers.IO) { Garden.engine(this@FieldNotesActivity).facts() }
            val unlocked = SecretRules.unlocked(facts)
            val found = store.found()
            // Found first, in the order they were found; then the ones still hiding.
            val entries = found.keys.filter { it in unlocked } + unlocked.filter { it !in found }
            build(entries.map { it to found[it] }, more = unlocked.size < com.reelsblocker.app.garden.Secret.values().size)
        }
    }

    private fun build(entries: List<Pair<com.reelsblocker.app.garden.Secret, Long?>>, more: Boolean) {
        val grid = findViewById<LinearLayout>(R.id.grid_notes)
        val d = resources.displayMetrics.density
        val gap = (10 * d).toInt()
        val fmt = DateTimeFormatter.ofPattern("MMM d")
        val cells: List<View> = entries.map { (s, at) -> cell(s, at?.let {
            "Found " + Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().format(fmt)
        }) } + if (more) listOf(moreCell()) else emptyList()
        cells.chunked(3).forEach { row ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = gap })
            for (i in 0 until 3) {
                val v = row.getOrNull(i) ?: View(this).apply { visibility = View.INVISIBLE }
                line.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i < 2) marginEnd = gap })
            }
        }
    }

    private fun cell(s: com.reelsblocker.app.garden.Secret, foundLine: String?): View {
        val d = resources.displayMetrics.density
        val found = foundLine != null
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(if (found) R.drawable.bg_card_found else R.drawable.bg_card_hidden)
            val p = (12 * d).toInt()
            setPadding(p, p, p, p)
            minimumHeight = (128 * d).toInt()
            addView(SecretIconView(context).apply { set(s, found) }, LinearLayout.LayoutParams((34 * d).toInt(), (34 * d).toInt()))
            addView(TextView(context, null, 0, R.style.Rb_Label).apply {
                text = if (found) s.title else "? ? ?"
                textSize = 13f
                if (!found) setTextColor(0xFF8A7F74.toInt())
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (6 * d).toInt() })
            addView(TextView(context, null, 0, R.style.Rb_Small).apply {
                text = foundLine ?: s.hint
                textSize = 12f
                if (found) setTextColor(ContextCompat.getColor(context, R.color.rb_sage_ink))
                else setTypeface(typeface, android.graphics.Typeface.ITALIC)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (2 * d).toInt() })
            contentDescription = if (found) "${s.title}. $foundLine" else "Not found yet. Hint: ${s.hint}"
        }
    }

    private fun moreCell(): View {
        val d = resources.displayMetrics.density
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card_dashed)
            val p = (12 * d).toInt()
            setPadding(p, p, p, p)
            minimumHeight = (128 * d).toInt()
            addView(android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_field_notes)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams((30 * d).toInt(), (30 * d).toInt()))
            addView(TextView(context, null, 0, R.style.Rb_Small).apply {
                text = "More will appear as your garden grows."
                textSize = 12f
                gravity = Gravity.START
                setTypeface(typeface, android.graphics.Typeface.ITALIC)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = (6 * d).toInt() })
        }
    }
}
