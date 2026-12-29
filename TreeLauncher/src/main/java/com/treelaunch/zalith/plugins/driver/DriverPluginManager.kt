package com.treelaunch.zalith.plugins.driver

import android.content.Context
import android.content.pm.ApplicationInfo
import com.treelaunch.zalith.setting.AllSettings

/**
 * FCL 驱动器插件
 * [FCL DriverPlugin.kt](https://github.com/FCL-Team/FoldCraftLauncher/blob/main/FCLauncher/src/main/java/com/tungsten/fclauncher/plugins/DriverPlugin.kt)
 */
object DriverPluginManager {
    // Rebuilt on the plugin-loader thread while settings UI reads it.
    private val driverList: MutableList<Driver> = java.util.concurrent.CopyOnWriteArrayList()

    @JvmStatic
    fun getDriverNameList(): List<String> = driverList.map { it.driver }

    @Volatile
    private var currentDriver: Driver = Driver("Turnip", "")

    @JvmStatic
    fun setDriverByName(driverName: String) {
        // Before the first background scan finishes the list can be empty; indexing
        // [0] there crashed the game process instead of keeping the default driver.
        val selected = driverList.find { it.driver == driverName } ?: driverList.firstOrNull()
        if (selected != null) currentDriver = selected
    }

    @JvmStatic
    fun getDriver(): Driver = currentDriver

    /**
     * 初始化驱动器
     * @param reset 是否清除已有插件
     */
    fun initDriver(context: Context, reset: Boolean) {
        if (reset) driverList.clear()
        driverList.add(Driver("Turnip", context.applicationInfo.nativeLibraryDir))
        setDriverByName(AllSettings.driver.getValue())
    }

    /**
     * 通用 FCL 插件
     */
    fun parsePlugin(info: ApplicationInfo) {
        if (info.flags and ApplicationInfo.FLAG_SYSTEM == 0) {
            val metaData = info.metaData ?: return
            if (metaData.getBoolean("fclPlugin", false)) {
                val driver = metaData.getString("driver") ?: return
                val nativeLibraryDir = info.nativeLibraryDir
                driverList.add(
                    Driver(
                        driver,
                        nativeLibraryDir
                    )
                )
            }
        }
    }
}