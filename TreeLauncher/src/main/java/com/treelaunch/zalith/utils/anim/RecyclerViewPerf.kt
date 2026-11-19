package com.treelaunch.zalith.utils.anim

import android.view.View
import androidx.recyclerview.widget.RecyclerView

/** Cheap list tuning for 4/64 devices. No custom per-frame animation: just fewer needless redraws. */
object RecyclerViewPerf {
    @JvmStatic
    fun optimize(recyclerView: RecyclerView) {
        recyclerView.apply {
            // The overscroll glow/ripple forces an extra full-list draw on every fling.
            overScrollMode = View.OVER_SCROLL_NEVER
            // Keeping a few extra bound views avoids re-inflating rows while the list settles.
            setItemViewCacheSize(6)
            recycledViewPool.setMaxRecycledViews(0, 12)
        }
    }
}
