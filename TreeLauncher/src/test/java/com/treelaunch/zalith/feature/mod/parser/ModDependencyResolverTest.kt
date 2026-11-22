package com.treelaunch.zalith.feature.mod.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModDependencyResolverTest {
    @JvmField
    @Rule
    val temp = TemporaryFolder()

    private fun mod(id: String, name: String, vararg depends: String): ModInfo {
        val m = ModInfo(id, "1.0", name, "", emptyArray())
        m.file = File("$id.jar")
        m.depends = arrayOf(*depends)
        return m
    }

    private fun realMod(folder: File, id: String, name: String): ModInfo {
        val file = File(folder, "$id.jar")
        file.writeText("jar")
        val m = mod(id, name)
        m.file = file
        return m
    }

    @Test
    fun missingDependencyIsReported() {
        val mods = listOf(mod("letmedespawn", "Let Me Despawn", "fabric-api", "cloth-config"))
        val issues = ModDependencyResolver.findIssues(mods)
        assertEquals(1, issues.size)
        assertTrue(issues[0].message.contains("fabric-api"))
        assertTrue(issues[0].message.contains("cloth-config"))
    }

    @Test
    fun satisfiedDependencyIsNotReported() {
        val mods = listOf(
            mod("fabric-api", "Fabric API"),
            mod("sodium", "Sodium", "fabric-api")
        )
        assertTrue(ModDependencyResolver.findIssues(mods).isEmpty())
    }

    @Test
    fun loaderProvidedIdsAreIgnored() {
        val mods = listOf(mod("sodium", "Sodium", "minecraft", "fabricloader", "java"))
        assertTrue(ModDependencyResolver.findIssues(mods).isEmpty())
    }

    @Test
    fun duplicateModIdIsReported() {
        val mods = listOf(mod("sodium", "Sodium"), mod("sodium", "Sodium Copy"))
        val issues = ModDependencyResolver.findIssues(mods)
        assertEquals(1, issues.size)
        assertTrue(issues[0].message.contains("Duplicate"))
    }

    @Test
    fun incompatiblePairIsReported() {
        val mods = listOf(mod("sodium", "Sodium"), mod("embeddium", "Embeddium"))
        val issues = ModDependencyResolver.findConflicts(mods)
        assertEquals(1, issues.size)
        assertTrue(issues[0].message.contains("Keep 'sodium'"))
    }

    @Test
    fun autoResolveMovesLoserWithoutDeleting() {
        val folder = temp.newFolder("mods")
        val sodium = realMod(folder, "sodium", "Sodium")
        val embeddium = realMod(folder, "embeddium", "Embeddium")
        val moved = ModDependencyResolver.autoResolve(listOf(sodium, embeddium))
        assertEquals(listOf("embeddium.jar"), moved)
        assertFalse(File(folder, "embeddium.jar").exists())
        assertTrue(File(File(folder, ".treelauncher-disabled"), "embeddium.jar").isFile)
        assertTrue(File(folder, "sodium.jar").isFile)
    }
}
