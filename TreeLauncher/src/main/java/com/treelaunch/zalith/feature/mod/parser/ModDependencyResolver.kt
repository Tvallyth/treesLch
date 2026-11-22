package com.treelaunch.zalith.feature.mod.parser

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Resolves mod dependencies, detects duplicate mod ids and known incompatible mod pairs.
 * Loader-provided ids (minecraft/java/fabricloader/etc.) are treated as always satisfied.
 *
 * autoResolve() never deletes a jar: conflicting jars are moved into
 * <mods>/.treelauncher-disabled/ so the change is fully reversible.
 */
object ModDependencyResolver {
    private val PROVIDED = setOf(
        "minecraft", "java", "fabricloader", "fabric-loader", "quilt_loader",
        "quilted_fabric_api", "forge", "neoforge", "FML", "modloader"
    )

    private data class ConflictRule(val first: String, val second: String, val keep: String) {
        val lose: String = if (keep.equals(first, true)) second else first
    }

    private val CONFLICTS = listOf(
        ConflictRule("sodium", "embeddium", "sodium"),
        ConflictRule("sodium", "optifabric", "sodium"),
        ConflictRule("sodium", "optifine", "sodium"),
        ConflictRule("iris", "optifabric", "iris"),
        ConflictRule("rubidium", "embeddium", "rubidium"),
        ConflictRule("rubidium", "sodium", "sodium")
    )

    data class Issue(val modName: String, val message: String)

    fun findIssues(mods: List<ModInfo>): List<Issue> {
        val issues = mutableListOf<Issue>()
        val installed = mods.map { it.id }.toSet()

        // Duplicate ids: two jars claiming the same mod id will crash Fabric/Forge loaders.
        mods.groupBy { it.id }
            .filter { it.value.size > 1 && it.key !in PROVIDED }
            .forEach { (id, group) ->
                issues.add(Issue(group.first().name,
                    "Duplicate mod id '$id' in: ${group.joinToString { it.file.name }}. Remove all but one."))
            }

        // Missing mandatory dependencies.
        val missingByMod = linkedMapOf<String, MutableSet<String>>()
        mods.forEach { mod ->
            mod.depends.forEach { dep ->
                if (dep !in PROVIDED && dep !in installed) {
                    missingByMod.getOrPut(mod.name) { linkedSetOf() }.add(dep)
                }
            }
        }
        missingByMod.forEach { (name, deps) ->
            issues.add(Issue(name,
                "'$name' requires missing mod(s): ${deps.joinToString()}. Install them or remove this mod."))
        }

        issues.addAll(findConflicts(mods))
        return issues
    }

    /** Known pairs that crash or double-apply the same rendering optimization. */
    fun findConflicts(mods: List<ModInfo>): List<Issue> {
        val installed = mods.map { it.id.lowercase() }.toSet()
        return CONFLICTS.filter { rule ->
            installed.contains(rule.first.lowercase()) && installed.contains(rule.second.lowercase())
        }.map { rule ->
            val conflicting = mods.filter {
                it.id.equals(rule.first, true) || it.id.equals(rule.second, true)
            }
            Issue(
                conflicting.firstOrNull()?.name ?: rule.first,
                "Incompatible mods '${rule.first}' and '${rule.second}' are both installed " +
                    "(${conflicting.joinToString { it.file.name }}). Keep '${rule.keep}'."
            )
        }
    }

    /**
     * Moves the losing jar of every known conflict into a disabled folder.
     * Returns the file names that were moved. Nothing is deleted.
     */
    fun autoResolve(mods: List<ModInfo>): List<String> {
        val installed = mods.map { it.id.lowercase() }.toSet()
        val loserIds = CONFLICTS.filter { rule ->
            installed.contains(rule.first.lowercase()) && installed.contains(rule.second.lowercase())
        }.map { it.lose.lowercase() }.toSet()
        if (loserIds.isEmpty()) return emptyList()

        val modsDir = mods.firstNotNullOfOrNull { it.file?.parentFile } ?: return emptyList()
        val disabledDir = File(modsDir, ".treelauncher-disabled")
        val moved = mutableListOf<String>()
        mods.filter { it.id.lowercase() in loserIds }.forEach { mod ->
            val src = mod.file ?: return@forEach
            if (!src.isFile) return@forEach
            var dst = File(disabledDir, src.name)
            if (dst.exists()) dst = File(disabledDir, "${src.name}.${System.currentTimeMillis()}")
            runCatching {
                disabledDir.mkdirs()
                Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
                moved.add(src.name)
            }
        }
        return moved
    }
}
