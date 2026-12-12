package com.reelsblocker.app.ui

import android.app.Activity
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.reelsblocker.app.R

/** Wires the shared header (view_header.xml): title plus a back button that closes the screen. */
fun Activity.setupHeader(title: String) {
    findViewById<TextView>(R.id.tv_header_title).text = title
    findViewById<android.view.View>(R.id.btn_back).setOnClickListener { finish() }
}

/**
 * Choice cards are written "Title\nExplanation": the first line is set bold in ink,
 * the rest stays muted.
 */
fun TextView.styleTitleAndDetail() {
    val raw = text.toString()
    val cut = raw.indexOf('\n').takeIf { it > 0 } ?: return
    val bold: Typeface = ResourcesCompat.getFont(context, R.font.rb_sans_bold) ?: return
    val s = SpannableString(raw)
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        s.setSpan(TypefaceSpan(bold), 0, cut, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    s.setSpan(
        ForegroundColorSpan(ContextCompat.getColor(context, R.color.rb_muted)),
        cut, raw.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
    )
    text = s
}
