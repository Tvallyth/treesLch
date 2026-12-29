package com.treelaunch.zalith.feature.log

import android.util.Log
import com.treelaunch.zalith.BuildConfig
import com.treelaunch.zalith.InfoDistributor
import com.treelaunch.zalith.utils.path.PathManager.Companion.DIR_LAUNCHER_LOG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.utils.LogRedactor
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Launcher logging.
 *
 * Every call used to launch a new coroutine, build a new SimpleDateFormat and open/close a
 * FileWriter. During game launch that is hundreds of tiny allocations and disk opens on the main
 * thread, which shows up as the "delay" when installing mods/versions or pressing a button.
 *
 * Now log calls only hand a formatted line to a bounded channel; a single background consumer
 * owns one open writer and flushes in batches. Errors/warnings are flushed immediately so a crash
 * still leaves a useful trace.
 */
object Logging {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val coroutineScope = CoroutineScope(Dispatchers.IO.limitedParallelism(1) + SupervisorJob())

    /** The date format is only touched by the single consumer coroutine, so one instance is safe. */
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    /** Bounded so a log flood can never grow without limit; a dropped line only costs detail. */
    private val logChannel = Channel<LogLine>(capacity = 2048)

    private const val FLUSH_EVERY = 16
    private const val FLUSH_IDLE_MS = 1500L
    private const val MAX_LOG_SIZE = 15 * 1024 * 1024 // 15MB

    @Volatile
    private var isLauncherInfoWritten = false
    private var logFile: File? = null
    private var writer: BufferedWriter? = null
    private var unflushed = 0

    private data class LogLine(val tag: Tag, val mark: String, val message: String) {
        val urgent: Boolean get() = tag == Tag.WARN || tag == Tag.ERROR
    }

    init {
        // Do not resolve PathManager here. Logging can be touched while Application.attachBaseContext
        // is still running, before LocaleHelper has initialized the lateinit path constants.
        coroutineScope.launch { consumeLogs() }
    }

    private fun getLogFile(): File {
        val logPrefix = "log"
        val logSuffix = ".txt"
        val maxLogIndex = 10

        // Crash handling and early static initialization must never turn a missing path into a
        // second crash. Once PathManager is initialized this uses the normal launcher directory;
        // before then it falls back to a best-effort temporary directory.
        val configuredDirectory = runCatching { DIR_LAUNCHER_LOG }.getOrNull()
        val fallbackDirectory = File(
            System.getProperty("java.io.tmpdir") ?: ".",
            InfoDistributor.LAUNCHER_NAME + "/launcher_log"
        )
        val launcherLogDir = File(configuredDirectory ?: fallbackDirectory.absolutePath).apply {
            if (!exists()) mkdirs()
        }

        val logFiles = launcherLogDir.listFiles { file ->
            file.isFile && file.name.startsWith(logPrefix) && file.name.endsWith(logSuffix)
        } ?: emptyArray()

        if (logFiles.isEmpty()) {
            return File(launcherLogDir, "${logPrefix}1$logSuffix")
        }

        val latestFile = logFiles.maxByOrNull { it.lastModified() }
            ?: return File(launcherLogDir, "${logPrefix}1$logSuffix")
        val latestIndex = latestFile.name.removePrefix(logPrefix).removeSuffix(logSuffix).toIntOrNull() ?: 0
        val nextIndex = (latestIndex % maxLogIndex) + 1

        val file = File(launcherLogDir, "$logPrefix$nextIndex$logSuffix")
        if (file.exists()) file.delete()
        return file
    }

    private suspend fun consumeLogs() {
        while (true) {
            // Wait with a timeout so an idle launcher still flushes what it has buffered.
            val line = withTimeoutOrNull(FLUSH_IDLE_MS) { logChannel.receive() }
            if (line == null) {
                runCatching { flushWriter() }
                continue
            }
            runCatching { writeLine(line) }
                .onFailure { e -> Log.e("Logging", "Failed to write log: ${Tools.printToString(e)}") }
        }
    }

