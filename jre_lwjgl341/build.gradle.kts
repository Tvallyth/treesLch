plugins {
    java
}

// LWJGL 3.4.1 hybrid component for SDL-required Minecraft versions (26.3+).
// Adapted from Zalith Launcher 2 LWJGL/3.4.1 (GPL-3.0-or-later); LWJGL itself
// is BSD-3-Clause. Merged modules (glfw/sdl/opengl + Tree/Zalith source
// overrides) ship as one jar; the remaining modules ship as separate jars.
val lwjglVersion = "3.4.1"
group = "org.lwjgl"

configurations {
    create("lwjglModules") {
        isCanBeResolved = true
    }
}

dependencies {
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
    add("lwjglModules", fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar"))))
}

tasks.jar {
    inputs.files(configurations["lwjglModules"])

    val excludedModules = arrayOf(
        "lwjgl.jar",
        "jspecify.jar",
        "lwjgl-freetype.jar",
        "lwjgl-nanovg.jar",
        "lwjgl-openal.jar",
        "lwjgl-stb.jar",
        "lwjgl-tinyfd.jar",
        "lwjgl-shaderc.jar",
        "lwjgl-spvc.jar",
        "lwjgl-vma.jar",
        "lwjgl-vulkan.jar",
        "lwjgl-spng.jar"
    )

    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    archiveBaseName.set("lwjgl-${lwjglVersion}-merged-modules")
    destinationDirectory.set(file("../TreeLauncher/src/main/assets/components/lwjgl341/"))

    from({
        val includedModules = configurations["lwjglModules"].filter { dep ->
            !excludedModules.any { it == dep.name }
        }
        includedModules.map {
            println("Merging LWJGL $lwjglVersion module: ${it.name}")
            if (it.isDirectory) it else zipTree(it)
        }
    })

    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true

    doLast {
        val excludedModulesFileList = excludedModules.flatMap { fileName ->
            configurations["lwjglModules"].filter { it.name == fileName }
        }
        copy {
            from(excludedModulesFileList)
            into(archiveFile.get().asFile.parentFile)
        }
        val versionFile = file("../TreeLauncher/src/main/assets/components/lwjgl341/version")
        versionFile.writeText("3.4.1-sdl-" + System.currentTimeMillis().toString())
    }
    outputs.files(excludedModules.map { path -> File(destinationDirectory.get().asFile, path) })
    exclude("net/java/openjdk/cacio/ctc/**")
    manifest {
        attributes("Manifest-Version" to lwjglVersion)
        attributes("Automatic-Module-Name" to "org.lwjgl")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}
