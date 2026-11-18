package com.treelaunch.zalith.setting

import androidx.annotation.CheckResult
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.treelaunch.zalith.event.single.SettingsChangeEvent
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.setting.unit.AbstractSettingUnit
import com.treelaunch.zalith.utils.AtomicJson
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import org.greenrobot.eventbus.EventBus
import java.lang.reflect.Type
import java.util.concurrent.ConcurrentHashMap

class Settings {
    companion object {
        private val GSON: Gson = GsonBuilder().disableHtmlEscaping().create()

        private val settingsLock = Any()
        private var settingsMap = ConcurrentHashMap<String, SettingAttribute>()

        private fun refreshSettingsMap(): Map<String, SettingAttribute> {
            val file = PathManager.FILE_SETTINGS
            if (!file.exists()) return settingsMap.toMap()
            return try {
                val jsonString = Tools.read(file)
                val listType: Type = object : TypeToken<List<SettingAttribute>>() {}.type
                val list = GSON.fromJson<List<SettingAttribute>>(jsonString, listType)
                    ?: return settingsMap.toMap()
                // Gson sets an explicit JSON null on the key field; ConcurrentHashMap rejects a
                // null key and crashed startup before the launcher could recover.
                list.filter { !it.key.isNullOrBlank() }.associateBy { it.key }
            } catch (e: Exception) {
                Logging.e("Settings", "Failed to refresh settings: ${Tools.printToString(e)}")
                // Never wipe in-memory settings because a file got truncated.
                AtomicJson.preserveUnreadable(file)
                settingsMap.toMap()
            }
        }

        /**
         * 刷新启动器的所有设置项
         */
        @Synchronized
        fun refreshSettings() {
            settingsMap = ConcurrentHashMap(refreshSettingsMap())
        }
    }

    class Manager private constructor() {
        companion object {
            /**
             * 在启动器设置中获取键对应的值
             */
            fun <T> getValue(key: String, defaultValue: T, parser: (String) -> T?): T {
                return settingsMap[key]?.value?.let { parser(it) } ?: defaultValue
            }

            /**
             * 检查启动器设置中，是否存在某个键
             */
            @JvmStatic
            fun contains(key: String): Boolean {
                return settingsMap.containsKey(key)
            }

            /**
             * 在启动器设置中存入键值
             */
            @JvmStatic
            @CheckResult
            fun put(key: String, value: Any) = SettingBuilder().put(key, value)
        }

        class SettingBuilder {
            private val valueMap = ConcurrentHashMap<String, Any>()

            /**
             * 在启动器设置中存入键值
             */
            @CheckResult
            fun put(key: String, value: Any): SettingBuilder {
                valueMap[key] = value
                return this
            }

            /**
             * 在启动器设置中存入键值
             * @param unit 设置单元
             */
            @CheckResult
            fun put(unit: AbstractSettingUnit<*>, value: Any): SettingBuilder {
                return put(unit.key, value)
            }

            fun save() {
                val settingsFile = PathManager.FILE_SETTINGS
                synchronized(settingsLock) {
                    // Snapshot INSIDE the lock. Doing it before the lock let two concurrent saves
                    // overwrite each other's changes with a stale copy of the map.
                    val newSettings = ConcurrentHashMap(settingsMap)
                    valueMap.forEach { (key, value) ->
                        newSettings[key] = SettingAttribute(key, value.toString())
                    }

                    runCatching {
                        val json = GSON.toJson(newSettings.values.toList())
                        if (!AtomicJson.write(settingsFile, json)) {
                            throw IllegalStateException("Failed to write settings atomically")
                        }
                        settingsMap = newSettings
                        EventBus.getDefault().post(SettingsChangeEvent())
                    }.onFailure { e ->
                        Logging.e("SettingBuilder", "Save failed!", e)
                    }
                }
            }
        }
    }

    private class SettingAttribute(
        var key: String = "",
        var value: String? = null
    )
}