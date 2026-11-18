package com.treelaunch.zalith.feature.download.platform.modrinth

import com.kdt.mcgui.ProgressLayout
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.download.enums.ModLoader
import com.treelaunch.zalith.feature.download.install.InstallHelper
import com.treelaunch.zalith.feature.download.item.ModLoaderWrapper
import com.treelaunch.zalith.feature.download.item.VersionItem
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.feature.mod.modpack.install.ModPackUtils.Companion.verifyModrinthIndex
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.modloaders.modpacks.api.ModDownloader
import net.kdt.pojavlaunch.modloaders.modpacks.models.ModrinthIndex
import net.kdt.pojavlaunch.progresskeeper.DownloaderProgressWrapper
import net.kdt.pojavlaunch.utils.ZipUtils
import java.io.File
import java.util.zip.ZipFile

class ModrinthModPackInstallHelper {
    companion object {
        @Throws(Exception::class)
        fun startInstall(versionItem: VersionItem, customName: String): ModLoaderWrapper? {
            return InstallHelper.installModPack(versionItem, customName) { modpackFile, targetPath ->
                installZip(modpackFile, targetPath)
            }
        }

        @Throws(Exception::class)
        fun installZip(packFile: File, targetPath: File): ModLoaderWrapper? {
            ZipFile(packFile).use { modpackZipFile ->
                val modrinthIndex = Tools.GLOBAL_GSON.fromJson(
                    Tools.read(ZipUtils.getEntryStream(modpackZipFile, "modrinth.index.json")),
                    ModrinthIndex::class.java
                )
                if (modrinthIndex == null || !verifyModrinthIndex(modrinthIndex)) {
                    Logging.i("ModrinthModPackInstallHelper", "manifest verification failed")
                    return null
                }
                val modDownloader = ModDownloader(targetPath)
                // Every field below comes straight from an untrusted index file. GSON leaves them
                // null when a key is missing, and a null array/vararg spread would crash the whole
                // install with an NPE instead of reporting a broken modpack.
                val files = modrinthIndex.files
                if (files != null) {
                    for (indexFile in files) {
                        if (indexFile == null) continue
                        val downloads = indexFile.downloads
                        if (downloads == null || downloads.isEmpty()) {
                            Logging.i("ModrinthModPackInstallHelper", "Skipping file without download url: ${indexFile.path}")
                            continue
                        }
                        modDownloader.submitDownload(
                            indexFile.fileSize,
                            indexFile.path ?: continue,
                            indexFile.hashes?.sha1,
                            *downloads
                        )
                    }
                }
                modDownloader.awaitFinish(
                    DownloaderProgressWrapper(
                        R.string.modpack_download_downloading_mods,
                        ProgressLayout.INSTALL_RESOURCE
                    )
                )
                ProgressLayout.setProgress(
                    ProgressLayout.INSTALL_RESOURCE,
                    0,
                    R.string.modpack_download_applying_overrides,
                    1,
                    2
                )
                ZipUtils.zipExtract(modpackZipFile, "overrides/", targetPath)
                ProgressLayout.setProgress(ProgressLayout.INSTALL_RESOURCE, 50, R.string.modpack_download_applying_overrides, 2, 2)
                ZipUtils.zipExtract(modpackZipFile, "client-overrides/", targetPath)
                return createInfo(modrinthIndex)
            }
        }

        private fun createInfo(modrinthIndex: ModrinthIndex?): ModLoaderWrapper? {
            if (modrinthIndex == null) return null
            val dependencies = modrinthIndex.dependencies
            val mcVersion = dependencies["minecraft"] ?: return null
            dependencies["forge"]?.let {
                Logging.i("ModLoader", "Forge")
                return ModLoaderWrapper(ModLoader.FORGE, it, mcVersion)
            }
            dependencies["neoforge"]?.let {
                Logging.i("ModLoader", "NeoForge")
                return ModLoaderWrapper(ModLoader.NEOFORGE, it, mcVersion)
            }
            dependencies["fabric-loader"]?.let {
                Logging.i("ModLoader", "Fabric")
                return ModLoaderWrapper(ModLoader.FABRIC, it, mcVersion)
            }
            dependencies["quilt-loader"]?.let {
                Logging.i("ModLoader", "Quilt")
                return ModLoaderWrapper(ModLoader.QUILT, it, mcVersion)
            }
            return null
        }
    }
}