package app.own.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator

/** Uses the same letter paths and timing as the first-run wordmark. */
internal class SessionStartView(context: Context, private val finished: () -> Unit) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.ink)
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        textSize = 54f * resources.displayMetrics.scaledDensity
    }
    private var elapsed = 0f
    private var cancelled = false
    private val motion = ValueAnimator.ofFloat(0f, WELCOME_MOTION_DURATION_MS.toFloat()).apply {
        duration = WELCOME_MOTION_DURATION_MS
        interpolator = LinearInterpolator()
        addUpdateListener { elapsed = it.animatedValue as Float; invalidate() }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) { cancelled = true }
            override fun onAnimationEnd(animation: Animator) { if (!cancelled) finished() }
        })
    }

    init {
        setBackgroundColor(context.getColor(R.color.background))
        contentDescription = context.getString(R.string.starting_session)
        isClickable = true
        isFocusable = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postOnAnimation { if (isAttachedToWindow) motion.start() }
    }

    override fun onDetachedFromWindow() {
        motion.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val frame = welcomeWordmarkAt(elapsed)
        val baseline = height / 2f - (ink.ascent() + ink.descent()) / 2f
        for (glyph in WelcomeGlyph.entries) {
            val x = width / 2f + frame.horizontalSlot(glyph) * ink.textSize * 1.07f
            val y = baseline + frame.verticalArc(glyph) * ink.textSize * 0.87f
            canvas.drawText(glyph.label, x, y, ink)
        }
    }
}
