package com.treelaunch.zalith.feature.performance

import android.app.ActivityManager
import android.content.Context
import com.treelaunch.zalith.setting.AllSettings
import com.treelaunch.zalith.feature.log.Logging

/**
 * One-time performance profile for low-memory phones (the 4/64 class the launcher is meant to
 * support). It is applied ONCE, on first launch, and never overwrites a user's later choices.
 *
 * Every value here is deliberately conservative and reversible from the settings screens:
 *  - 75% render resolution: the single biggest fill-rate saving on a small GPU.
 *  - sustained performance + big-core affinity: steadier frame times when the device heats up.
 *  - 8 download threads: avoids CPU/RAM pressure and CDN stalls during install.
 *  - 30 FPS cap: a stable 30 beats an oscillating 45-60 on this class of hardware.
 */
object LowEndProfile {

    private const val PREF_NAME = "treelauncher_performance"
    private const val PREF_APPLIED = "low_end_profile_applied"
    private const val FOUR_GB = 4L * 1024 * 1024 * 1024

    /** Pure so it can be unit-tested without an Android device. */
    @JvmStatic
    fun isLowEnd(totalMemBytes: Long): Boolean = totalMemBytes in 1..FOUR_GB

    @JvmStatic
    fun applyOnce(context: Context) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(PREF_APPLIED, false)) return

        val totalMem = try {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            manager?.getMemoryInfo(info)
            info.totalMem
        } catch (e: Throwable) {
            Logging.w("LowEndProfile", "Unable to read device memory", e)
            0L
        }

        prefs.edit().putBoolean(PREF_APPLIED, true).apply()
        if (!isLowEnd(totalMem)) return

        runCatching {
            // Only touch settings the user has not customised yet: put() writes a value that the
            // setting unit reads back, and we gate on the stored value still being the default.
            if (AllSettings.resolutionRatio.getValue() == 100) {
                AllSettings.resolutionRatio.put(75).save()
            }
            if (!AllSettings.sustainedPerformance.getValue()) {
                AllSettings.sustainedPerformance.put(true).save()
            }
            if (!AllSettings.bigCoreAffinity.getValue()) {
                AllSettings.bigCoreAffinity.put(true).save()
            }
            if (AllSettings.maxDownloadThreads.getValue() == 16) {
                AllSettings.maxDownloadThreads.put(8).save()
            }
            if (AllSettings.maxFps.getValue() == 0) {
                AllSettings.maxFps.put(30).save()
            }
            Logging.i("LowEndProfile", "Low-end performance profile applied (${totalMem / (1024 * 1024)} MB RAM)")
        }.onFailure {
            Logging.w("LowEndProfile", "Could not apply the low-end profile", it)
        }
    }
}
