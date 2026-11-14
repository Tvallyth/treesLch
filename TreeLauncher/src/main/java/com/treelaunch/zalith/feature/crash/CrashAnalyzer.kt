package com.treelaunch.zalith.feature.crash

import android.app.Activity
import android.content.Context
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.ui.dialog.TipDialog
import com.treelaunch.zalith.utils.path.PathManager
import java.io.File
import java.io.RandomAccessFile

/**
 * Tree Launcher crash analyzer.
 *
 * Runs after the game exits, looks at the launcher crash file and the game log,
 * and reports the most likely cause of a crash in plain English.
 */
object CrashAnalyzer {
    private const val TAIL_BYTES = 256 * 1024L
    private const val CRASH_FRESHNESS_MS = 15 * 60 * 1000L

    private class Rule(val keyword: String, val advice: Int)

    // Order matters: the first matching rule wins.
    private val rules = listOf(
        Rule("OutOfMemoryError", R.string.crash_advice_oom),
        Rule("A fatal error has been detected by the Java Runtime Environment", R.string.crash_advice_jvm_fatal),
        Rule("EXCEPTION_ACCESS_VIOLATION", R.string.crash_advice_jvm_fatal),
        Rule("SIGSEGV", R.string.crash_advice_jvm_fatal),
        Rule("Pixel format not accelerated", R.string.crash_advice_gl),
        Rule("Failed to create window", R.string.crash_advice_gl),
        Rule("GLFW error", R.string.crash_advice_gl),
        Rule("EGL_BAD", R.string.crash_advice_gl),
        Rule("UnsupportedClassVersionError", R.string.crash_advice_java_version),
        Rule("NoSuchMethodError", R.string.crash_advice_mod),
        Rule("NoClassDefFoundError", R.string.crash_advice_mod),
        Rule("ModResolutionException", R.string.crash_advice_mod),
        Rule("Missing or unsupported mandatory dependencies", R.string.crash_advice_mod),
        Rule("Incompatible mod set", R.string.crash_advice_mod),
        Rule("Mod loading has failed", R.string.crash_advice_mod),
        Rule("The game crashed whilst", R.string.crash_advice_generic),
        Rule("Exception in thread", R.string.crash_advice_generic)
    )

    /** Messages that are written by the launcher itself, they are not part of the game log. */
    private val launcherMarkers = listOf(
        "The user interface thread has been blocked"
    )

    @JvmStatic
    fun analyzeAndShow(activity: Activity) {
        val (titleRes, report) = runCatching { analyze(activity) }
            .getOrElse {
                Logging.e("CrashAnalyzer", "Failed to analyze crash log", it)
                return
            } ?: return

        if (activity.isFinishing || activity.isDestroyed) return

        activity.runOnUiThread {
            runCatching {
                TipDialog.Builder(activity)
                    .setTitle(titleRes)
                    .setMessage(report)
                    .setSelectable(true)
                    .setConfirm(R.string.generic_confirm)
                    .setShowCancel(false)
                    .showDialog()
            }.onFailure {
                Logging.e("CrashAnalyzer", "Failed to show crash report dialog", it)
            }
        }
    }

    /**
     * @return a pair of (title string resource, report text), or null when nothing looks wrong.
     */
    private fun analyze(context: Context): Pair<Int, String>? {
        val crashFile = File(PathManager.DIR_LAUNCHER_LOG, "latestcrash.txt")
        val gameLog = File(PathManager.DIR_GAME_HOME, "latestlog.txt")
        val now = System.currentTimeMillis()

        // 1) Launcher-level crash (uncaught exception in the launcher process).
        if (crashFile.exists() && crashFile.length() > 0L && now - crashFile.lastModified() < CRASH_FRESHNESS_MS) {
            val newerThanGame = !gameLog.exists() || crashFile.lastModified() >= gameLog.lastModified()
            if (newerThanGame) {
                val detail = readTail(crashFile, 8 * 1024L)
                val stack = detail.substringAfter("Crash stack trace:", detail).trim()
                val report = buildString {
                    append(context.getString(R.string.crash_advice_launcher))
                    append("\n\n")
                    if (stack.isNotBlank()) append(stack.take(4000))
                }
                return R.string.crash_analyzer_title to report
            }
        }

        // 2) The launcher itself was frozen, the watchdog wrote the blocked stack trace.
        val launcherLog = findLauncherLog()
        if (launcherLog != null && now - launcherLog.lastModified() < CRASH_FRESHNESS_MS) {
            val content = readTail(launcherLog, 64 * 1024L)
            val marker = launcherMarkers.firstOrNull { content.contains(it) }
            if (marker != null) {
                val stack = content.substringAfter(marker, "").take(3000).trim()
                val report = buildString {
                    append(context.getString(R.string.crash_advice_frozen))
                    append("\n\n")
                    if (stack.isNotBlank()) append(stack)
                }
                return R.string.crash_analyzer_title to report
            }
        }

        // 3) Game log analysis.
        if (!gameLog.exists() || gameLog.length() == 0L) return null

        // Only report for a recent run.
        if (now - gameLog.lastModified() > CRASH_FRESHNESS_MS) return null

        val tail = readTail(gameLog, TAIL_BYTES)

        val matched = rules.firstOrNull { tail.contains(it.keyword) } ?: return null
        val report = buildString {
            append(context.getString(R.string.crash_analyzer_header))
            append("\n\n")
            append(context.getString(matched.advice))
            append("\n\n")
            append(context.getString(R.string.crash_analyzer_footer))
        }

        return R.string.crash_analyzer_title to report
    }

    /** The newest launcher log file, or null when there is none. */
    private fun findLauncherLog(): File? {
        val dir = File(PathManager.DIR_LAUNCHER_LOG)
        if (!dir.exists() || !dir.isDirectory) return null
        return dir.listFiles { file ->
            file.isFile && file.name.startsWith("log") && file.name.endsWith(".txt")
        }?.maxByOrNull { it.lastModified() }
    }

    private fun readTail(file: File, maxBytes: Long): String {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val length = raf.length()
                val start = (length - maxBytes).coerceAtLeast(0L)
                raf.seek(start)
                val bytes = ByteArray((length - start).toInt())
                raf.readFully(bytes)
                String(bytes, Charsets.UTF_8)
            }
        } catch (e: Exception) {
            Logging.e("CrashAnalyzer", "Failed to read ${file.absolutePath}", e)
            ""
        }
    }
}
