package com.treelaunch.zalith

import com.treelaunch.zalith.utils.DownloadHealth
import com.treelaunch.zalith.utils.MetadataPathGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Regression tests for the critical files found in the 0.12.25 scan. */
class CriticalFixRegressionTest {
    @Test
    fun pathTraversalIsRejected() {
        for (bad in listOf("../secret", "a/b", "a\\b", "..", "")) {
            assertFalse("must reject <$bad>", MetadataPathGuard.isSafeName(bad))
            try {
                MetadataPathGuard.requireSafeName(bad, "asset name")
                fail("expected IOException for <$bad>")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun normalNamesAreAccepted() {
        assertTrue(MetadataPathGuard.isSafeName("1.20.1"))
        assertTrue(MetadataPathGuard.isSafeName("objects"))
        MetadataPathGuard.requireSafeName("1.20.1", "asset index name")
    }

    @Test
    fun missingHttp404DoesNotTripHostHealth() {
        assertTrue(DownloadHealth.isClientError(IOException("Server returned HTTP 404")))
        assertTrue(
            DownloadHealth.isClientError(
                IllegalStateException("wrapper", IOException("Server returned HTTP 404"))
            )
        )
    }

    @Test
    fun retryableFailuresAreStillHostFailures() {
        assertFalse(DownloadHealth.isClientError(IOException("SocketTimeoutException: timeout")))
        assertFalse(DownloadHealth.isClientError(IOException("Server returned HTTP 408")))
        assertFalse(DownloadHealth.isClientError(IOException("Server returned HTTP 429")))
        assertFalse(DownloadHealth.isClientError(null))
    }
}
