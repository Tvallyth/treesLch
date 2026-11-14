package com.treelaunch.zalith.feature.log

import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Watches the user interface thread and reports when it stays blocked for too long.
 *
 * A frozen launcher is impossible to debug without the stack trace of the blocked thread, so
 * this watchdog writes it into the launcher log. It never crashes the app and never touches
 * the user interface, it only observes.
 */
object LaunchWatchdog {

    private const val TAG = "Watchdog"

    /** How often the user interface thread is pinged. */
    private const val INTERVAL = 2000L

    /** How long the user interface thread may stay blocked before it is reported. */
    private const val THRESHOLD = 5000L

    private val handler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val expected = AtomicLong(0L)
    private val handled = AtomicLong(0L)

    private var watcher: Thread? = null

    /** Starts the watchdog, it does nothing when it is already running. */
    @JvmStatic
    fun start() {
        if (!running.compareAndSet(false, true)) return

        watcher = Thread({
            while (running.get()) {
                val ticket = expected.incrementAndGet()
                handler.post {
                    handled.set(ticket)
                }

                val begin = System.currentTimeMillis()
                while (handled.get() < ticket && System.currentTimeMillis() - begin < THRESHOLD) {
                    try {
                        Thread.sleep(100L)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@Thread
                    }
                }

                val blocked = System.currentTimeMillis() - begin
                if (blocked >= THRESHOLD) {
                    Logging.e(TAG, "The user interface thread has been blocked for ${blocked}ms")
                    Logging.e(TAG, mainThreadStack())
                }

                try {
                    Thread.sleep(INTERVAL)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return@Thread
                }
            }
        }, "Tree-Watchdog").apply {
            isDaemon = true
            start()
        }
    }

    /** Stops the watchdog. */
    @JvmStatic
    fun stop() {
        running.set(false)
        watcher?.interrupt()
        watcher = null
    }

    private fun mainThreadStack(): String {
        return try {
            Looper.getMainLooper().thread.stackTrace.joinToString("\n") { "  at $it" }
        } catch (e: Exception) {
            "  <no stack trace available>"
        }
    }
}
