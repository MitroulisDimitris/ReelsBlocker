package com.reelsblocker.app.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.reelsblocker.app.R

/**
 * Self-contained 6-second breathing animation view.
 *
 * Displays an expanding/contracting circle with "Breathe in…" / "Breathe out…"
 * text labels. After the sequence completes, calls the onComplete callback.
 *
 * Psychology basis: even a brief deliberate pause before accessing Reels produces
 * a ~33% reduction in use (Danish RCT, 2025). The breathing gives the reflex
 * something to do other than tap through.
 */
class BreathingOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private var onComplete: (() -> Unit)? = null

    private lateinit var circle: android.view.View
    private lateinit var halo: android.view.View
    private lateinit var tvLabel: TextView
    private lateinit var tvSkip: TextView

    init {
        LayoutInflater.from(context).inflate(R.layout.view_breathing, this, true)
        circle   = findViewById(R.id.breathing_circle)
        halo     = findViewById(R.id.breathing_halo)
        tvLabel  = findViewById(R.id.tv_breathing_label)
        tvSkip   = findViewById(R.id.tv_breathing_skip) // Cannot skip — just shows countdown
    }

    fun start(onComplete: () -> Unit) {
        this.onComplete = onComplete
        runBreathingSequence()
    }

    /**
     * One full breath cycle = 6 seconds:
     *   0–3s  Breathe in  (circle grows: scale 0.6 → 1.0)
     *   3–6s  Breathe out (circle shrinks: scale 1.0 → 0.6)
     *
     * After 6 seconds, callback fires.
     */
    private fun runBreathingSequence() {
        circle.scaleX = 0.6f
        circle.scaleY = 0.6f
        halo.scaleX = 0.55f
        halo.scaleY = 0.55f
        tvLabel.text = context.getString(R.string.breathe_in)

        val inhale = AnimatorSet().apply {
            playTogether(
                buildScaleAnimator(circle, from = 0.6f, to = 1.0f, durationMs = 3000L),
                buildScaleAnimator(halo, from = 0.55f, to = 1.0f, durationMs = 3000L)
            )
        }
        val exhale = AnimatorSet().apply {
            playTogether(
                buildScaleAnimator(circle, from = 1.0f, to = 0.6f, durationMs = 3000L),
                buildScaleAnimator(halo, from = 1.0f, to = 0.55f, durationMs = 3000L)
            )
        }

        inhale.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                tvLabel.text = context.getString(R.string.breathe_out)
            }
        })

        val counter = object : android.os.CountDownTimer(6000L, 1000L) {
            override fun onTick(remaining: Long) {
                tvSkip.text = "${(remaining / 1000) + 1}"
            }
            override fun onFinish() {
                tvSkip.text = ""
                onComplete?.invoke()
            }
        }

        AnimatorSet().apply {
            playSequentially(inhale, exhale)
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
        counter.start()
    }

    private fun buildScaleAnimator(
        target: android.view.View,
        from: Float,
        to: Float,
        durationMs: Long
    ): AnimatorSet {
        val sx = ObjectAnimator.ofFloat(target, "scaleX", from, to).apply { duration = durationMs }
        val sy = ObjectAnimator.ofFloat(target, "scaleY", from, to).apply { duration = durationMs }
        return AnimatorSet().apply { playTogether(sx, sy) }
    }
}
