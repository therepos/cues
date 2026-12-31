package io.github.therepos.cues

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * The thin day bar over Up next: amber from the left for the part of the day already used,
 * marks for today's events, and a white line at the exact time. An overview only: it takes no
 * touches. DayPlan works out where everything goes.
 */
class DayBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var now = 0f
    private var marks: List<DayPlan.Mark> = emptyList()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val density = resources.displayMetrics.density
    private val track = 0xFF2A2A2A.toInt()
    private val used = context.getColor(R.color.accent)
    private val pastMark = 0xFF7A5A1E.toInt()
    private val laterMark = 0xFF8A8A8A.toInt()
    private val line = 0xFFFFFFFF.toInt()

    init {
        isClickable = false
        contentDescription = "Today"
    }

    /** [now] and the marks run from 0, the left end of the bar, to 1. */
    fun set(now: Float, marks: List<DayPlan.Mark>, events: Int) {
        this.now = now.coerceIn(0f, 1f)
        this.marks = marks
        contentDescription = when (events) {
            0 -> "Today, no events"
            1 -> "Today, 1 event"
            else -> "Today, $events events"
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        // The bar is 8dp high in the middle of the view; the line for now is a little taller.
        val bar = minOf(8f * density, h)
        val top = (h - bar) / 2f
        val radius = bar / 2f
        paint.style = Paint.Style.FILL

        paint.color = track
        box.set(0f, top, w, top + bar)
        canvas.drawRoundRect(box, radius, radius, paint)

        val save = canvas.save()
        val clip = android.graphics.Path()
        clip.addRoundRect(box, radius, radius, android.graphics.Path.Direction.CW)
        canvas.clipPath(clip)
        paint.color = used
        canvas.drawRect(0f, top, w * now, top + bar, paint)
        for (mark in marks) {
            paint.color = if (mark.state == DayPlan.PAST) pastMark else laterMark
            canvas.drawRect(w * mark.from, top, w * mark.to, top + bar, paint)
        }
        canvas.restoreToCount(save)

        paint.color = line
        val half = 1f * density
        val x = (w * now).coerceIn(half, w - half)
        box.set(x - half, 0f, x + half, h)
        canvas.drawRoundRect(box, half, half, paint)
    }
}
