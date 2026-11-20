package com.treelaunch.zalith.utils

import android.content.Context
import android.widget.Toast
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.accounts.AccountsManager
import com.treelaunch.zalith.feature.customprofilepath.ProfilePathHome
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.feature.skin.SkinLibrary
import com.treelaunch.zalith.task.Task
import com.treelaunch.zalith.task.TaskExecutors
import com.treelaunch.zalith.utils.file.FileTools
import com.treelaunch.zalith.utils.path.PathManager
import org.apache.commons.io.FileUtils
import java.io.File

/**
 * Removes everything the launcher does not need anymore.
 *
 * The cleaner never touches the game itself: only caches, temporary downloads, old logs and
 * files that no longer belong to an account or to the skin library.
 */
class CleanUpCache {
    companion object {
        private var isCleaning = false

        /** Folders that are only a cache and can be removed safely. shader_cache is NOT here:
         * deleting it forces Mesa to recompile every shader on the next launch, which is exactly
         * the stutter this profile is trying to remove. */
        private val CACHE_FOLDER_NAMES = setOf("webcache", ".cache")

        @JvmStatic
        fun start(context: Context) {
            if (isCleaning) return
            isCleaning = true

            Task.runTask {
                var totalSize = 0L
                var fileCount = 0
                collectTargets().forEach { file ->
                    fileCount++
                    totalSize += FileUtils.sizeOf(file)
                    FileUtils.deleteQuietly(file)
                }
                fileCount to totalSize
            }.ended(TaskExecutors.getAndroidUI()) { result ->
                val count = result?.first ?: 0
                val size = result?.second ?: 0L
                val message = if (count != 0) {
                    context.getString(R.string.clear_up_cache_clean_up, FileTools.formatFileSize(size))
                } else {
                    context.getString(R.string.clear_up_cache_not_found)
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }.onThrowable { e ->
                Logging.e("CleanUpCache", "Failed to clean the cache", e)
            }.finallyTask(TaskExecutors.getAndroidUI()) {
                isCleaning = false
            }.execute()
        }

        /**
         * Builds the list of everything that can be deleted.
         */
        private fun collectTargets(): List<File> {
            val targets = mutableListOf<File>()

            // The caches of the application itself.
            PathManager.DIR_CACHE.listFiles()?.let { targets.addAll(it) }
            PathManager.DIR_APP_CACHE.listFiles()?.let { targets.addAll(it) }

            // The version list is downloaded again when it is needed.
            File(PathManager.FILE_VERSION_LIST).takeIf { it.exists() }?.let { targets.add(it) }

            // Keep the newest launcher log, the older ones are of no use anymore.
            val logDir = File(PathManager.DIR_LAUNCHER_LOG)
            val logs = logDir.listFiles { file ->
                file.isFile && file.name.startsWith("log") && file.name.endsWith(".txt")
            }?.sortedByDescending { it.lastModified() }
            logs?.drop(1)?.let { targets.addAll(it) }

            // Caches created by the game itself.
            collectGameCaches(targets)

            // Files that do not belong to any account or skin anymore.
            collectOrphanSkins(targets)

            return targets
        }

        private fun collectGameCaches(targets: MutableList<File>) {
            val roots = listOf(
                File(PathManager.DIR_GAME_HOME),
                File(ProfilePathHome.getGameHome())
            ).filter { it.exists() && it.isDirectory }

            for (root in roots) {
                // The caches that live directly in the game folder.
                for (name in CACHE_FOLDER_NAMES) {
                    File(root, name).takeIf { it.exists() }?.let { targets.add(it) }
                }
                // The caches of the isolated versions.
                val versions = File(root, "versions")
                versions.listFiles()?.forEach { version ->
                    if (!version.isDirectory) return@forEach
                    for (name in CACHE_FOLDER_NAMES) {
                        File(version, name).takeIf { it.exists() }?.let { targets.add(it) }
                    }
                }
            }
        }

        private fun collectOrphanSkins(targets: MutableList<File>) {
            // The list of accounts has to be loaded, otherwise every skin would look orphaned.
            val accounts = AccountsManager.allAccounts
            if (accounts.isNotEmpty() && AccountsManager.accountsReadable) {
                val known = accounts.map { it.uniqueUUID }.toSet()
                PathManager.DIR_USER_SKIN.listFiles()?.forEach { file ->
                    val name = file.name.substringBeforeLast('.')
                    // A cape lives in <uuid>/cape.png, so the name of the file is "cape" and it
                    // would look orphaned. Its directory is what has to be checked.
                    if (file.isDirectory) {
                        if (file.name !in known) targets.add(file)
                        return@forEach
                    }
                    if (name !in known) targets.add(file)
                }
            }

            if (!AccountsManager.accountsReadable) {
                Logging.w("CleanUpCache", "Account list is partially unreadable; skipping account skin cleanup")
                return
            }

            // Never derive deletions from a list that may be empty because the index failed to
            // parse: that would delete every real skin right after a transient read error.
            if (!SkinLibrary.isIndexReadable()) {
                Logging.w("CleanUpCache", "Skin index is unreadable; skipping orphan skin cleanup")
                return
            }
            val knownSkins = SkinLibrary.list().mapNotNull { it.fileName }.toSet()
            PathManager.DIR_USER_SKIN_LIB.listFiles()?.forEach { file ->
                // The capes have their own directory and their own index, so the skin check
                // must not look inside it.
                if (file.isDirectory) return@forEach
                if (file.isFile && file.name != "index.json" && file.name !in knownSkins) {
                    targets.add(file)
                }
            }
        }
    }
}
