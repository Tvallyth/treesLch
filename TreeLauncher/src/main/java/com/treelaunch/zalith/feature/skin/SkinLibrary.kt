package com.treelaunch.zalith.feature.skin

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
 * Stores the skins imported by the user.
 *
 * Every skin is a PNG file inside [PathManager.DIR_USER_SKIN_LIB]; a small JSON index keeps the
 * display name, the creation date and the accounts the skin is currently applied to.
 */
object SkinLibrary {

    private const val INDEX_FILE = "index.json"
    private const val TAG = "SkinLibrary"

    /**
     * A single skin of the library.
     *
     * The fields are nullable on purpose: the index is read with Gson, which does not run the
     * constructor and would leave a missing field as null.
     */
    data class Entry(
        val id: String? = "",
        var name: String? = "",
        val fileName: String? = "",
        var addedAt: Long = 0L,
        var appliedAccounts: MutableList<String>? = null,
        /** The model used in game, either [SkinTexture.MODEL_CLASSIC] or [SkinTexture.MODEL_SLIM]. */
        var model: String? = null
    ) {
        /** The accounts this skin is applied to, never null. */
        fun accounts(): MutableList<String> {
            if (appliedAccounts == null) appliedAccounts = mutableListOf()
            return appliedAccounts!!
        }

        /**
         * The accounts this skin is applied to, as a read-only copy.
         *
         * [accounts] is for the library, which writes while holding its lock. Everything that
         * only reads has to use this instead: the screen and the list adapter run on the user
         * interface thread, and letting them fill in a missing field would mutate an entry the
         * library is writing at the same time.
         */
        fun appliedTo(): List<String> = appliedAccounts?.toList() ?: emptyList()
    }

    private val lock = Any()
    private var cache: MutableList<Entry>? = null
    /** False when index.json was unreadable; writes are blocked until the user repairs it. */
    @Volatile
    private var indexReadable = true

    /** False means the on-disk index is corrupt or unreadable and must not be overwritten. */
    @JvmStatic
    fun isIndexReadable(): Boolean = indexReadable

    /** Strict validator for names read from index.json; blocks path traversal and escapes. */
    @JvmStatic
    fun isValidStoredName(name: String?): Boolean =
        !name.isNullOrEmpty() && name.matches(Regex("[A-Za-z0-9._-]+")) &&
            !name.contains("..") && !name.contains("/") && !name.contains("\\")

    /** Directory that holds the imported skins. */
    val libraryDir: File
        get() = PathManager.DIR_USER_SKIN_LIB

    /** The skin currently applied to [account], or null. */
    fun skinOf(account: MinecraftAccount): Entry? {
        val uuid = account.uniqueUUID
        synchronized(lock) {
            return entries().firstOrNull { entry ->
                entry.appliedAccounts?.contains(uuid) == true
            }
        }
    }

    /** All the skins of the library. */
    fun list(): List<Entry> {
        synchronized(lock) {
            return entries().toList()
        }
    }

    /**
     * Imports a skin.
     *
     * The model is detected from the texture when it is not given: a slim skin stored as classic
     * is handed to the game with the wrong model, and the game then draws its arms from the part
     * of the texture that belongs to the sleeve.
     *
     * @param source the PNG file to import
     * @param displayName the name shown in the launcher
     * @param model the model of the skin, or null to detect it from the texture
     * @return the created entry, or null when the file could not be imported
     */
    fun importSkin(source: File, displayName: String, model: String? = null): Entry? {
        return try {
            if (!source.exists() || !source.isFile) return null
            libraryDir.mkdirs()

            val id = UUID.randomUUID().toString()
            val fileName = "$id.png"
            val target = File(libraryDir, fileName)
            FileUtils.copyFile(source, target)

            val entry = Entry(
                id = id,
                name = displayName.ifBlank { source.nameWithoutExtension },
                fileName = fileName,
                addedAt = System.currentTimeMillis(),
                model = model ?: detectModel(target)
            )
            val persisted = synchronized(lock) {
                val current = entries()
                current.add(entry)
                writeIndex(current)
            }
            if (!persisted) {
                // Do not report success when the index was not written; the file would become an
                // orphan and the entry would vanish on the next launch.
                runCatching { target.delete() }
                return null
            }
            Logging.i(TAG, "Imported skin '${entry.name}'")
            entry
        } catch (e: Exception) {
            Logging.e(TAG, "Failed to import skin", e)
            null
        }
    }

    /** The PNG file holding [entry]'s texture, or null when the file no longer exists. */
    @JvmStatic
    fun fileOf(entry: Entry): File? {
        val name = entry.fileName
        if (!isValidStoredName(name)) return null
        val file = File(libraryDir, name!!)
        if (!file.canonicalFile.path.startsWith(libraryDir.canonicalFile.path + File.separator)) return null
        return if (file.isFile) file else null
    }

