package com.treelaunch.zalith

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Stage-1 foundation guards, in the same source-check style as the existing
 * regression tests: these behaviours span Android lifecycle/threads and
 * cannot run on the JVM, so the test pins the wiring that implements them.
 */
class FoundationStage1Test {
    private fun source(path: String): String = File("src/main/java/$path").readText()

    @Test
    fun resumeNeverScansPluginsSynchronouslyOrInGameProcess() {
        val base = source("com/treelaunch/zalith/ui/activity/BaseActivity.java")
        assertTrue(base.contains("if (PluginLoader.isLauncherProcess())"))
        assertTrue(base.contains("AccountsManager.INSTANCE.reloadAsync()"))
        assertFalse(base.contains("AccountsManager.INSTANCE.reload();"))

        val loader = source("com/treelaunch/zalith/plugins/PluginLoader.kt")
        assertTrue(loader.contains("newSingleThreadExecutor"))
        assertTrue(loader.contains("pendingForce"))
        assertTrue(loader.contains("lastSignature"))
        assertTrue(loader.contains("fun awaitLoaded"))
        assertTrue(loader.contains("endsWith(\":game\")"))
    }

    @Test
    fun rendererFallbackIsLoudNotSilent() {
        val renderers = source("com/treelaunch/zalith/renderer/Renderers.kt")
        assertTrue(renderers.contains("lastFallback"))
        assertTrue(renderers.contains("WARNING: selected renderer"))
        val launch = source("com/treelaunch/zalith/launch/LaunchGame.kt")
        assertTrue(launch.contains("PluginLoader.awaitLoaded()"))
        assertTrue(launch.contains("renderer_fallback_warning"))
        assertTrue(launch.contains("Toast.LENGTH_LONG"))
        val main = source("net/kdt/pojavlaunch/MainActivity.java")
        assertTrue(main.contains("renderer_fallback_warning"))
    }

    @Test
    fun versionSelectionIsAtomicSnapshot() {
        val versions = source("com/treelaunch/zalith/feature/version/VersionsManager.kt")
        assertTrue(versions.contains("private data class Snapshot"))
        assertTrue(versions.contains("@Volatile\n    private var snapshot"))
        assertTrue(versions.contains("val current = snapshot"))
        assertFalse(versions.contains("versions.clear()"))
    }

    @Test
    fun unknownAccountTypeAlwaysCallsErrorCallback() {
        val accounts = source("com/treelaunch/zalith/feature/accounts/AccountsManager.kt")
        assertTrue(accounts.contains("Unknown account type"))
        assertTrue(accounts.contains("errorListener1.onLoginError(error)"))
    }

    @Test
    fun logPathsRedactCredentials() {
        val jre = source("net/kdt/pojavlaunch/utils/JREUtils.java")
        assertTrue(jre.contains("LogRedactor.maskEnvValue"))
        assertTrue(jre.contains("LogRedactor.redactArg"))
        assertFalse(jre.contains("env.getKey() + \"=\" + env.getValue()"))
        assertFalse(jre.contains("Logger.appendToLog(\"JVMArg: \" + arg)"))
    }
}
