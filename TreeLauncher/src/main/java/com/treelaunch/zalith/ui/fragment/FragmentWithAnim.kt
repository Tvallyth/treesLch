package com.treelaunch.zalith.ui.fragment

import com.movtery.anim.AnimPlayer
import com.treelaunch.zalith.setting.AllSettings
import com.treelaunch.zalith.utils.anim.SlideAnimation

abstract class FragmentWithAnim : BaseFragment, SlideAnimation {
    private var animPlayer: AnimPlayer = AnimPlayer()

    constructor() : super()

    constructor(contentLayoutId: Int) : super(contentLayoutId)

    override fun onStart() {
        super.onStart()
        slideIn()
    }

    fun slideIn() {
        playAnimation { slideIn(it) }
    }

    fun slideOut() {
        playAnimation { slideOut(it) }
    }

    private fun playAnimation(animationAction: (AnimPlayer) -> Unit) {
        if (AllSettings.animation.getValue()) {
            animPlayer.clearEntries()
            animPlayer.apply {
                animationAction(this)
                // Page transitions are UI feedback, not a showpiece. 600 ms of bounce made every
                // menu change feel slow and kept the GPU busy right before the game launched.
                duration(AllSettings.animationSpeed.getValue().toLong().coerceAtMost(220L))
                start()
            }
        }
    }
}
