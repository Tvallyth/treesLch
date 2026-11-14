package com.treelaunch.zalith.feature.download

import androidx.lifecycle.ViewModel
import com.treelaunch.zalith.feature.download.item.InfoItem
import com.treelaunch.zalith.feature.download.platform.AbstractPlatformHelper

class InfoViewModel : ViewModel() {
    var platformHelper: AbstractPlatformHelper? = null
    var infoItem: InfoItem? = null
}