package com.treelaunch.zalith.feature.mod.modpack.install

import android.content.Context
import com.treelaunch.zalith.R
import com.treelaunch.zalith.feature.download.item.ModLoaderWrapper
import com.treelaunch.zalith.feature.download.platform.curseforge.CurseForgeModPackInstallHelper
import com.treelaunch.zalith.feature.download.platform.modrinth.ModrinthModPackInstallHelper
import com.treelaunch.zalith.feature.download.utils.PlatformUtils
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.feature.mod.models.MCBBSPackMeta
import com.treelaunch.zalith.feature.mod.modpack.MCBBSModPack
import com.treelaunch.zalith.feature.mod.modpack.install.ModPackUtils.ModPackEnum
import com.treelaunch.zalith.feature.version.VersionConfig
import com.treelaunch.zalith.feature.version.VersionsManager
import com.treelaunch.zalith.task.TaskExecutors
import com.treelaunch.zalith.ui.dialog.TipDialog
import com.treelaunch.zalith.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Tools
import org.apache.commons.io.FileUtils
import java.io.File
import java.util.zip.ZipFile

class InstallLocalModPack {
    companion object {
        @JvmStatic
        @Throws(Exception::class)
        fun installModPack(
            context: Context,
            type: ModPackEnum?,
            zipFile: File,
            customVersionName: String
        ): ModLoaderWrapper? {
            try {
                runCatching {
                    ZipFile(zipFile)
                }.getOrElse {
                    Logging.e("Install local ModPack", "This file doesn't seem to be a proper archive", it)
                    TaskExecutors.runInUIThread {
                        showUnSupportDialog(context)
                    }
                    return null
                }.use { modpackZipFile ->
                    val modLoader: ModLoaderWrapper?
                    val versionPath = VersionsManager.getVersionPath(customVersionName)

                    when (type) {
                        ModPackEnum.CURSEFORGE -> {
                            modLoader = curseforgeModPack(zipFile, versionPath) ?: return null
                            VersionConfig.createIsolation(versionPath).save()

                            return modLoader
                        }

                        ModPackEnum.MCBBS -> {
                            val mcbbsEntry = modpackZipFile.getEntry("mcbbs.packmeta")
                                ?: return null

                            val mcbbsPackMeta = Tools.GLOBAL_GSON.fromJson(
                                Tools.read(
                                    modpackZipFile.getInputStream(mcbbsEntry)
                                ), MCBBSPackMeta::class.java
                            ) ?: return null
                            if (!ModPackUtils.verifyMCBBSPackMeta(mcbbsPackMeta)) return null

                            modLoader = mcbbsModPack(context, zipFile, versionPath) ?: return null
                            val javaArguments = mcbbsPackMeta.launchInfo?.javaArgument ?: return null
                            VersionConfig.createIsolation(versionPath).apply {
                                setJavaArgs(StringUtils.insertSpace(null, *javaArguments))
                            }.save()

                            return modLoader
                        }

                        ModPackEnum.MODRINTH -> {
                            modLoader = modrinthModPack(zipFile, versionPath) ?: return null
                            VersionConfig.createIsolation(versionPath).save()

                            return modLoader
                        }

                        else -> {
                            TaskExecutors.runInUIThread {
                                showUnSupportDialog(context)
                            }
                            return null
                        }
                    }
                }
            } finally {
                FileUtils.deleteQuietly(zipFile) // 删除文件（虽然文件通常来说并不会很大）
            }
        }

        @JvmStatic
        fun showUnSupportDialog(context: Context) {
            TipDialog.Builder(context)
                .setTitle(R.string.generic_warning)
                .setMessage(R.string.select_modpack_local_not_supported) //弹窗提醒
                .setWarning()
                .setShowCancel(true)
                .setShowConfirm(false)
                .showDialog()
        }

        @Throws(Exception::class)
        private fun curseforgeModPack(
            zipFile: File,
            versionPath: File
        ): ModLoaderWrapper? {
            return CurseForgeModPackInstallHelper.installZip(
                PlatformUtils.createCurseForgeApi(),
                zipFile,
                versionPath
            )
        }

        @Throws(Exception::class)
        private fun modrinthModPack(
            zipFile: File,
            versionPath: File
        ): ModLoaderWrapper? {
            return ModrinthModPackInstallHelper.installZip(
                zipFile,
                versionPath
            )
        }

        @Throws(Exception::class)
        private fun mcbbsModPack(context: Context, zipFile: File, versionPath: File): ModLoaderWrapper? {
            val mcbbsModPack = MCBBSModPack(context, zipFile)
            return mcbbsModPack.install(versionPath)
        }
    }
}
