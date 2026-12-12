package com.reelsblocker.app.ui

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.reelsblocker.app.R
import com.reelsblocker.app.data.AppDatabase
import com.reelsblocker.app.data.entities.StrugglingEntry
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

class StrugglingLogActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_struggling_log)
        supportActionBar?.apply {
            setDisplayHomeAsUpEnabled(true)
            title = "Struggling moments"
        }

        val rv = findViewById<RecyclerView>(R.id.rv_struggling)
        val tvEmpty = findViewById<TextView>(R.id.tv_empty)
        val adapter = StrugglingAdapter()
        rv.adapter = adapter
        rv.layoutManager = LinearLayoutManager(this)

        lifecycleScope.launch {
            AppDatabase.get(this@StrugglingLogActivity).strugglingDao().all()
                .collectLatest { entries ->
                    adapter.submitList(entries)
                    tvEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
                }
        }
    }

    override fun onSupportNavigateUp(): Boolean { finish(); return true }
}

class StrugglingAdapter :
    RecyclerView.Adapter<StrugglingAdapter.VH>() {

    private var items = listOf<StrugglingEntry>()
    private val fmt = SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault())

    fun submitList(list: List<StrugglingEntry>) {
        items = list
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val view = android.view.LayoutInflater.from(parent.context)
            .inflate(R.layout.item_struggling, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount() = items.size

    inner class VH(view: android.view.View) : RecyclerView.ViewHolder(view) {
        private val tvDate: TextView = view.findViewById(R.id.tv_date)
        private val tvNote: TextView = view.findViewById(R.id.tv_note)

        fun bind(entry: StrugglingEntry) {
            tvDate.text = fmt.format(Date(entry.timestamp))
            tvNote.visibility = if (entry.note.isBlank()) View.GONE else View.VISIBLE
            tvNote.text = entry.note
        }
    }
}
