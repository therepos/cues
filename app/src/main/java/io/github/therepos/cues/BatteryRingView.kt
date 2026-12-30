package io.github.therepos.cues

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * The battery as a circle on a 48 x 48 grid: a ring that fills with the charge and the number in
 * the middle. Amber while charging, grey otherwise.
 */
class BatteryRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var percent = -1
    private var charging = false

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val arc = RectF(5.5f, 5.5f, 42.5f, 42.5f)
    private val accent = context.getColor(R.color.accent)
    private val grey = context.getColor(R.color.text_3)
    private val track = 0xFF2A2A2A.toInt()

    init {
        contentDescription = "Battery"
    }

    /** [percent] is 0 to 100, or -1 when unknown. */
    fun set(percent: Int, charging: Boolean) {
        this.percent = percent.coerceIn(-1, 100)
        this.charging = charging
        contentDescription = when {
            this.percent < 0 -> "Battery"
            charging -> "Battery ${this.percent} percent, charging"
            else -> "Battery ${this.percent} percent"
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

        val colour = if (charging) accent else grey
        stroke.color = track
        canvas.drawCircle(24f, 24f, 18.5f, stroke)
        if (percent > 0) {
            stroke.color = colour
            canvas.drawArc(arc, -90f, 360f * percent / 100f, false, stroke)
        }
        if (percent >= 0) {
            text.color = colour
            text.textSize = if (percent >= 100) 12f else 14f
            val label = percent.toString()
            canvas.drawText(label, 24f, 24f - (text.ascent() + text.descent()) / 2f, text)
        }
        canvas.restore()
    }
}
