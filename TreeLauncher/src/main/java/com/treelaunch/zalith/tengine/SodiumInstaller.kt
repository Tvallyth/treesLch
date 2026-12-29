package com.treelaunch.zalith.tengine

import com.google.gson.JsonParser
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Opt-in Sodium install for the selected instance.
 *
 * Sodium is NOT bundled and never installed by default: it is licensed
 * under PolyForm Shield (noncompete), so Tree Launcher only downloads it
 * from the official Modrinth project (AANobbMI) after an explicit user tap,
 * verifies the published SHA-512, and places it in that instance's mods
 * folder where it can be disabled again (.jar.disabled).
 */
object SodiumInstaller {
    const val PROJECT_ID = "AANobbMI"
    private const val API_BASE = "https://api.modrinth.com/v2"
    private const val USER_AGENT = "Tvallyth/TreeLauncher (TEngine Sodium opt-in)"
    private const val MAX_JAR_BYTES = 64L * 1024 * 1024
    private const val MAX_API_BYTES = 4 * 1024 * 1024

    enum class Blocker {
        NONE, NO_VERSION_INFO, UNSUPPORTED_LOADER, QUILT_TOO_NEW,
        RENDERER_NOT_MOBILEGLUES, CONFLICT
    }

    data class Target(
        val minecraftVersion: String,
        val loaderName: String,
        val rendererId: String,
        val modsDir: File
    )

    data class Scan(
        val enabledSodium: File?,
        val disabledSodium: File?,
        val conflicts: List<String>
    )

    data class ReleaseFile(
        val versionNumber: String,
        val filename: String,
        val url: String,
        val sha512: String
    )

    /** Modrinth loader slug for a launcher loader name, or null if unsupported. */
    fun loaderSlug(loaderName: String?): String? = when (loaderName?.trim()?.lowercase()) {
        "fabric" -> "fabric"
        "neoforge" -> "neoforge"
        "quilt" -> "quilt"
        else -> null // Forge has no Sodium build; OptiFine/vanilla neither.
    }

    fun isMobileGluesRenderer(rendererId: String?): Boolean =
        rendererId == TEngine.BUILTIN_UNIQUE_ID || rendererId == TEngine.MOBILEGLUES_PACKAGE

    /** Quilt Sodium builds stop at Minecraft 1.20.6. */
    fun quiltSupported(minecraftVersion: String): Boolean =
        compareVersions(minecraftVersion, "1.20.6") <= 0

