package io.github.therepos.cues

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/**
 * The thin day bar over Up next: a line at the exact time (white, or red while an event is
 * under way), amber from that line to the
 * right end for the part of the day still left (it shrinks as the day goes, as the timer's ring
 * drains), the dark track for the part used, and marks for today's events: dark on the amber
 * for what is still to come, a quiet grey on the track for what is over. A tap on it jumps to an event
 * in the list below. The view is taller than the bar it draws, so that a finger finds it: the
 * bar is 8dp high, [CENTRE_DP] below the top of the view. DayPlan works out where everything goes.
 */
class DayBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /**
     * Called on a tap with where it was along the bar, from 0 to 1, and how close to the line
     * for now counts as on it, in the same measure.
     */
    var onTap: ((Float, Float) -> Unit)? = null

    private var now = 0f
    private var marks: List<DayPlan.Mark> = emptyList()

    /** An event is under way: the line for now is red and glows, as what is happening now does. */
    private var underWay = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val clip = Path()
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val track = 0xFF2A2A2A.toInt()
    private val left = context.getColor(R.color.accent)
    private val aheadMark = 0xFF7A5A1E.toInt()
    private val overMark = 0xFF4A4A4A.toInt()
    private val line = 0xFFFFFFFF.toInt()
    private val liveLine = context.getColor(R.color.live)

    private var downX = 0f
    private var downY = 0f
    private var tapX = -1f

    init {
        isClickable = true
        contentDescription = DESCRIPTION
    }

    /** The rounded ends of the bar: the day runs between them. */
    private fun inset(): Float = BAR_DP * density / 2f

    /** The smallest share of the bar a mark may take, so that it can be seen. */
    fun minMark(): Float {
        val inner = width - 2f * inset()
        return if (inner <= 0f) 0.01f else (MARK_DP * density / inner).coerceAtMost(1f)
    }

    /** [now] and the marks run from 0, the start of the bar, to 1. */
    fun set(now: Float, marks: List<DayPlan.Mark>, underWay: Boolean) {
        this.now = now.coerceIn(0f, 1f)
        this.marks = marks
        this.underWay = underWay
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP -> {
                // A tap only: a finger that moved away was not meant for the bar.
                if (abs(event.x - downX) <= slop && abs(event.y - downY) <= slop) {
                    tapX = event.x
                    performClick()
                }
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        val w = width.toFloat()
        val inner = w - 2f * inset()
        // Without a place (a screen reader's tap), the tap counts as on the line for now.
        val x = if (tapX >= 0f) DayPlan.barFraction(tapX, w, inset()) else now
        tapX = -1f
        val near = if (inner <= 0f) 1f else NEAR_DP * density / inner
        onTap?.invoke(x, near)
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val bar = minOf(BAR_DP * density, h)
        val centre = minOf(CENTRE_DP * density, h - bar / 2f)
        val top = centre - bar / 2f
        val radius = bar / 2f
        val inset = inset()
        paint.style = Paint.Style.FILL

        paint.color = track
        box.set(0f, top, w, top + bar)
        canvas.drawRoundRect(box, radius, radius, paint)

        val nowX = DayPlan.barX(now, w, inset)
        val save = canvas.save()
        clip.reset()
        clip.addRoundRect(box, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip)
        paint.color = left
        // Nothing is left once the bar's time is over, the rounded end included; before it
        // begins, everything is.
        if (now < 1f) canvas.drawRect(if (now <= 0f) 0f else nowX, top, w, top + bar, paint)
        for (mark in marks) {
            // The event under way is split at now by DayPlan: its part gone by is PAST.
            paint.color = if (mark.state == DayPlan.PAST) overMark else aheadMark
            canvas.drawRect(DayPlan.barX(mark.from, w, inset), top, DayPlan.barX(mark.to, w, inset), top + bar, paint)
        }
        canvas.restoreToCount(save)

        // The line for now is a little taller than the bar.
        val half = 1f * density
        val tall = LINE_DP * density / 2f
        if (underWay) {
            // The glow: the same red, faint and wider, in two steps; then a dark edge, so that
            // the red line stands clear of the amber beside it.
            for ((spread, alpha) in GLOW) {
                val by = spread * density
                paint.color = (liveLine and 0x00FFFFFF) or (alpha shl 24)
                box.set(nowX - half - by, centre - tall - by, nowX + half + by, centre + tall + by)
                canvas.drawRoundRect(box, half + by, half + by, paint)
            }
            paint.color = 0xB0000000.toInt()
            box.set(nowX - half - density, centre - bar / 2f, nowX + half + density, centre + bar / 2f)
            canvas.drawRect(box, paint)
        }
        paint.color = if (underWay) liveLine else line
        box.set(nowX - half, centre - tall, nowX + half, centre + tall)
        canvas.drawRoundRect(box, half, half, paint)
    }

    companion object {
        const val DESCRIPTION = "Today's events. Tap to jump to one"

        /** The bar's height, and how far its middle is below the top of the view (panel_time.xml). */
        private const val BAR_DP = 8f
        private const val CENTRE_DP = 20f
        private const val LINE_DP = 14f
        private const val MARK_DP = 3f

        /** The glow of the red line: how far each step reaches beyond the line, in dp, and how strong it is. */
        private val GLOW = listOf(Pair(4f, 0x30), Pair(2f, 0x60))

        /** A tap this close to the line for now is a tap on it. */
        private const val NEAR_DP = 16f
    }
}
