package com.treelaunch.zalith.ui.fragment.download.addon

import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.mod.modloader.FabricLikeUtils

class DownloadQuiltFragment : DownloadFabricLikeFragment(FabricLikeUtils.QUILT_UTILS, R.drawable.ic_quilt) {
    companion object {
        const val TAG: String = "DownloadQuiltFragment"
    }
}