    internal fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrNull(i) ?: 0) - (pb.getOrNull(i) ?: 0)
            if (d != 0) return d
        }
        return 0
    }

    fun blocker(target: Target?, conflicts: List<String>): Blocker = when {
        target == null || target.minecraftVersion.isBlank() -> Blocker.NO_VERSION_INFO
        loaderSlug(target.loaderName) == null -> Blocker.UNSUPPORTED_LOADER
        loaderSlug(target.loaderName) == "quilt" && !quiltSupported(target.minecraftVersion) ->
            Blocker.QUILT_TOO_NEW
        !isMobileGluesRenderer(target.rendererId) -> Blocker.RENDERER_NOT_MOBILEGLUES
        conflicts.isNotEmpty() -> Blocker.CONFLICT
        else -> Blocker.NONE
    }

    private val sodiumName = Regex("""^sodium[-_].*\.jar(\.disabled)?$""", RegexOption.IGNORE_CASE)
    private val conflictNames = listOf("optifine", "vulkanmod", "embeddium")

    /** Pure filename scan (unit-testable); only the mods folder top level. */
    fun scanNames(names: List<String>): Triple<String?, String?, List<String>> {
        var enabled: String? = null
        var disabled: String? = null
        val conflicts = mutableListOf<String>()
        for (name in names) {
            val lower = name.lowercase()
            val isJar = lower.endsWith(".jar")
            val isDisabledJar = lower.endsWith(".jar.disabled")
            if (!isJar && !isDisabledJar) continue
            if (sodiumName.matches(name) && !lower.startsWith("sodium-extra")) {
                if (isJar && enabled == null) enabled = name
                if (isDisabledJar && disabled == null) disabled = name
                continue
            }
            // A disabled conflicting mod cannot conflict.
            if (isJar && conflictNames.any { it in lower }) conflicts.add(name)
        }
        return Triple(enabled, disabled, conflicts)
    }

    fun scan(modsDir: File): Scan {
        val names = runCatching {
            modsDir.listFiles()?.filter { it.isFile }?.map { it.name } ?: emptyList()
        }.getOrDefault(emptyList())
        val (enabled, disabled, conflicts) = scanNames(names)
        return Scan(
            enabled?.let { File(modsDir, it) },
            disabled?.let { File(modsDir, it) },
            conflicts
        )
    }

    /**
     * Pick the newest release build matching exact Minecraft version + loader
     * from a Modrinth `/project/{id}/version` response. Pure and testable:
     * beta/alpha, wrong loader/version, non-CDN URLs, unsafe filenames and
     * missing SHA-512 are all rejected.
     */
    fun selectRelease(json: String, minecraftVersion: String, loaderSlug: String): ReleaseFile? {
        val array = runCatching { JsonParser.parseString(json).asJsonArray }.getOrNull()
            ?: return null
        for (element in array) {
            val version = runCatching { element.asJsonObject }.getOrNull() ?: continue
            if (version.get("version_type")?.asString != "release") continue
            val loaders = version.getAsJsonArray("loaders")?.mapNotNull {
                runCatching { it.asString }.getOrNull()
            } ?: continue
            if (loaderSlug !in loaders) continue
            val gameVersions = version.getAsJsonArray("game_versions")?.mapNotNull {
                runCatching { it.asString }.getOrNull()
            } ?: continue
            if (minecraftVersion !in gameVersions) continue
            val files = version.getAsJsonArray("files") ?: continue
            val file = files.mapNotNull { runCatching { it.asJsonObject }.getOrNull() }
                .firstOrNull { it.get("primary")?.asBoolean == true }
                ?: files.mapNotNull { runCatching { it.asJsonObject }.getOrNull() }.firstOrNull()
                ?: continue
            val filename = file.get("filename")?.asString ?: continue
            if (!filename.endsWith(".jar") || filename.contains('/') ||
                filename.contains('\\') || filename.contains("..")
            ) continue
            val url = file.get("url")?.asString ?: continue
            val parsed = runCatching { URL(url) }.getOrNull() ?: continue
            if (parsed.protocol != "https" || parsed.host != "cdn.modrinth.com") continue
            val sha512 = file.getAsJsonObject("hashes")?.get("sha512")?.asString
                ?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{128}")) } ?: continue
            return ReleaseFile(
                version.get("version_number")?.asString ?: filename,
                filename, url, sha512
            )
        }
        return null
    }

    fun sha512Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-512").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /**
     * Download + verify + atomically place Sodium. Blocking; call off the
     * main thread. Never overwrites an existing file.
     */
    fun install(target: Target): ReleaseFile {
        val slug = loaderSlug(target.loaderName)
            ?: throw IllegalStateException("Unsupported loader: ${target.loaderName}")
        val query = "loaders=" + URLEncoder.encode("[\"$slug\"]", "UTF-8") +
            "&game_versions=" + URLEncoder.encode("[\"${target.minecraftVersion}\"]", "UTF-8")
        val json = httpGetText("$API_BASE/project/$PROJECT_ID/version?$query")
        val release = selectRelease(json, target.minecraftVersion, slug)
            ?: throw IllegalStateException(
                "No Sodium release for Minecraft ${target.minecraftVersion} ($slug) on Modrinth"
            )
        target.modsDir.mkdirs()
        val destination = File(target.modsDir, release.filename)
        check(!destination.exists()) { "${release.filename} already exists" }
        val tmp = File(target.modsDir, release.filename + ".part")
        try {
            downloadVerified(release, tmp)
            try {
                Files.move(tmp.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(tmp.toPath(), destination.toPath())
            }
        } finally {
            runCatching { if (tmp.exists()) tmp.delete() }
        }
        return release
    }

    private fun downloadVerified(release: ReleaseFile, tmp: File) {
        val connection = (URL(release.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", USER_AGENT)
            instanceFollowRedirects = false
        }
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "Download failed: HTTP ${connection.responseCode}"
            }
            val digest = MessageDigest.getInstance("SHA-512")
            var total = 0L
            connection.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        check(total <= MAX_JAR_BYTES) { "Sodium jar unexpectedly large" }
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                    out.flush(); out.fd.sync()
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual == release.sha512) { "SHA-512 mismatch; download discarded" }
        } finally {
            connection.disconnect()
        }
    }

    private fun httpGetText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "Modrinth request failed: HTTP ${connection.responseCode}"
            }
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    check(out.size() <= MAX_API_BYTES) { "Modrinth response too large" }
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    /** Rename sodium.jar <-> sodium.jar.disabled without overwriting. */
    fun setEnabled(file: File, enabled: Boolean): File {
        val target = if (enabled) {
            check(file.name.endsWith(".jar.disabled")) { "Not a disabled mod: ${file.name}" }
            File(file.parentFile, file.name.removeSuffix(".disabled"))
        } else {
            check(file.name.endsWith(".jar")) { "Not an enabled mod: ${file.name}" }
            File(file.parentFile, file.name + ".disabled")
        }
        check(!target.exists()) { "${target.name} already exists" }
        Files.move(file.toPath(), target.toPath())
        return target
    }
}
