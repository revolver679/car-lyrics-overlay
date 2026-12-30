package com.carlyrics.overlay.overlay

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import com.carlyrics.overlay.R

/**
 * LinearLayout that enforces a maximum width (560dp for car head units) while also
 * staying within the current display width on narrower portrait screens.
 */
class MaxWidthLinearLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val configuredMaxWidthPx: Int =
        resources.getDimensionPixelSize(R.dimen.overlay_pill_max_width)
    private val horizontalEdgeMarginPx: Int =
        resources.getDimensionPixelSize(R.dimen.overlay_pill_edge_margin)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val screenMaxWidth = (resources.displayMetrics.widthPixels - horizontalEdgeMarginPx * 2)
            .coerceAtLeast(minimumWidth)
        val effectiveMaxWidth = minOf(configuredMaxWidthPx, screenMaxWidth)

        val currentWidth = MeasureSpec.getSize(widthMeasureSpec)
        val currentMode = MeasureSpec.getMode(widthMeasureSpec)
        val constrainedWidthSpec = when {
            currentMode == MeasureSpec.UNSPECIFIED -> {
                MeasureSpec.makeMeasureSpec(effectiveMaxWidth, MeasureSpec.AT_MOST)
            }
            currentWidth > effectiveMaxWidth -> {
                MeasureSpec.makeMeasureSpec(effectiveMaxWidth, currentMode)
            }
            else -> widthMeasureSpec
        }

        super.onMeasure(constrainedWidthSpec, heightMeasureSpec)
    }
}
