package io.github.therepos.cues

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.widget.ScrollView
import kotlin.math.abs

/**
 * The scrolling rows of one section on the charging screen. Fades only at its bottom edge, and
 * only where that edge cuts through a row: a section that ends on a whole row is left clear.
 */
class SectionScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ScrollView(context, attrs) {

    private val slack = (4 * resources.displayMetrics.density).toInt()

    override fun getTopFadingEdgeStrength(): Float = 0f

    override fun getBottomFadingEdgeStrength(): Float {
        val rows = getChildAt(0) as? ViewGroup ?: return super.getBottomFadingEdgeStrength()
        val edge = scrollY + height
        for (i in 0 until rows.childCount) {
            if (abs(rows.getChildAt(i).bottom - edge) <= slack) return 0f
        }
        return super.getBottomFadingEdgeStrength()
    }
}
