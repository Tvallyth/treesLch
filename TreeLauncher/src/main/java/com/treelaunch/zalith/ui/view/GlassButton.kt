package com.treelaunch.zalith.ui.view

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import androidx.core.content.ContextCompat
import com.treelaunch.zalith.R

/**
 * A button that keeps the background of the layout.
 *
 * [AnimButton] replaces the background with the regular button background, which would throw
 * the glass surfaces away. This button keeps the translucent background of the layout and only
 * puts a ripple on top of it.
 */
class GlassButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.buttonStyle
) : AnimButton(context, attrs, defStyleAttr) {

    init {
        val typedArray = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.background))
        val glass = typedArray.getDrawable(0)
        typedArray.recycle()

        background = RippleDrawable(
            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.background_ripple_effect)),
            glass,
            // The same shape is used as the mask, so the ripple follows the rounded corners.
            glass
        )
    }
}
