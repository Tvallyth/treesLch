package com.treelaunch.zalith

import com.treelaunch.zalith.utils.DownloadHealth
import com.treelaunch.zalith.utils.MetadataPathGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Regression tests for the critical files found in the 0.12.25 scan. */
class CriticalFixRegressionTest {
    @get:Rule
    val temp = TemporaryFolder()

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
        assertTrue(MetadataPathGuard.isSafeName("my..layout"))
        MetadataPathGuard.requireSafeName("1.20.1", "asset index name")
        MetadataPathGuard.requireSafeName("my..layout", "control layout name")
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

    @Test
    fun relativeAssetPathsWithSubdirectoriesAreAllowed() {
        val base = temp.newFolder("assets")
        val resolved = MetadataPathGuard.resolveUnder(base, "icons/icon_128x128.png", "asset name")
        assertTrue(resolved.path.startsWith(base.canonicalPath + File.separator))
        assertTrue(MetadataPathGuard.isSafeRelativePath("icons/icon_128x128.png"))
        assertTrue(MetadataPathGuard.isSafeRelativePath("minecraft/sounds/step/stone.ogg"))
    }

    @Test
    fun relativeAssetPathCannotEscapeTheBase() {
        val base = temp.newFolder("assets")
        for (bad in listOf("../secret", "icons/../../secret", "/etc/passwd", "..\\secret")) {
            assertFalse("must reject <$bad>", MetadataPathGuard.isSafeRelativePath(bad))
            try {
                MetadataPathGuard.resolveUnder(base, bad, "asset name")
                fail("expected IOException for <$bad>")
            } catch (_: IOException) {
                // expected
            }
        }
    }

    @Test
    fun truncatedStreamIsRecognisedAsRetryableHostFailure() {
        assertTrue(DownloadHealth.isTruncated(
            java.net.ProtocolException("unexpected end of stream")))
        assertTrue(DownloadHealth.isTruncated(
            IOException("Incomplete download: received 10 of 20 bytes")))
        assertFalse(DownloadHealth.isTruncated(IOException("Server returned HTTP 404")))
    }

    @Test
    fun storedAuthServerUrlsAreForcedToHttps() {
        assertEquals("https://ely.by/api/authlib-injector/",
            com.treelaunch.zalith.feature.accounts.AccountUtils.normalizeServerUrl("http://ely.by/api/authlib-injector/"))
        assertEquals("https://example.com/",
            com.treelaunch.zalith.feature.accounts.AccountUtils.normalizeServerUrl("https://example.com/"))
    }

    @Test
    fun shareUriMustUseFileProviderForCache() {
        val paths = File("src/main/res/xml/provider_paths.xml").readText()
        assertTrue(paths.contains("<external-cache-path"))
        assertTrue(paths.contains("<cache-path"))
        val share = File("src/main/java/com/treelaunch/zalith/utils/file/FileTools.kt").readText()
        assertTrue(share.contains("FileProvider.getUriForFile"))
    }
}