    /** Changes the model used for a skin in game. */
    fun setModel(entry: Entry, model: String) {
        synchronized(lock) {
            entry.model = model
            writeIndex(entries())
        }
    }

    /** The model of an entry, never null. */
    fun modelOf(entry: Entry): String =
        entry.model?.takeIf { it == SkinTexture.MODEL_SLIM } ?: SkinTexture.MODEL_CLASSIC

    /**
     * Detects the model of a skin file.
     *
     * A file that cannot be decoded is stored as classic, which is the safe default: it is the
     * model the game assumes when the texture says nothing.
     */
    private fun detectModel(file: File): String {
        val bitmap = SkinDecoder.decode(file) ?: return SkinTexture.MODEL_CLASSIC
        return runCatching { SkinTexture(bitmap).detectedModel() }
            .getOrDefault(SkinTexture.MODEL_CLASSIC)
    }


    /** Renames a skin. */
    fun rename(entry: Entry, newName: String) {
        synchronized(lock) {
            entry.name = newName.ifBlank { entry.name.orEmpty() }
            writeIndex(entries())
        }
    }

    /**
     * Deletes a skin from the library.
     *
     * @param removeFromAccounts when true the skin is also detached from every account
     *        it is applied to.
     */
    fun delete(entry: Entry, removeFromAccounts: Boolean = true) {
        synchronized(lock) {
            if (removeFromAccounts) {
                entry.accounts().toList().forEach { detachFromAccount(it, entry) }
            }
            fileOf(entry)?.delete() /* never trust a path from index.json */
            val current = entries()
            current.removeAll { it.id == entry.id }
            writeIndex(current)
            Logging.i(TAG, "Deleted skin '${entry.name}'")
        }
    }

    /**
     * Applies a skin to an account.
     *
     * The skin is copied to the place where the launcher looks for the avatar of the account,
     * which makes it show up immediately in the account list and in the main menu.
     */
    fun applyToAccount(entry: Entry, account: MinecraftAccount): Boolean {
        val source = fileOf(entry)
        if (source == null) {
            Logging.e(TAG, "Skin file is missing or has an invalid name: ${entry.fileName}")
            return false
        }
        return try {
            val target = File(PathManager.DIR_USER_SKIN, "${account.uniqueUUID}.png")
            target.parentFile?.mkdirs()
            FileUtils.copyFile(source, target)

            val persisted = synchronized(lock) {
                val current = entries()
                // A skin can only be applied to one account at a time.
                current.forEach { other ->
                    if (other.id != entry.id) other.accounts().remove(account.uniqueUUID)
                }
                if (account.uniqueUUID !in entry.accounts()) {
                    entry.accounts().add(account.uniqueUUID)
                }
                writeIndex(current)
            }
            persisted
        } catch (e: Exception) {
            Logging.e(TAG, "Failed to apply skin to account", e)
            false
        }
    }

    /** Removes the custom skin of an account and restores the default one. */
    fun detachFromAccount(accountUuid: String, entry: Entry) {
        synchronized(lock) {
            if (!isValidStoredName(accountUuid)) {
                Logging.w(TAG, "Refusing to detach a skin for an invalid account id")
                return
            }
            entry.accounts().remove(accountUuid)
            runCatching { File(PathManager.DIR_USER_SKIN, "$accountUuid.png").delete() }
            writeIndex(entries())
        }
    }

    /** Returns the file holding the skin that is applied to [account], or null. */
    fun appliedSkinFile(account: MinecraftAccount): File? {
        val file = File(PathManager.DIR_USER_SKIN, "${account.uniqueUUID}.png")
        return if (file.exists()) file else null
    }

    /**
     * The mutable list of the library. Only called while holding [lock].
     */
    private fun entries(): MutableList<Entry> {
        if (cache == null) {
            cache = readIndex()
        }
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
            if (parsed == null) {
                indexReadable = false
                Logging.e(TAG, "Skin index parsed to null; refusing to overwrite it")
            } else {
                indexReadable = true
            }
            parsed ?: mutableListOf()
        } catch (e: Exception) {
            indexReadable = false
            Logging.e(TAG, "Failed to read the skin index", e)
            // Keep the corrupt file on disk; CleanUpCache uses isIndexReadable() to avoid
            // deleting every PNG as an "orphan" because this list happens to be empty.
            AtomicJson.preserveUnreadable(index)
            mutableListOf()
        }
    }

    private fun writeIndex(entries: List<Entry>): Boolean {
        if (!indexReadable) {
            Logging.e(TAG, "Skin index is unreadable; refusing to overwrite it to avoid data loss")
            return false
        }
        val index = File(libraryDir, INDEX_FILE)
        return AtomicJson.write(index, Tools.GLOBAL_GSON.toJson(entries))
    }
}
