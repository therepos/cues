package io.github.therepos.cues

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView

/**
 * The scrolling rows of one section on the charging screen. Fades only at its bottom edge,
 * and only while there are more rows below.
 */
class SectionScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ScrollView(context, attrs) {

    override fun getTopFadingEdgeStrength(): Float = 0f
}
