package com.treelaunch.zalith.ui.view

import android.animation.AnimatorInflater
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.treelaunch.zalith.R

open class AnimButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.buttonStyle
) : AppCompatButton(context, attrs, defStyleAttr) {
    init {
        isAllCaps = false
        setRipple()
        // AppCompat tints every background of an AppCompatButton with the theme's
        // `colorButtonNormal` (a flat grey). That tint is applied on top of our glass drawable and
        // is what turned the buttons back into grey pills even after the drawable itself became
        // transparent. Clearing the tint list keeps the glass exactly as authored.
        backgroundTintList = null
        stateListAnimator = AnimatorInflater.loadStateListAnimator(context, R.xml.anim_scale)
        // No forced translationZ: it added a grey drop shadow that made the glass panes read as
        // opaque bubbles. The scale animation already gives enough feedback.
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Only recompute the pivot when the size actually changes. Posting on every layout
        // pass queued work on the UI thread and made buttons feel laggy on slow devices.
        if (changed) {
            pivotX = width / 2f
            pivotY = height / 2f
        }
    }

    private fun setRipple() {
        val rippleDrawable = RippleDrawable(
            ColorStateList.valueOf(ContextCompat.getColor(context, R.color.background_ripple_effect)),
            ResourcesCompat.getDrawable(resources, R.drawable.button_background, context.theme),
            null
        )

        background = rippleDrawable
    }
}