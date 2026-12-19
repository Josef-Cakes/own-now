package app.own.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.roundToInt

internal class DawnHeroView(context: Context, playMotion: Boolean) : View(context) {
    private val artwork = BitmapFactory.decodeResource(resources, R.drawable.own_dawn_landscape)
    private val artworkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val bounds = RectF()
    private val roundedBounds = Path()
    private val radius = 27f * resources.displayMetrics.density
    private val background = context.getColor(R.color.welcome_sky)
    private val ink = context.getColor(R.color.ink)
    private val wordmark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
    private val maxLetterSize = 78f * resources.displayMetrics.density

    private val motionEnabled = ValueAnimator.areAnimatorsEnabled() &&
        context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled != true
    private var elapsedMillis = if (motionEnabled && !playMotion) WELCOME_MOTION_DURATION_MS.toFloat() else 0f
    private var canStart = playMotion && motionEnabled
    private val animator = ValueAnimator.ofFloat(0f, WELCOME_MOTION_DURATION_MS.toFloat()).apply {
        duration = WELCOME_MOTION_DURATION_MS
        interpolator = LinearInterpolator()
        addUpdateListener {
            elapsedMillis = it.animatedValue as Float
            invalidate()
        }
    }
    private val startMotion = Runnable {
        if (canStart && isAttachedToWindow && windowVisibility == VISIBLE) {
            canStart = false
            animator.start()
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (canStart) postOnAnimation(startMotion)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            if (canStart) postOnAnimation(startMotion)
        } else {
            removeCallbacks(startMotion)
            if (animator.isStarted) animator.end()
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(startMotion)
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        bounds.set(0f, 0f, w.toFloat(), h.toFloat())
        roundedBounds.rewind()
        roundedBounds.addRoundRect(bounds, radius, radius, Path.Direction.CW)
        wordmark.textSize = min(maxLetterSize, min(w / 4.3f, h * 0.19f))

        artwork?.let { image ->
            val scale = maxOf(w.toFloat() / image.width, h.toFloat() / image.height)
            val visibleWidth = (w / scale).roundToInt().coerceIn(1, image.width)
            val visibleHeight = (h / scale).roundToInt().coerceIn(1, image.height)
            val left = (image.width - visibleWidth) / 2
            val top = (image.height - visibleHeight) / 2
            source.set(left, top, left + visibleWidth, top + visibleHeight)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (bounds.isEmpty) return
        val save = canvas.save()
        canvas.clipPath(roundedBounds)
        canvas.drawColor(background)
        artwork?.let { canvas.drawBitmap(it, source, bounds, artworkPaint) }

        val frame = welcomeWordmarkAt(elapsedMillis)
        val spacing = wordmark.textSize * 1.07f
        val baseline = bounds.height() * 0.28f - (wordmark.ascent() + wordmark.descent()) / 2f
        for (glyph in WelcomeGlyph.entries) {
            val x = bounds.centerX() + frame.horizontalSlot(glyph) * spacing
            val y = baseline + frame.verticalArc(glyph) * wordmark.textSize * 0.87f
            canvas.drawText(glyph.label, x, y, wordmark)
        }
        canvas.restoreToCount(save)
    }
}
