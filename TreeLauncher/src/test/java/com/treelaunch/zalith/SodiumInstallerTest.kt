package com.treelaunch.zalith

import com.treelaunch.zalith.tengine.SodiumInstaller
import com.treelaunch.zalith.tengine.TEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SodiumInstallerTest {
    private fun target(
        mc: String = "1.21.1",
        loader: String = "Fabric",
        renderer: String = TEngine.BUILTIN_UNIQUE_ID
    ) = SodiumInstaller.Target(mc, loader, renderer, File("/tmp/mods"))

    @Test fun eligibilityMatrix() {
        assertEquals(
            SodiumInstaller.Blocker.NONE,
            SodiumInstaller.blocker(target(), emptyList())
        )
        assertEquals(
            SodiumInstaller.Blocker.NONE,
            SodiumInstaller.blocker(
                target(loader = "NeoForge", renderer = TEngine.MOBILEGLUES_PACKAGE),
                emptyList()
            )
        )
        assertEquals(
            SodiumInstaller.Blocker.UNSUPPORTED_LOADER,
            SodiumInstaller.blocker(target(loader = "Forge"), emptyList())
        )
        assertEquals(
            SodiumInstaller.Blocker.UNSUPPORTED_LOADER,
            SodiumInstaller.blocker(target(loader = ""), emptyList())
        )
        assertEquals(
            SodiumInstaller.Blocker.NONE,
            SodiumInstaller.blocker(target(mc = "1.20.6", loader = "Quilt"), emptyList())
        )
        assertEquals(
            SodiumInstaller.Blocker.QUILT_TOO_NEW,
            SodiumInstaller.blocker(target(mc = "1.21.1", loader = "Quilt"), emptyList())
        )
        assertEquals(
            SodiumInstaller.Blocker.RENDERER_NOT_MOBILEGLUES,
            SodiumInstaller.blocker(target(renderer = "gl4es"), emptyList())
        )
        assertEquals(
            SodiumInstaller.Blocker.CONFLICT,
            SodiumInstaller.blocker(target(), listOf("OptiFine.jar"))
        )
        assertEquals(
            SodiumInstaller.Blocker.NO_VERSION_INFO,
            SodiumInstaller.blocker(null, emptyList())
        )
        assertEquals(
            SodiumInstaller.Blocker.NO_VERSION_INFO,
            SodiumInstaller.blocker(target(mc = ""), emptyList())
        )
    }

    @Test fun scanDetectsSodiumAndConflictsOnlyWhenEnabled() {
        val (enabled, disabled, conflicts) = SodiumInstaller.scanNames(
            listOf(
                "sodium-fabric-0.6.13+mc1.21.1.jar",
                "sodium-extra-fabric.jar",
                "reeses-sodium-options.jar",
                "OptiFine_1.21.jar.disabled",
                "vulkanmod-0.5.jar",
                "embeddium.jar.disabled",
                "fabric-api.jar"
            )
        )
        assertEquals("sodium-fabric-0.6.13+mc1.21.1.jar", enabled)
        assertNull(disabled)
        assertEquals(listOf("vulkanmod-0.5.jar"), conflicts)

        val (_, disabledOnly, noConflicts) = SodiumInstaller.scanNames(
            listOf("sodium-neoforge.jar.disabled", "optifine.jar.disabled")
        )
        assertEquals("sodium-neoforge.jar.disabled", disabledOnly)
        assertTrue(noConflicts.isEmpty())
    }

    @Test fun selectReleaseRequiresExactMatchReleaseCdnAndSha512() {
        val sha = "a".repeat(128)
        val json = """
        [
          {"version_number":"beta","version_type":"beta","loaders":["fabric"],
           "game_versions":["1.21.1"],
           "files":[{"primary":true,"filename":"sodium-beta.jar",
                     "url":"https://cdn.modrinth.com/data/AANobbMI/beta.jar",
                     "hashes":{"sha512":"$sha"}}]},
          {"version_number":"wrong-mc","version_type":"release","loaders":["fabric"],
           "game_versions":["1.20.1"],
           "files":[{"primary":true,"filename":"sodium-old.jar",
                     "url":"https://cdn.modrinth.com/data/AANobbMI/old.jar",
                     "hashes":{"sha512":"$sha"}}]},
          {"version_number":"mc1.21.1-0.6.13-fabric","version_type":"release",
           "loaders":["fabric"],"game_versions":["1.21.1"],
           "files":[{"primary":false,"filename":"sources.jar",
                     "url":"https://cdn.modrinth.com/data/AANobbMI/sources.jar",
                     "hashes":{"sha512":"${"b".repeat(128)}"}},
                    {"primary":true,"filename":"sodium-fabric-0.6.13.jar",
                     "url":"https://cdn.modrinth.com/data/AANobbMI/sodium.jar",
                     "hashes":{"sha512":"$sha"}}]}
        ]
        """.trimIndent()
        val selected = SodiumInstaller.selectRelease(json, "1.21.1", "fabric")
        assertNotNull(selected)
        assertEquals("sodium-fabric-0.6.13.jar", selected!!.filename)
        assertEquals(sha, selected.sha512)
        assertNull(SodiumInstaller.selectRelease(json, "1.21.1", "neoforge"))
        assertNull(SodiumInstaller.selectRelease("not json", "1.21.1", "fabric"))

        val evil = json.replace("cdn.modrinth.com", "evil.example.com")
        assertNull(SodiumInstaller.selectRelease(evil, "1.21.1", "fabric"))
        val noHash = json.replace(sha, "xyz")
        assertNull(SodiumInstaller.selectRelease(noHash, "1.21.1", "fabric"))
    }

    @Test fun toggleRenamesWithoutOverwrite() {
        val dir = Files.createTempDirectory("sodium-toggle").toFile()
        val jar = File(dir, "sodium-fabric.jar").apply { writeText("jar") }
        val disabled = SodiumInstaller.setEnabled(jar, false)
        assertEquals("sodium-fabric.jar.disabled", disabled.name)
        assertTrue(disabled.isFile)
        val enabled = SodiumInstaller.setEnabled(disabled, true)
        assertEquals("sodium-fabric.jar", enabled.name)
        File(dir, "sodium-fabric.jar.disabled").writeText("other")
        assertThrows(IllegalStateException::class.java) {
            SodiumInstaller.setEnabled(enabled, false)
        }
    }

    @Test fun sha512Helper() {
        // SHA-512 of empty input, well-known constant.
        assertEquals(
            "cf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce" +
                "47d0d13c5d85f2b0ff8318d2877eec2f63b931bd47417a81a538327af927da3e",
            SodiumInstaller.sha512Hex(ByteArray(0))
        )
    }
}