    private fun writeLine(line: LogLine) {
        val current = logFile ?: getLogFile().also { logFile = it }

        // Rotate before writing. Closing the old writer first keeps the file consistent.
        if (current.exists() && current.length() >= MAX_LOG_SIZE) {
            closeWriter()
            logFile = getLogFile()
            isLauncherInfoWritten = false
        }

        val out = writer ?: BufferedWriter(FileWriter(logFile, true)).also { writer = it }
        if (!isLauncherInfoWritten) {
            isLauncherInfoWritten = true
            out.append(getLauncherInfo()).append("\r\n\r\n")
        }

        // Formatting happens here on the single consumer thread, so one SimpleDateFormat is safe.
        val timeString = timeFormat.format(Date(System.currentTimeMillis()))
        // Redact here, on the consumer thread: exception messages can embed URLs or
        // arguments carrying tokens, and this file is what users share for help.
        out.append("[$timeString] (${line.tag.name}) <${line.mark}> ${LogRedactor.redact(line.message)}").append("\r\n")

        // Urgent lines (warnings/errors) must survive a crash, so they go straight to disk.
        if (line.urgent || ++unflushed >= FLUSH_EVERY) flushWriter()
    }

    private fun flushWriter() {
        writer?.flush()
        unflushed = 0
    }

    /** Close the current writer so rotation cannot leak the previous file handle. */
    private fun closeWriter() {
        runCatching { writer?.close() }
        writer = null
        unflushed = 0
    }

    private fun getLauncherInfo(): String = """
        =============== ${InfoDistributor.APP_NAME} ===============
        - Version Name : ${BuildConfig.VERSION_NAME}
        - Version Code : ${BuildConfig.VERSION_CODE}
        - Build Type : ${BuildConfig.BUILD_TYPE}
        """.trimIndent()

    private fun writeToFile(log: String, tag: Tag, mark: String) {
        // Non-blocking: a full queue drops a log line instead of stalling the caller.
        logChannel.trySend(LogLine(tag, mark, log))
    }

    @JvmStatic
    fun v(mark: String, verbose: String) {
        if (BuildConfig.DEBUG) Log.v(mark, verbose)
        writeToFile(verbose, Tag.VERBOSE, mark)
    }

    @JvmStatic
    fun v(mark: String, verbose: String, throwable: Throwable) {
        if (BuildConfig.DEBUG) Log.v(mark, verbose, throwable)
        writeToFile("$verbose\n${Tools.printToString(throwable)}", Tag.VERBOSE, mark)
    }

    @JvmStatic
    fun d(mark: String, debug: String) {
        if (BuildConfig.DEBUG) Log.d(mark, debug)
        writeToFile(debug, Tag.DEBUG, mark)
    }

    @JvmStatic
    fun d(mark: String, debug: String, throwable: Throwable) {
        if (BuildConfig.DEBUG) Log.d(mark, debug, throwable)
        writeToFile("$debug\n${Tools.printToString(throwable)}", Tag.DEBUG, mark)
    }

    @JvmStatic
    fun i(mark: String, info: String) {
        if (BuildConfig.DEBUG) Log.i(mark, info)
        writeToFile(info, Tag.INFO, mark)
    }

    @JvmStatic
    fun i(mark: String, info: String, throwable: Throwable) {
        if (BuildConfig.DEBUG) Log.i(mark, info, throwable)
        writeToFile("$info\n${Tools.printToString(throwable)}", Tag.INFO, mark)
    }

    @JvmStatic
    fun w(mark: String, warn: String) {
        Log.w(mark, LogRedactor.redact(warn))
        writeToFile(warn, Tag.WARN, mark)
    }

    @JvmStatic
    fun w(mark: String, warn: String, throwable: Throwable) {
        Log.w(mark, warn, throwable)
        writeToFile("$warn\n${Tools.printToString(throwable)}", Tag.WARN, mark)
    }

    @JvmStatic
    fun e(mark: String, error: String) {
        Log.e(mark, LogRedactor.redact(error))
        writeToFile(error, Tag.ERROR, mark)
    }

    @JvmStatic
    fun e(mark: String, error: String, throwable: Throwable) {
        Log.e(mark, error, throwable)
        writeToFile("$error\n${Tools.printToString(throwable)}", Tag.ERROR, mark)
    }

    enum class Tag { VERBOSE, DEBUG, INFO, WARN, ERROR }
}
