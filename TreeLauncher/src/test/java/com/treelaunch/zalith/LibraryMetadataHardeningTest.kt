package com.treelaunch.zalith

import android.app.Application
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.JMinecraftVersionList
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.value.DependentLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import java.io.File
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class LibraryMetadataHardeningTest {
    @Before
    fun setUpLoggingPath() {
        PathManager.DIR_LAUNCHER_LOG = File(System.getProperty("java.io.tmpdir"), "tl-library-hardening-logs").absolutePath
    }

    @Test
    fun preprocessingIgnoresNullOrMalformedLibraryEntries() {
        Tools.preProcessLibraries(arrayOf(null, DependentLibrary().apply { name = null }, DependentLibrary().apply { name = "broken" }, DependentLibrary().apply { name = "group:artifact:version" }, DependentLibrary().apply { name = "net.java.dev.jna:jna:" }))
        Tools.preProcessLibraries(null)
    }

    @Test
    fun preprocessingIgnoresNonNumericSpecialLibraryVersions() {
        Tools.preProcessLibraries(
            arrayOf(
                DependentLibrary().apply { name = "net.java.dev.jna:jna:bad.version" },
                DependentLibrary().apply { name = "com.github.oshi:oshi-core:bad.version" },
                DependentLibrary().apply { name = "org.ow2.asm:asm-all:bad.version" }
            )
        )
    }

    @Test
    fun nullAndNullNamedLibrariesDoNotBreakClasspathGeneration() {
        val version = JMinecraftVersionList.Version().apply {
            libraries = arrayOf(null, DependentLibrary().apply { name = null })
        }

        assertEquals(0, Tools.generateLibClasspath(version).size)
        assertEquals(0, Tools.generateLibClasspath(JMinecraftVersionList.Version().apply { libraries = arrayOf(null) }).size)
        assertEquals(0, Tools.generateLibClasspath(JMinecraftVersionList.Version()).size)
        assertEquals(0, Tools.generateLibClasspath(null).size)
    }

    @Test
    fun nullRulesAndNullRuleEntriesAreSafe() {
        val version = JMinecraftVersionList.Version().apply {
            libraries = arrayOf(DependentLibrary().apply {
                name = "org.example:library:1.0"
                rules = arrayOf(null)
            })
        }

        // A null rule is ignored, so this otherwise valid library remains in the classpath.
        assertEquals(1, Tools.generateLibClasspath(version).size)
    }

    @Test
    fun malformedLibraryNameHasNoArtifactPath() {
        listOf(null, "broken", "group::1.0", "group:artifact:").forEach { name ->
            val library = DependentLibrary().apply { this.name = name }
            assertEquals(null, Tools.artifactToPath(library))
        }
    }

    @Test
    fun rewritesOldSpecialLibraryVersionsAndCreatesArtifactMetadata() {
        val jna = DependentLibrary().apply { name = "net.java.dev.jna:jna:5.12.0" }
        val oshi = DependentLibrary().apply { name = "com.github.oshi:oshi-core:6.2.0" }
        val asm = DependentLibrary().apply { name = "org.ow2.asm:asm-all:4.2.0" }
        val newerJna = DependentLibrary().apply { name = "net.java.dev.jna:jna:6.0.0" }

        Tools.preProcessLibraries(arrayOf(jna, oshi, asm, newerJna))

        assertEquals("net.java.dev.jna:jna:5.13.0", jna.name)
        assertEquals("com.github.oshi:oshi-core:6.3.0", oshi.name)
        assertEquals("org.ow2.asm:asm-all:5.0.4", asm.name)
        assertEquals("net.java.dev.jna:jna:6.0.0", newerJna.name)
        assertNotNull(jna.downloads?.artifact)
        assertNotNull(oshi.downloads?.artifact)
        assertNotNull(asm.downloads?.artifact)
    }
}
