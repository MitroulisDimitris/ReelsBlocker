package com.reelsblocker.app.ui.garden

import android.animation.ObjectAnimator
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.reelsblocker.app.R
import com.reelsblocker.app.garden.Secret

/**
 * "You found something": the only place progress shows. It counts what's been found
 * against what the garden has grown into so far, never the full list.
 */
class FoundSheet(context: Context, secret: Secret, foundCount: Int, unlockedCount: Int) : BottomSheetDialog(context) {
    init {
        val root = LayoutInflater.from(context).inflate(R.layout.sheet_found, null)
        setContentView(root)
        findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.setBackgroundColor(0)
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        behavior.skipCollapsed = true

        root.findViewById<SecretIconView>(R.id.icon).set(secret, found = true)
        root.findViewById<TextView>(R.id.tv_found_title).text = secret.title
        root.findViewById<TextView>(R.id.tv_found_line).text = secret.line
        root.findViewById<TextView>(R.id.tv_found_count).text = "$foundCount of $unlockedCount found"
        val left = unlockedCount - foundCount
        root.findViewById<TextView>(R.id.tv_found_left).text =
            if (left <= 0) "All found, for now" else "$left still hiding"
        root.findViewById<ProgressBar>(R.id.pb_found).apply {
            max = unlockedCount * 100
            progress = (foundCount - 1) * 100
            // The bar fills up to the new count, unless animations are off.
            ObjectAnimator.ofInt(this, "progress", foundCount * 100).apply {
                duration = 1200
                startDelay = 400
            }.start()
            contentDescription = "$foundCount of $unlockedCount found"
        }
        root.findViewById<View>(R.id.btn_found_ok).setOnClickListener { dismiss() }
    }
}
