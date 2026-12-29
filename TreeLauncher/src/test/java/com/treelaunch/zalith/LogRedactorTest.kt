package com.treelaunch.zalith

import net.kdt.pojavlaunch.utils.LogRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Stage-1: credentials must never reach the shared launcher log. */
class LogRedactorTest {
    private val secret = "s3cr3t-token-value-1234567890"

    @Test
    fun accessTokenEqualsFormIsMasked() {
        val out = LogRedactor.redact("--accessToken=$secret")
        assertFalse(out.contains(secret))
        assertEquals("--accessToken=***", out)
    }

    @Test
    fun accessTokenSpellingVariantsAreMasked() {
        for (arg in listOf(
            "--access-token=$secret",
            "--access_token=$secret",
            "--ACCESSTOKEN=$secret",
            "accessToken: $secret",
            "--auth_session=$secret",
            "--sessionId=$secret",
            "-Dauth.access.token=$secret",
            "--password=$secret",
            "--client-secret=$secret",
            "--api-key=$secret",
            "refresh_token=$secret"
        )) {
            val out = LogRedactor.redact(arg)
            assertFalse("leaked in <$arg> -> <$out>", out.contains(secret))
        }
    }

    @Test
    fun spaceSeparatedTokenValueIsDropped() {
        assertEquals("--accessToken", LogRedactor.redactArg(null, "--accessToken"))
        assertNull(LogRedactor.redactArg("--accessToken", secret))
        assertNull(LogRedactor.redactArg("--access-token", secret))
        assertNull(LogRedactor.redactArg("--password", secret))
        // Non-sensitive neighbours stay visible for debugging.
        assertEquals("Steve", LogRedactor.redactArg("--username", "Steve"))
        assertEquals("--username", LogRedactor.redactArg(null, "--username"))
    }

    @Test
    fun envValuesAreMaskedByKey() {
        assertEquals("***", LogRedactor.maskEnvValue("ACCESS_TOKEN", secret))
        assertEquals("***", LogRedactor.maskEnvValue("my_password", secret))
        assertEquals("***", LogRedactor.maskEnvValue("POJAV_API_KEY", secret))
        assertEquals("/data/libGL.so", LogRedactor.maskEnvValue("LIBGL_PATH", "/data/libGL.so"))
        assertFalse(LogRedactor.maskEnvValue("CUSTOM", "token=$secret").contains(secret))
    }

    @Test
    fun bearerAndJwtAreMasked() {
        assertFalse(LogRedactor.redact("Authorization: Bearer $secret").contains(secret))
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturepart"
        assertFalse(LogRedactor.redact("token is $jwt ok").contains(jwt))
    }

    @Test
    fun jsonBasicUrlAndEmptyEqualsVariantsAreMasked() {
        assertFalse(LogRedactor.redact("{\"accessToken\":\"$secret\"}").contains(secret))
        assertFalse(LogRedactor.redact("Authorization: Basic $secret").contains(secret))
        assertFalse(LogRedactor.redact("https://user:$secret@example.com/x").contains(secret))
        assertNull(LogRedactor.redactArg("--accessToken=", secret))
        assertFalse(LogRedactor.redact("--accessToken='$secret'").contains(secret))
    }

    @Test
    fun ordinaryArgsSurvive() {
        val args = "-Xmx2048M --username Steve --version 1.21.3 --gameDir /data/games"
        assertEquals(args, LogRedactor.redact(args))
    }
}
