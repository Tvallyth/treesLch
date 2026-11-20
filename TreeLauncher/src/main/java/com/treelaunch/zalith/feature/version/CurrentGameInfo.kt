package com.treelaunch.zalith.feature.version

import com.treelaunch.zalith.utils.AtomicJson

import com.google.gson.annotations.SerializedName
import com.treelaunch.zalith.feature.customprofilepath.ProfilePathHome
import com.treelaunch.zalith.feature.log.Logging
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 当前游戏状态信息（支持旧配置迁移）
 * @property version 当前选择的版本名称
 * @property favoritesMap 收藏夹映射表 <收藏夹名称, 包含的版本集合>
 */
data class CurrentGameInfo(
    @SerializedName("version")
    var version: String = "",
    @SerializedName("favoritesInfo")
    val favoritesMap: MutableMap<String, MutableSet<String>> = ConcurrentHashMap()
) {
    /**
     * 原子化保存当前状态到文件
     */
    fun saveCurrentInfo(): Boolean {
        val infoFile = getInfoFile()
        return AtomicJson.write(infoFile, Tools.GLOBAL_GSON.toJson(this))
    }

    companion object {
        private fun getInfoFile() = File(ProfilePathHome.getGameHome(), "CurrentInfo.cfg")

        private fun getLegacyInfoFile() = File(ProfilePathHome.getGameHome(), "CurrentVersion.cfg")

        /**
         * 刷新并返回最新的游戏信息（自动处理旧配置迁移）
         */
        fun refreshCurrentInfo(): CurrentGameInfo {
            val infoFile = getInfoFile()
            val legacyInfoFile = getLegacyInfoFile()

            return try {
                when {
                    infoFile.exists() -> loadFromJsonFile(infoFile)
                    legacyInfoFile.exists() -> migrateLegacyConfig(legacyInfoFile)
                    else -> createNewConfig()
                }
            } catch (e: Exception) {
                Logging.e("CurrentGameInfo", "Refresh failed", e)
                // Never overwrite a corrupt file: preserve it and start from empty in memory.
                AtomicJson.preserveUnreadable(infoFile)
                CurrentGameInfo()
            }
        }

        private fun loadFromJsonFile(infoFile: File): CurrentGameInfo {
            return Tools.GLOBAL_GSON.fromJson(infoFile.readText(), CurrentGameInfo::class.java)
                .also { info -> checkNotNull(info) { "Deserialization returned null" } }
        }

        private fun migrateLegacyConfig(infoFile: File): CurrentGameInfo {
            val config = CurrentGameInfo().apply {
                version = infoFile.takeIf { it.exists() }?.readText() ?: ""
            }
            // Delete the legacy file only after the new one has been successfully written.
            if (config.saveCurrentInfo()) infoFile.delete()
            else AtomicJson.preserveUnreadable(infoFile)
            return config
        }

        private fun createNewConfig() = CurrentGameInfo().applyPostActions()

        private fun CurrentGameInfo.applyPostActions(): CurrentGameInfo {
            saveCurrentInfo()
            return this
        }
    }
}