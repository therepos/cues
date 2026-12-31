package io.github.therepos.cues

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * The Timer button on a 48 x 48 grid. Not running: an outline with the stopwatch. Running: a
 * ring that drains as the stage's time runs out, with the minutes left inside, amber during
 * work and white during a break. Paused: the same, still, in grey.
 */
class TimerRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var state = IDLE
    private var fraction = 1f
    private var minutes = 0
    private var onBreak = false

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val arc = RectF(5.5f, 5.5f, 42.5f, 42.5f)
    private val accent = context.getColor(R.color.accent)
    private val white = context.getColor(R.color.text)
    private val grey = context.getColor(R.color.text_3)
    private val outline = context.getColor(R.color.dash)
    private val track = 0xFF2A2A2A.toInt()
    private val icon: Drawable? = context.getDrawable(R.drawable.ic_timer)?.mutate()

    init {
        contentDescription = "Timer, not running"
        icon?.setTint(white)
    }

    /**
     * [state] is [IDLE], [RUNNING] or [PAUSED]; [fraction] the part of the stage still to go,
     * from 1 to 0; [minutes] the minutes left, rounded up.
     */
    fun set(state: Int, fraction: Float, minutes: Int, onBreak: Boolean) {
        this.state = state
        this.fraction = fraction.coerceIn(0f, 1f)
        this.minutes = minutes.coerceAtLeast(0)
        this.onBreak = onBreak
        val stage = if (onBreak) "break" else "work"
        val left = "${this.minutes} ${if (this.minutes == 1) "minute" else "minutes"} left"
        contentDescription = when (state) {
            RUNNING -> "Timer, $stage, $left. Hold for more"
            PAUSED -> "Timer, paused, $stage, $left. Hold for more"
            else -> "Timer, not running. Hold for more"
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val s = size / 48f
        canvas.save()
        canvas.translate((width - size) / 2f, (height - size) / 2f)
        canvas.scale(s, s)
        if (state == IDLE) {
            // The same outline as the other buttons, with the stopwatch in it.
            stroke.strokeWidth = 1f
            stroke.color = outline
            canvas.drawCircle(24f, 24f, 19.5f, stroke)
            icon?.let {
                it.setBounds(14, 14, 34, 34)
                it.draw(canvas)
            }
        } else {
            val colour = when {
                state == PAUSED -> grey
                onBreak -> white
                else -> accent
            }
            stroke.strokeWidth = 3f
            stroke.color = track
            canvas.drawCircle(24f, 24f, 18.5f, stroke)
            if (fraction > 0f) {
                stroke.color = colour
                canvas.drawArc(arc, -90f, 360f * fraction, false, stroke)
            }
            text.color = colour
            text.textSize = if (minutes >= 100) 12f else 15f
            val label = minutes.toString()
            canvas.drawText(label, 24f, 24f - (text.ascent() + text.descent()) / 2f, text)
        }
        canvas.restore()
    }

    companion object {
        const val IDLE = 0
        const val RUNNING = 1
        const val PAUSED = 2
    }
}
