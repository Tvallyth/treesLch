package com.treelaunch.zalith.feature.mod.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModDependencyResolverTest {
    private fun mod(id: String, name: String, vararg depends: String): ModInfo {
        val m = ModInfo(id, "1.0", name, "", emptyArray())
        m.file = File("$id.jar")
        m.depends = arrayOf(*depends)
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
}
