package com.treelaunch.zalith.utils.platform

import android.app.ActivityManager
import android.content.Context

class MemoryUtils {
    companion object {
        private var activityManager: ActivityManager? = null

        /** Total memory never changes during a session, so it is read once and cached. */
        @Volatile
        private var cachedTotal: Long = 0L

        private fun init(context: Context) {
            activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        }

        private fun manager(context: Context): ActivityManager {
            activityManager ?: run { init(context) }
            return activityManager!!
        }

        /**
         * Reads used and total memory in a single ActivityManager call.
         *
         * The old overlay called getUsedDeviceMemory() and getTotalDeviceMemory() separately,
         * which meant two Binder IPC calls every refresh tick while the game was rendering.
         */
        @JvmStatic
        fun memoryInfo(context: Context): MemorySnapshot {
            val memInfo = ActivityManager.MemoryInfo()
            runCatching { manager(context).getMemoryInfo(memInfo) }
            if (cachedTotal <= 0L) cachedTotal = memInfo.totalMem
            return MemorySnapshot(
                used = if (memInfo.totalMem > 0) memInfo.totalMem - memInfo.availMem else 0L,
                total = if (cachedTotal > 0) cachedTotal else memInfo.totalMem
            )
        }

        @JvmStatic
        fun getTotalDeviceMemory(context: Context): Long {
            if (cachedTotal > 0L) return cachedTotal
            val memInfo = ActivityManager.MemoryInfo()
            runCatching { manager(context).getMemoryInfo(memInfo) }
            cachedTotal = memInfo.totalMem
            return cachedTotal
        }

        @JvmStatic
        fun getUsedDeviceMemory(context: Context): Long {
            val memInfo = ActivityManager.MemoryInfo()
            runCatching { manager(context).getMemoryInfo(memInfo) }
            return memInfo.totalMem - memInfo.availMem
        }

        @JvmStatic
        fun getFreeDeviceMemory(context: Context): Long {
            val memInfo = ActivityManager.MemoryInfo()
            runCatching { manager(context).getMemoryInfo(memInfo) }
            return memInfo.availMem
        }

        data class MemorySnapshot(val used: Long, val total: Long)
    }
}
