package com.treelaunch.zalith

import android.app.Application
import com.treelaunch.zalith.feature.mod.ModUtils
import com.treelaunch.zalith.feature.mod.models.MCBBSPackMeta
import com.treelaunch.zalith.feature.mod.modpack.install.ModPackUtils
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regression tests for the mod / modpack code paths that used to crash the launcher.
 *
 * Every case here is a bug that was reachable from the user interface:
 *  - enabling a mod whose name does not end with ".jar.disabled" threw
 *    StringIndexOutOfBoundsException from `substring(0, -1)`;
 *  - validating an MCBBS pack with an empty `addons` array read `addons[0]` and threw
 *    ArrayIndexOutOfBoundsException;
 *  - building the LWJGL3 classpath called `setLength(-1)` when no jar was present, which aborted
 *    every launch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ModPackHardeningTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private var originalGameHome: String = ""

    @Before
    fun setUpPaths() {
        originalGameHome = PathManager.DIR_GAME_HOME
    }

    @After
    fun restorePaths() {
        PathManager.DIR_GAME_HOME = originalGameHome
    }

    @Test
    fun enablingRegularJarKeepsItsName() {
        // The mod list allows tapping "enable" on an already enabled mod. The old code assumed the
        // name ended with ".jar.disabled" and crashed when it did not.
        val file = temporaryFolder.newFile("sodium.jar")

        ModUtils.enableMod(file)

        val renamed = temporaryFolder.root.listFiles()!!.map { it.name }
        assertEquals(listOf("sodium.jar"), renamed)
    }

    @Test
    fun enablingDisabledModStripsTheDisabledSuffix() {
        val file = temporaryFolder.newFile("sodium.jar.disabled")

        ModUtils.enableMod(file)

        val renamed = temporaryFolder.root.listFiles()!!.map { it.name }
        assertEquals(listOf("sodium.jar"), renamed)
    }

    @Test
    fun enablingFileThatIsNotAModLeavesItUntouched() {
        // Only "*.jar.disabled" entries are re-enabled. Anything else must be left alone rather
        // than renamed to a surprising name.
        val file = temporaryFolder.newFile("config.disabled")

        ModUtils.enableMod(file)

        assertEquals(listOf("config.disabled"), temporaryFolder.root.listFiles()!!.map { it.name })
    }

    @Test
    fun mcbbsPackWithEmptyAddonsIsRejected() {
        val meta = baseMeta()
        meta.addons = emptyArray()

        // Must return false instead of throwing ArrayIndexOutOfBoundsException.
        assertFalse(ModPackUtils.verifyMCBBSPackMeta(meta))
    }

    @Test
    fun mcbbsPackWithNullAddonsIsRejected() {
        val meta = baseMeta()
        meta.addons = null

        assertFalse(ModPackUtils.verifyMCBBSPackMeta(meta))
    }

    @Test
    fun mcbbsPackWithoutGameAddonIsRejected() {
        val meta = baseMeta()
        meta.addons = arrayOf(addon("forge", "47.2.0"))

        assertFalse(ModPackUtils.verifyMCBBSPackMeta(meta))
    }

    @Test
    fun mcbbsPackWithNullAddonEntryIsRejected() {
        val meta = baseMeta()
        meta.addons = arrayOf(null)

        assertFalse(ModPackUtils.verifyMCBBSPackMeta(meta))
    }

    @Test
    fun mcbbsPackWithNullFileEntryDoesNotCrashValidation() {
        val meta = baseMeta()
        meta.files = arrayOf(null)

        // Detection must not dereference entries; the install loop skips null entries.
        assertTrue(ModPackUtils.verifyMCBBSPackMeta(meta))
    }

    @Test
    fun completeMcbbsPackIsAccepted() {
        val meta = baseMeta()
        meta.addons = arrayOf(addon("game", "1.20.1"), addon("forge", "47.2.0"))

        assertTrue(ModPackUtils.verifyMCBBSPackMeta(meta))
    }

    @Test
    fun lwjgl3ClasspathIsEmptyWhenComponentIsMissing() {
        // The optional LWJGL3 component may be absent after a failed extraction. The classpath
        // must simply be empty instead of throwing and aborting the launch.
        PathManager.DIR_GAME_HOME = temporaryFolder.newFolder("game").absolutePath

        assertEquals("", Tools.getLWJGL3ClassPath())
    }

    @Test
    fun lwjgl3ClasspathIgnoresNonJarFiles() {
        val home = temporaryFolder.newFolder("game")
        val lwjglDir = home.resolve("lwjgl3")
        lwjglDir.mkdirs()
        lwjglDir.resolve("version").writeText("1")
        lwjglDir.resolve("lib.so").writeText("x")
        PathManager.DIR_GAME_HOME = home.absolutePath

        assertEquals("", Tools.getLWJGL3ClassPath())
    }

    @Test
    fun lwjgl3ClasspathJoinsJarsWithoutTrailingSeparator() {
        val home = temporaryFolder.newFolder("game")
        val lwjglDir = home.resolve("lwjgl3")
        lwjglDir.mkdirs()
        lwjglDir.resolve("a.jar").writeText("x")
        lwjglDir.resolve("b.jar").writeText("x")
        PathManager.DIR_GAME_HOME = home.absolutePath

        val classpath = Tools.getLWJGL3ClassPath()

        val classpathEntries = classpath.split(":")
        assertEquals(2, classpathEntries.size)
        assertTrue(classpathEntries.contains(lwjglDir.resolve("a.jar").absolutePath))
        assertTrue(classpathEntries.contains(lwjglDir.resolve("b.jar").absolutePath))
        assertFalse(classpath.endsWith(":"))
    }

    private fun baseMeta(): MCBBSPackMeta = MCBBSPackMeta().apply {
        manifestType = "minecraftModpack"
        manifestVersion = 2
        files = arrayOf(MCBBSPackMeta.MCBBSFile().apply {
            path = "mods/example.jar"
            hash = "0123456789abcdef"
        })
        launchInfo = MCBBSPackMeta.MCBBSLaunchInfo().apply { javaArgument = emptyArray() }
        addons = arrayOf(addon("game", "1.20.1"))
    }

    private fun addon(id: String, version: String): MCBBSPackMeta.MCBBSAddons =
        MCBBSPackMeta.MCBBSAddons().apply {
            this.id = id
            this.version = version
        }
}
