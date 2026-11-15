package com.treelaunch.zalith

import com.treelaunch.zalith.launch.launchMainClassArgs
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class LaunchArgsHardeningTest {
    @Test
    fun missingMainClassIsRejectedAsMalformedMetadata() {
        listOf(null, "", " ").forEach { mainClass ->
            try {
                launchMainClassArgs(mainClass, 17)
                fail("Expected missing mainClass to be rejected")
            } catch (expected: IllegalArgumentException) {
                assertEquals("Version metadata is missing mainClass", expected.message)
            }
        }
    }

    @Test
    fun dotlessMainClassIsKeptWithoutJavaModuleExport() {
        assertEquals(listOf("Main"), launchMainClassArgs("Main", 17))
    }

    @Test
    fun qualifiedMainClassAddsModuleExportOnlyForJavaNineAndLater() {
        assertEquals(
            listOf("--add-exports", "net.minecraft.client/net.minecraft.client=ALL-UNNAMED", "net.minecraft.client.Main"),
            launchMainClassArgs("net.minecraft.client.Main", 17)
        )
        assertEquals(
            listOf("net.minecraft.client.Main"),
            launchMainClassArgs("net.minecraft.client.Main", 8)
        )
    }
}
