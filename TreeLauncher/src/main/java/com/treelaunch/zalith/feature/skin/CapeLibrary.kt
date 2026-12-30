package com.treelaunch.zalith.feature.skin

import android.graphics.Bitmap
import com.google.gson.reflect.TypeToken
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.utils.AtomicJson
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Stores the capes imported by the user.
 *
 * It follows [SkinLibrary] on purpose: a cape is a PNG inside [libraryDir] and a small JSON
 * index keeps the display name, the date and the account the cape is applied to. Keeping the
 * two libraries symmetric means the screen that shows them can treat them the same way.
 *
 * A cape is *not* a skin: it is the texture the game draws on the back of the player. It is
 * applied by writing `cape.png` next to the skin of the account, which is where the launcher
 * looks for it.
 */
object CapeLibrary {

    private const val INDEX_FILE = "index.json"
    private const val TAG = "CapeLibrary"

    /** File name of the cape of an account, next to its skin. */
    private const val CAPE_FILE = "cape.png"

    data class Entry(
        val id: String? = "",
        var name: String? = "",
        val fileName: String? = "",
        var addedAt: Long = 0L,
        var appliedAccounts: MutableList<String>? = null
    ) {
        fun accounts(): MutableList<String> {
            if (appliedAccounts == null) appliedAccounts = mutableListOf()
            return appliedAccounts!!
        }

        /** The accounts this cape is applied to, as a read-only copy. See [SkinLibrary.Entry]. */
        fun appliedTo(): List<String> = appliedAccounts?.toList() ?: emptyList()
    }

    private val lock = Any()
    private var cache: MutableList<Entry>? = null
    @Volatile
    private var indexReadable = true

    /** False when cape index.json is corrupt; writes are blocked to prevent silent data loss. */
    @JvmStatic
    fun isIndexReadable(): Boolean = indexReadable

    /** Directory that holds the imported capes. */
    val libraryDir: File
        get() = File(PathManager.DIR_USER_SKIN_LIB, "capes")

    /** The cape currently applied to [account], or null. */
    fun capeOf(account: MinecraftAccount): Entry? {
        val uuid = account.uniqueUUID
        synchronized(lock) {
            return entries().firstOrNull { entry ->
                entry.appliedAccounts?.contains(uuid) == true
            }
        }
    }

    fun list(): List<Entry> {
        synchronized(lock) {
            return entries().toList()
        }
    }

    /**
     * Imports a cape.
     *
     * @return the created entry, or null when the file could not be imported
     */
    fun importCape(source: File, displayName: String): Entry? {
        return try {
            if (!source.exists() || !source.isFile) return null
            libraryDir.mkdirs()

            val id = UUID.randomUUID().toString()
            val fileName = "$id.png"
            FileUtils.copyFile(source, File(libraryDir, fileName))

            val entry = Entry(
                id = id,
                name = displayName.ifBlank { source.nameWithoutExtension },
                fileName = fileName,
                addedAt = System.currentTimeMillis()
            )
            synchronized(lock) {
                val current = entries()
                current.add(entry)
                writeIndex(current)
            }
            Logging.i(TAG, "Imported cape '${entry.name}'")
            entry
        } catch (e: Exception) {
            Logging.e(TAG, "Failed to import cape", e)
            null
        }
    }

    /**
     * Applies a cape to an account.
     *
     * The file is copied next to the skin of the account so the game finds it. A cape can only
     * be applied to one account at a time, the same rule [SkinLibrary] uses for skins.
     */
    fun applyToAccount(entry: Entry, account: MinecraftAccount): Boolean {
        val name = entry.fileName
        if (!SkinLibrary.isValidStoredName(name)) return false
        val source = File(libraryDir, name!!)
        if (!source.canonicalFile.path.startsWith(libraryDir.canonicalFile.path + File.separator)) return false
        if (!source.exists()) {
            Logging.e(TAG, "Cape file is missing: ${entry.fileName}")
            return false
        }
        return try {
            val target = capeFile(account)
            target.parentFile?.mkdirs()
            FileUtils.copyFile(source, target)

            synchronized(lock) {
                val current = entries()
                current.forEach { other ->
                    if (other.id != entry.id) other.accounts().remove(account.uniqueUUID)
                }
                if (account.uniqueUUID !in entry.accounts()) {
                    entry.accounts().add(account.uniqueUUID)
                }
                writeIndex(current)
            }
            true
        } catch (e: Exception) {
            Logging.e(TAG, "Failed to apply cape to account", e)
            false
        }
    }

