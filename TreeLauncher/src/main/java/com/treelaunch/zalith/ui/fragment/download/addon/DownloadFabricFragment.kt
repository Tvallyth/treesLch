package com.treelaunch.zalith.ui.fragment.download.addon

import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.mod.modloader.FabricLikeUtils

class DownloadFabricFragment : DownloadFabricLikeFragment(FabricLikeUtils.FABRIC_UTILS, R.drawable.ic_fabric) {
    companion object {
        const val TAG: String = "DownloadFabricFragment"
    }
}