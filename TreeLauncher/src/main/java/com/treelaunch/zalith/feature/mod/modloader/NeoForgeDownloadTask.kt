package com.treelaunch.zalith.feature.mod.modloader

import com.kdt.mcgui.ProgressLayout
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.feature.mod.modloader.NeoForgeUtils.Companion.downloadNeoForgeVersions
import com.treelaunch.zalith.feature.mod.modloader.NeoForgeUtils.Companion.downloadNeoForgedForgeVersions
import com.treelaunch.zalith.feature.mod.modloader.NeoForgeUtils.Companion.getNeoForgeInstallerUrl
import com.treelaunch.zalith.feature.mod.modloader.NeoForgeUtils.Companion.getNeoForgedForgeInstallerUrl
import com.treelaunch.zalith.feature.version.install.InstallTask
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.Tools.DownloaderFeedback
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import net.kdt.pojavlaunch.utils.DownloadUtils
import java.io.File
import java.io.IOException

class NeoForgeDownloadTask(neoforgeVersion: String) : InstallTask, DownloaderFeedback {
    private var mDownloadUrl: String? = null
    private var mLoaderVersion: String? = neoforgeVersion
    private var mGameVersion: String? = null

    init {
        if (neoforgeVersion.contains("1.20.1")) {
            this.mDownloadUrl = getNeoForgedForgeInstallerUrl(neoforgeVersion)
        } else {
            this.mDownloadUrl = getNeoForgeInstallerUrl(neoforgeVersion)
        }
        Logging.i("NeoForgeDownloadTask", "Version : $mLoaderVersion, Download Url : $mDownloadUrl")
    }

    @Throws(Exception::class)
    override fun run(customName: String): File? {
        try {
            var outputFile: File? = null
            if (if (mLoaderVersion?.contains("1.20.1") == true) determineNeoForgedForgeDownloadUrl() else determineNeoForgeDownloadUrl()) {
                outputFile = downloadNeoForge()
            }
            return outputFile
        } finally {
            ProgressLayout.clearProgress(ProgressLayout.INSTALL_RESOURCE)
        }
    }

    override fun updateProgress(curr: Long, max: Long) {
        val progress100 = ((curr.toFloat() / max.toFloat()) * 100f).toInt()
        ProgressKeeper.submitProgress(
            ProgressLayout.INSTALL_RESOURCE,
            progress100,
            R.string.mod_download_progress,
            mLoaderVersion ?: ""
        )
    }

    @Throws(Exception::class)
    private fun downloadNeoForge(): File {
        ProgressKeeper.submitProgress(
            ProgressLayout.INSTALL_RESOURCE,
            0,
            R.string.mod_download_progress,
            mLoaderVersion ?: ""
        )
        val destinationFile = File(PathManager.DIR_CACHE, "neoforge-installer.jar")
        val buffer = ByteArray(8192)
        DownloadUtils.downloadFileMonitored(
            mDownloadUrl ?: throw IOException("NeoForge download URL is unavailable"),
            destinationFile,
            buffer,
            this
        )
        return destinationFile
    }

    private fun determineDownloadUrl(findVersion: Boolean): Boolean {
        if (mDownloadUrl != null) return true
        ProgressKeeper.submitProgress(
            ProgressLayout.INSTALL_RESOURCE,
            0,
            R.string.mod_neoforge_searching
        )
        if (!findVersion) {
            throw IOException("Version not found")
        }
        return true
    }

    @Throws(Exception::class)
    fun determineNeoForgeDownloadUrl(): Boolean {
        return determineDownloadUrl(findNeoForgeVersion())
    }

    @Throws(Exception::class)
    fun determineNeoForgedForgeDownloadUrl(): Boolean {
        return determineDownloadUrl(findNeoForgedForgeVersion())
    }

    private fun findVersion(neoForgeUtils: List<String>?, installerUrl: String): Boolean {
        if (neoForgeUtils == null) return false
        val versionStart = "${mGameVersion ?: return false}-${mLoaderVersion ?: return false}"
        for (versionName in neoForgeUtils) {
            if (!versionName.startsWith(versionStart)) continue
            mLoaderVersion = versionName
            mDownloadUrl = installerUrl
            return true
        }
        return false
    }

    @Throws(Exception::class)
    fun findNeoForgeVersion(): Boolean {
        return findVersion(
            downloadNeoForgeVersions(false),
            getNeoForgeInstallerUrl(mLoaderVersion ?: throw IOException("NeoForge version is unavailable"))
        )
    }

    @Throws(Exception::class)
    fun findNeoForgedForgeVersion(): Boolean {
        return findVersion(
            downloadNeoForgedForgeVersions(false),
            getNeoForgedForgeInstallerUrl(mLoaderVersion ?: throw IOException("NeoForged Forge version is unavailable"))
        )
    }
}
