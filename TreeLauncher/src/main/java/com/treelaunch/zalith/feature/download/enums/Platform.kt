package com.treelaunch.zalith.feature.download.enums

import com.treelaunch.zalith.feature.download.platform.AbstractPlatformHelper
import com.treelaunch.zalith.feature.download.platform.curseforge.CurseForgeHelper
import com.treelaunch.zalith.feature.download.platform.modrinth.ModrinthHelper

enum class Platform(val pName: String, val helper: AbstractPlatformHelper) {
    MODRINTH("Modrinth", ModrinthHelper()),
    CURSEFORGE("CurseForge", CurseForgeHelper())
}