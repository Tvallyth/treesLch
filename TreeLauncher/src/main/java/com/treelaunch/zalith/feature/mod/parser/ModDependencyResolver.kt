package com.treelaunch.zalith.feature.mod.parser

/**
 * Resolves mod dependencies and detects duplicate mod ids across the installed mod list.
 * Loader-provided ids (minecraft/java/fabricloader/etc.) are treated as always satisfied.
 */
object ModDependencyResolver {
    private val PROVIDED = setOf(
        "minecraft", "java", "fabricloader", "fabric-loader", "quilt_loader",
        "quilted_fabric_api", "forge", "neoforge", "FML", "modloader"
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
        return issues
    }
}
