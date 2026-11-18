package com.treelaunch.zalith

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.treelaunch.zalith.utils.path.PathManager
import com.treelaunch.zalith.utils.path.UrlManager
import net.kdt.pojavlaunch.mirrors.DownloadMirror
import net.kdt.pojavlaunch.utils.DownloadUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Regression tests for the install crash that users hit as
 * `java.net.UnknownHostException: Unable to resolve host "resources.download.minecraft.net"`.
 *
 * The launcher used to call `openConnection()` with no connect timeout, and the mirror layer used
 * to retry the identical failing URL when the download source was "default", so a blocked host
 * aborted the whole install instead of degrading.
 *
 * These tests pin the behaviour that matters:
 *  - a transport failure is retried, then reported as one clear IOException
 *  - a 404 is not retried (retrying a missing file just delays the fallback)
 *  - a retry never appends a second copy of a partially transferred body
 *  - cancellation is propagated instead of being swallowed by the retry loop
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class DownloadHardeningTest {

    private lateinit var tempDir: File

    @Before
    fun providePathManager() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        tempDir = File(System.getProperty("java.io.tmpdir"), "tl-dl-test-${System.nanoTime()}")
        tempDir.mkdirs()
        PathManager.DIR_LAUNCHER_LOG = File(tempDir, "log").absolutePath
        PathManager.DIR_FILE = ctx.filesDir
        PathManager.DIR_DATA = ctx.filesDir.parentFile!!.absolutePath
        PathManager.DIR_CACHE = ctx.cacheDir
        PathManager.DIR_CACHE_STRING = File(ctx.cacheDir, "string_cache").absolutePath
        PathManager.DIR_GAME_HOME = tempDir.absolutePath
        PathManager.FILE_SETTINGS = File(ctx.filesDir, "launcher_settings.json")
        PathManager.FILE_CTRLDEF_FILE = File(tempDir, "controlmap/default.json").absolutePath
    }

    /** A tiny HTTP server that answers every request with the same status and body. */
    private class StubServer(private val status: Int, private val body: ByteArray) : AutoCloseable {
        private val socket = ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val hits = AtomicInteger(0)

        init {
            Thread {
                while (!socket.isClosed) {
                    try {
                        socket.accept().use { client ->
                            hits.incrementAndGet()
                            val input = client.getInputStream()
                            // Read the request head so the client is not blocked writing it.
                            val head = StringBuilder()
                            while (!head.endsWith("\r\n\r\n") && head.length < 8192) {
                                val c = input.read()
                                if (c == -1) break
                                head.append(c.toChar())
                            }
                            val out = client.getOutputStream()
                            out.write("HTTP/1.1 $status Stub\r\n".toByteArray())
                            out.write("Content-Length: ${body.size}\r\n".toByteArray())
                            out.write("Connection: close\r\n\r\n".toByteArray())
                            out.write(body)
                            out.flush()
                        }
                    } catch (_: Exception) {
                        return@Thread
                    }
                }
            }.apply { isDaemon = true }.start()
        }

        fun url(path: String = "/file"): String = "http://127.0.0.1:${socket.localPort}$path"

        override fun close() = socket.close()
    }

    @Test
    fun `successful download writes the body once`() {
        val payload = "hello tree".toByteArray()
        StubServer(200, payload).use { server ->
            val out = ByteArrayOutputStream()
            DownloadUtils.download(server.url(), out)
            assertEquals("hello tree", out.toString(Charsets.UTF_8.name()))
            assertEquals(1, server.hits.get())
        }
    }

    @Test
    fun `a 404 is not retried`() {
        StubServer(404, ByteArray(0)).use { server ->
            var thrown: Throwable? = null
            try {
                DownloadUtils.download(server.url(), ByteArrayOutputStream())
            } catch (e: Throwable) {
                thrown = e
            }
            assertNotNull("a 404 must fail", thrown)
            assertTrue(
                "a missing file must not be requested repeatedly, hits=${server.hits.get()}",
                server.hits.get() <= 1
            )
        }
    }

    @Test
    fun `a 5xx is retried and then fails with one clear error`() {
        StubServer(503, ByteArray(0)).use { server ->
            var thrown: Throwable? = null
            try {
                DownloadUtils.downloadFileMonitored(
                    server.url(), File(tempDir, "out.bin"), ByteArray(1024)
                ) { _, _ -> }
            } catch (e: Throwable) {
                thrown = e
            }
            assertNotNull("a 503 must fail", thrown)
            assertTrue(
                "server errors are retried, hits=${server.hits.get()}",
                server.hits.get() in 2..3
            )
            assertTrue(
                "the error should name the URL, was: ${thrown!!.message}",
                thrown!!.message!!.contains("127.0.0.1")
            )
        }
    }

    @Test
    fun `a partial body is never duplicated on retry`() {
        // 200 with a body, but the connection is closed early: the client sees a short read.
        val server = ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        try {
            Thread {
                try {
                    server.accept().use { client ->
                        client.getInputStream().read(ByteArray(4096))
                        val out = client.getOutputStream()
                        // Promise far more than is sent, then drop the connection.
                        out.write(
                            ("HTTP/1.1 200 OK\r\nContent-Length: 4096\r\n" +
                                    "Connection: close\r\n\r\npartial").toByteArray()
                        )
                        out.flush()
                    }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }.start()

            val out = ByteArrayOutputStream()
            try {
                DownloadUtils.download("http://127.0.0.1:${server.localPort}/file", out)
            } catch (_: Exception) {
            }
            val text = out.toString(Charsets.UTF_8.name())
            assertEquals(
                "the partial body must not be written twice, got: $text",
                1,
                Regex("partial").findAll(text).count()
            )
        } finally {
            server.close()
        }
    }

    @Test
    fun `a monitored download rejects a truncated response and removes the artifact`() {
        val server = ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val output = File(tempDir, "truncated.bin")
        try {
            Thread {
                try {
                    server.accept().use { client ->
                        client.getInputStream().read(ByteArray(4096))
                        client.getOutputStream().apply {
                            write(("HTTP/1.1 200 OK\r\nContent-Length: 4096\r\n" +
                                    "Connection: close\r\n\r\npartial").toByteArray())
                            flush()
                        }
                    }
                } catch (_: Exception) {
                }
            }.apply { isDaemon = true }.start()

            var thrown: Throwable? = null
            try {
                DownloadUtils.downloadFileMonitored(
                    "http://127.0.0.1:${server.localPort}/file",
                    output,
                    ByteArray(1024)
                ) { _, _ -> }
            } catch (e: Throwable) {
                thrown = e
            }
            assertNotNull("a truncated response must fail", thrown)
            assertTrue("the truncated artifact must be removed", !output.exists())
        } finally {
            server.close()
        }
    }

    @Test
    fun `an unresolvable official host falls back to the mirror url`() {
        // .invalid is guaranteed by RFC 2606 to never resolve, so this reproduces the exact
        // UnknownHostException users saw, without touching the network.
        val unreachable = "https://resources.download.minecraft.net.invalid/ab/cdef"
        var thrown: Throwable? = null
        try {
            DownloadMirror.downloadStringMirrored(DownloadMirror.DOWNLOAD_CLASS_ASSETS, unreachable)
        } catch (e: Throwable) {
            thrown = e
        }
        assertNotNull("both the official host and the mirror are unreachable offline", thrown)
        // The important part: the failure is a single IOException naming the official URL, not a
        // raw UnknownHostException escaping from deep inside the download code.
        assertTrue(
            "failure should be an IOException, was ${thrown!!.javaClass.name}: ${thrown.cause}",
            thrown is java.io.IOException
        )
    }

    /** First request stalls past the read timeout; every later request serves a full body. */
    private class StallThenGoodServer : AutoCloseable {
        private val socket = ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val hits = AtomicInteger(0)

        init {
            Thread {
                while (!socket.isClosed) {
                    try {
                        socket.accept().use { client ->
                            val n = hits.incrementAndGet()
                            val head = StringBuilder()
                            val input = client.getInputStream()
                            while (!head.endsWith("\r\n\r\n") && head.length < 8192) {
                                val c = input.read()
                                if (c == -1) break
                                head.append(c.toChar())
                            }
                            val out = client.getOutputStream()
                            if (n == 1) {
                                // Announce a body, then go silent: the exact mid-body stall from
                                // the user's SocketTimeoutException -> "Socket closed" crash.
                                out.write("HTTP/1.1 200 OK\r\nContent-Length: 64\r\nConnection: close\r\n\r\n".toByteArray())
                                out.flush()
                                Thread.sleep(800)
                            } else {
                                val payload = "all-good-bytes".toByteArray()
                                out.write(("HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n").toByteArray())
                                out.write(payload)
                                out.flush()
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }.apply { isDaemon = true }.start()
        }

        fun url(): String = "http://127.0.0.1:${socket.localPort}/file"
        override fun close() = socket.close()
    }

    @Test
    fun `a stalled host is retried by direct callers but failed fast for the mirror layer`() {
        val originalTimeout = UrlManager.getReadTimeoutMs()
        try {
            UrlManager.setReadTimeoutMs(200) // reproduce an 8s/30s stall in milliseconds
            StallThenGoodServer().use { server ->
                // Direct callers (mod installers) have no second source: they must keep retrying
                // and eventually succeed on the second request.
                val retried = File(tempDir, "retried.bin")
                DownloadUtils.downloadFileMonitored(server.url(), retried, ByteArray(1024)) { _, _ -> }
                assertEquals("all-good-bytes", retried.readText())
                assertTrue("direct caller should have retried, hits=${server.hits.get()}", server.hits.get() >= 2)
            }

            // DownloadMirror has a fallback: one stalled request must be enough to hand the
            // failure back immediately, not burn three read timeouts per file. Fresh server so
            // its first (stalling) request is the one under test.
            StallThenGoodServer().use { server ->
                val fast = File(tempDir, "fast.bin")
                var thrown: Throwable? = null
                try {
                    DownloadUtils.downloadFileMonitored(server.url(), fast, ByteArray(1024), { _, _ -> }, true)
                } catch (e: Throwable) {
                    thrown = e
                }
                assertNotNull("fail-fast must report the stall", thrown)
                assertFalse("fail-fast must not leave a partial file", fast.exists())
                assertEquals("fail-fast must not retry the same host, hits=${server.hits.get()}", 1, server.hits.get())
            }
        } finally {
            UrlManager.setReadTimeoutMs(originalTimeout)
        }
    }
}