    /** Removes the cape of an account. */
    fun removeFromAccount(account: MinecraftAccount) {
        synchronized(lock) {
            val current = entries()
            current.forEach { it.accounts().remove(account.uniqueUUID) }
            writeIndex(current)
            runCatching { capeFile(account).delete() }
        }
    }

    /**
     * Deletes a cape from the library.
     *
     * The file is also removed from every account it is applied to, otherwise the game would
     * keep drawing a cape whose library entry is gone and the screen would show "no cape".
     */
    fun delete(entry: Entry) {
        synchronized(lock) {
            entry.accounts().toList().filter { SkinLibrary.isValidStoredName(it) }.forEach { uuid ->
                runCatching { File(File(PathManager.DIR_USER_SKIN, uuid), CAPE_FILE).delete() }
            }
            if (SkinLibrary.isValidStoredName(entry.fileName)) {
                runCatching { File(libraryDir, entry.fileName!!).delete() }
            }
            val current = entries()
            current.removeAll { it.id == entry.id }
            writeIndex(current)
            Logging.i(TAG, "Deleted cape '${entry.name}'")
        }
    }

    fun fileOf(entry: Entry): File? {
        val name = entry.fileName
        if (!SkinLibrary.isValidStoredName(name)) return null
        val file = File(libraryDir, name!!)
        if (!file.canonicalFile.path.startsWith(libraryDir.canonicalFile.path + File.separator)) return null
        return if (file.isFile) file else null
    }

    /** The file the game reads the cape of [account] from. */
    fun capeFile(account: MinecraftAccount): File =
        File(File(PathManager.DIR_USER_SKIN, account.uniqueUUID), CAPE_FILE)

    private fun entries(): MutableList<Entry> {
        if (cache == null) cache = readIndex()
        return cache!!
    }

    private fun readIndex(): MutableList<Entry> {
        val index = File(libraryDir, INDEX_FILE)
        if (!index.exists()) {
            indexReadable = true
            return mutableListOf()
        }
        return try {
            val type = object : TypeToken<MutableList<Entry>>() {}.type
            val parsed = Tools.GLOBAL_GSON.fromJson<MutableList<Entry>>(Tools.read(index), type)
            indexReadable = parsed != null
            if (parsed == null) Logging.e(TAG, "Cape index parsed to null; refusing to overwrite it")
            parsed ?: mutableListOf()
        } catch (e: Exception) {
            indexReadable = false
            Logging.e(TAG, "Failed to read the cape index", e)
            AtomicJson.preserveUnreadable(index)
            mutableListOf()
        }
    }

    private fun writeIndex(entries: List<Entry>) {
        if (!indexReadable) {
            Logging.e(TAG, "Cape index is unreadable; refusing to overwrite it to avoid data loss")
            return
        }
        if (!AtomicJson.write(File(libraryDir, INDEX_FILE), Tools.GLOBAL_GSON.toJson(entries))) {
            Logging.e(TAG, "Failed to write the cape index")
        }
    }

    /** True when [bitmap] has the shape of a cape texture. */
    fun isSupportedCape(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return false
        // Modern capes are 64x32, the old ones 22x17. Both are accepted, and any integer
        // multiple of those (HD capes) is accepted too.
        val modern = w % 64 == 0 && h % 32 == 0 && w / 64 == h / 32
        val legacy = w % 22 == 0 && h % 17 == 0 && w / 22 == h / 17
        return modern || legacy
    }
}
