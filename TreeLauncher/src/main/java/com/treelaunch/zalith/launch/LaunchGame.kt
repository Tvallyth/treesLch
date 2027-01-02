package com.treelaunch.zalith.launch

import android.app.Activity
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.bumptech.glide.Glide
import com.kdt.mcgui.ProgressLayout
import com.treelaunch.zalith.R
import com.treelaunch.zalith.event.single.AccountUpdateEvent
import com.treelaunch.zalith.feature.accounts.AccountUtils
import com.treelaunch.zalith.feature.accounts.AccountsManager
import com.treelaunch.zalith.feature.crash.CrashAnalyzer
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.feature.skin.CapeLibrary
import com.treelaunch.zalith.feature.skin.LocalSkinServer
import com.treelaunch.zalith.feature.version.Version
import com.treelaunch.zalith.plugins.PluginLoader
import com.treelaunch.zalith.plugins.renderer.RendererPluginManager
import com.treelaunch.zalith.renderer.Renderers
import com.treelaunch.zalith.setting.AllSettings
import com.treelaunch.zalith.setting.AllStaticSettings
import com.treelaunch.zalith.support.touch_controller.ControllerProxy
import com.treelaunch.zalith.task.TaskExecutors
import com.treelaunch.zalith.tengine.TEngine
import com.treelaunch.zalith.tengine.TEngineConfigStore
import com.treelaunch.zalith.tengine.TEngineCrashFallback
import com.treelaunch.zalith.ui.dialog.LifecycleAwareTipDialog
import com.treelaunch.zalith.ui.dialog.TipDialog
import com.treelaunch.zalith.utils.ZHTools
import com.treelaunch.zalith.utils.http.NetworkUtils
import com.treelaunch.zalith.utils.path.PathManager
import com.treelaunch.zalith.utils.stringutils.StringUtils
import net.kdt.pojavlaunch.Architecture
import net.kdt.pojavlaunch.JMinecraftVersionList
import net.kdt.pojavlaunch.Logger
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.authenticator.microsoft.PresentedException
import net.kdt.pojavlaunch.lifecycle.ContextAwareDoneListener
import net.kdt.pojavlaunch.multirt.MultiRTUtils
import net.kdt.pojavlaunch.plugins.FFmpegPlugin
import net.kdt.pojavlaunch.progresskeeper.ProgressKeeper
import net.kdt.pojavlaunch.services.GameService
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader
import net.kdt.pojavlaunch.tasks.MinecraftDownloader
import net.kdt.pojavlaunch.utils.JREUtils
import net.kdt.pojavlaunch.utils.LogRedactor
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.apache.commons.io.FileUtils
import org.greenrobot.eventbus.EventBus
import java.io.File

class LaunchGame {
    companion object {
        /**
         * 改为启动游戏前进行的操作
         * - 进行登录，同时也能及时的刷新账号的信息（这明显更合理不是吗，PojavLauncher？）
         * - 复制 options.txt 文件到游戏目录
         * @param version 选择的版本
         */
        @JvmStatic
        fun preLaunch(context: Context, version: Version) {
            // SDL3 guard first: a 26.3+ version must not download, log in or
            // start the JVM only to die natively on the missing SDL layer.
            if (isSdlLaunchBlocked(version, precisePluginDir = false)) {
                val message = context.getString(
                    R.string.sdl3_required_message, version.getVersionName()
                )
                Logging.w("LaunchGame", message)
                Logger.appendToLog("WARNING: $message")
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                runCatching {
                    TipDialog.Builder(context)
                        .setTitle(R.string.sdl3_required_title)
                        .setMessage(message)
                        .setWarning()
                        .setShowCancel(false)
                        .setCenterMessage(false)
                        .showDialog()
                }.onFailure { Logging.w("LaunchGame", "Could not show the SDL3 dialog", it) }
                return
            }
            val account = AccountsManager.currentAccount ?: run {
                Toast.makeText(context, R.string.account_no_saved_accounts, Toast.LENGTH_SHORT).show()
                Logging.e("LaunchGame", "Launch aborted because no account is available")
                return
            }
            val networkAvailable = NetworkUtils.isNetworkAvailable(context)

            fun launch(setOfflineAccount: Boolean = false) {
                version.offlineAccountLogin = setOfflineAccount

                val versionName = version.getVersionName()
                val mcVersion = AsyncMinecraftDownloader.getListedVersion(versionName)
                val listener = ContextAwareDoneListener(context, version)
                //若网络未连接，跳过下载任务直接启动
                if (!networkAvailable) {
                    listener.onDownloadDone()
                } else {
                    MinecraftDownloader().start(mcVersion, versionName, listener)
                }
            }

            fun setGameProgress(pull: Boolean) {
                if (pull) {
                    ProgressKeeper.submitProgress(ProgressLayout.CHECKING_MODS, 0, R.string.mod_check_progress_message, 0, 0, 0)
                    ProgressKeeper.submitProgress(ProgressLayout.DOWNLOAD_MINECRAFT, 0, R.string.newdl_downloading_game_files, 0, 0, 0)
                } else {
                    ProgressLayout.clearProgress(ProgressLayout.DOWNLOAD_MINECRAFT)
                    ProgressLayout.clearProgress(ProgressLayout.CHECKING_MODS)
                }
            }

            if (!networkAvailable) {
                // 网络未链接，无法登录，但是依旧允许玩家启动游戏 (临时创建一个同名的离线账号启动游戏)
                Toast.makeText(context, context.getString(R.string.account_login_no_network), Toast.LENGTH_SHORT).show()
                launch(true)
                return
            }

            if (AccountUtils.isNoLoginRequired(account)) {
                launch()
                return
            }

            AccountsManager.performLogin(
                context, account,
                { _ ->
                    EventBus.getDefault().post(AccountUpdateEvent())
                    TaskExecutors.runInUIThread {
                        Toast.makeText(context, context.getString(R.string.account_login_done), Toast.LENGTH_SHORT).show()
                    }
                    //登录完成，正式启动游戏！
                    launch()
                },
                { exception ->
                    val errorMessage = if (exception is PresentedException) exception.toString(context)
                    else exception.message

                    TaskExecutors.runInUIThread {
                        TipDialog.Builder(context)
                            .setTitle(R.string.generic_error)
                            .setMessage("${context.getString(R.string.account_login_skip)}\r\n$errorMessage")
                            .setWarning()
                            .setConfirmClickListener { launch(true) }
                            .setCenterMessage(false)
                            .showDialog()
                    }

                    setGameProgress(false)
                }
            )
            setGameProgress(true)
        }

        @Throws(Throwable::class)
        @JvmStatic
        fun runGame(activity: AppCompatActivity, minecraftVersion: Version, version: JMinecraftVersionList.Version) {
            // The plugin scan is asynchronous now; settle it before picking a renderer
            // so an installed MobileGlues/NGG is never mistaken for a missing plugin.
            PluginLoader.awaitLoaded()
            if (!Renderers.isCurrentRendererValid()) {
                Renderers.setCurrentRenderer(activity, AllSettings.renderer.getValue())
            }
            // Never fall back to GL4ES silently: tell the user and leave it in the log.
            Renderers.consumeFallback()?.let { (requested, fallback) ->
                val warning = activity.getString(
                    R.string.renderer_fallback_warning, requested, fallback
                )
                Logging.w("LaunchGame", warning)
                Logger.appendToLog("WARNING: $warning")
                activity.runOnUiThread {
                    Toast.makeText(activity, warning, Toast.LENGTH_LONG).show()
                }
            }

            // Backstop SDL3 guard with the merged version JSON and the
            // actually selected renderer plugin: preLaunch may have run
            // before the version JSON or plugin selection existed. Throwing
            // here is handled by MainActivity's error dialog; the JVM and
            // the native SDL crash are never reached.
            if (isSdlLaunchBlocked(minecraftVersion, version, precisePluginDir = true)) {
                val message = activity.getString(
                    R.string.sdl3_required_message, minecraftVersion.getVersionName()
                )
                Logging.w("LaunchGame", message)
                Logger.appendToLog("WARNING: $message")
                activity.runOnUiThread {
                    Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
                }
                throw IllegalStateException(message)
            }

            var account = AccountsManager.currentAccount ?: run {
                throw IllegalStateException("No account is available for game launch")
            }
            if (minecraftVersion.offlineAccountLogin) {
                account = account.asOfflineCopy()
            }

            val customArgs = minecraftVersion.getJavaArgs().takeIf { it.isNotBlank() } ?: ""

            val javaRuntime = getRuntime(activity, minecraftVersion, version.javaVersion?.majorVersion ?: 8)

            printLauncherInfo(
                minecraftVersion,
                customArgs.takeIf { it.isNotBlank() } ?: "NONE",
                javaRuntime,
                account
            )

            minecraftVersion.modCheckResult?.let { modCheckResult ->
                if (modCheckResult.hasTouchController) {
                    Logger.appendToLog("Mod Perception: TouchController Mod found, attempting to automatically enable control proxy!")
                    ControllerProxy.startProxy(activity)
                    AllStaticSettings.useControllerProxy = true
                }

                if (modCheckResult.hasSodiumOrEmbeddium) {
                    Logger.appendToLog("Mod Perception: Sodium or Embeddium Mod found, attempting to load the disable warning tool later!")
                }
            }

            // Drop the launcher's image cache before the JVM claims the remaining memory.
            activity.runOnUiThread {
                runCatching { Glide.get(activity).clearMemory() }
                    .onFailure { Logging.w("LaunchGame", "Could not clear the image cache", it) }
            }
            JREUtils.redirectAndPrintJRELog()

            val launchedRendererId = runCatching {
                Renderers.getCurrentRenderer().getUniqueIdentifier()
            }.getOrDefault("")
            val launchStartedAt = System.currentTimeMillis()
            try {
                launch(activity, account, minecraftVersion, javaRuntime, customArgs)
            } finally {
                //Note that we actually stall in the above function, even if the game crashes.
                GameService.setActive(false)
                runCatching { LocalSkinServer.stop() }
            }

            // TEngine crash fallback: only two consecutive early GL/native
            // crashes arm a one-shot GL4ES launch (see TEngineCrashFallback).
            runCatching {
                val logFile = File(PathManager.DIR_GAME_HOME, "latestlog.txt")
                // Read only the last 256 KB; latestlog.txt can grow to tens
                // of MB and must never be loaded whole after a crash.
                val tail = if (logFile.isFile && logFile.lastModified() >= launchStartedAt - 1000) {
                    java.io.RandomAccessFile(logFile, "r").use { raf ->
                        val len = minOf(raf.length(), 256L * 1024)
                        val bytes = ByteArray(len.toInt())
                        raf.seek(raf.length() - len)
                        raf.readFully(bytes)
                        String(bytes, Charsets.UTF_8)
                    }
                } else ""
                TEngineCrashFallback.recordLaunchOutcome(
                    activity, launchedRendererId,
                    System.currentTimeMillis() - launchStartedAt, tail
                )
            }.onFailure { Logging.w("LaunchGame", "TEngine outcome record failed", it) }

            // Tree Launcher: run the crash analyzer after the game exits
            runCatching { CrashAnalyzer.analyzeAndShow(activity) }
                .onFailure { Logging.e("LaunchGame", "Crash analyzer failed", it) }
        }

        private fun getRuntime(activity: Activity, version: Version, targetJavaVersion: Int): String {
            val versionRuntime = version.getJavaDir()
                .takeIf { it.isNotEmpty() && it.startsWith(Tools.LAUNCHERPROFILES_RTPREFIX) }
                ?.removePrefix(Tools.LAUNCHERPROFILES_RTPREFIX)
                ?: ""

            // A per-version runtime must also be capable. 1.20.1 handed to Java 8 dies with
            // UnsupportedClassVersionError right after the install finishes.
            if (versionRuntime.isNotEmpty()) {
                val picked = runCatching { MultiRTUtils.read(versionRuntime) }.getOrNull()
                if (picked != null && picked.javaVersion >= targetJavaVersion) return versionRuntime
                Logging.w("LaunchGame", "Version runtime $versionRuntime is too old or unreadable for Java $targetJavaVersion")
            }

            //如果版本未选择Java环境，则自动选择合适的环境
            var runtime = AllSettings.defaultRuntime.getValue()
            val pickedRuntime = MultiRTUtils.read(runtime)
            if (pickedRuntime.javaVersion < targetJavaVersion) {
                runtime = MultiRTUtils.getNearestJreName(targetJavaVersion)
                    ?: throw IllegalStateException(activity.getString(R.string.game_autopick_runtime_failed))
            }
            return runtime
        }

        private fun printLauncherInfo(
            minecraftVersion: Version,
            javaArguments: String,
            javaRuntime: String,
            account: MinecraftAccount
        ) {
            var mcInfo = minecraftVersion.getVersionName()
            minecraftVersion.getVersionInfo()?.let { info ->
                mcInfo = info.getInfoString()
            }

            Logger.appendToLog("--------- Start launching the game")
            Logger.appendToLog("Info: Launcher version: ${ZHTools.getVersionName()} (${ZHTools.getVersionCode()})")
            Logger.appendToLog("Info: Architecture: ${Architecture.archAsString(Tools.DEVICE_ARCHITECTURE)}")
            Logger.appendToLog("Info: Device model: ${StringUtils.insertSpace(Build.MANUFACTURER, Build.MODEL)}")
            Logger.appendToLog("Info: API version: ${Build.VERSION.SDK_INT}")
            Logger.appendToLog("Info: Renderer: ${Renderers.getCurrentRenderer().getRendererName()}")
            Logger.appendToLog("Info: Selected Minecraft version: ${minecraftVersion.getVersionName()}")
            Logger.appendToLog("Info: Minecraft Info: $mcInfo")
            Logger.appendToLog("Info: Game Path: ${minecraftVersion.getGameDir().absolutePath} (Isolation: ${minecraftVersion.isIsolation()})")
            Logger.appendToLog("Info: Custom Java arguments: " +
                LogRedactor.redact(javaArguments))
            Logger.appendToLog("Info: Java Runtime: $javaRuntime")
            Logger.appendToLog("Info: Account: ${account.username} (${account.accountType})")
            Logger.appendToLog("---------\r\n")
        }

        @Throws(Throwable::class)
        @JvmStatic
        private fun launch(
            activity: AppCompatActivity,
            account: MinecraftAccount,
            minecraftVersion: Version,
            javaRuntime: String,
            customArgs: String
        ) {
            checkMemory(activity)

            val runtime = MultiRTUtils.forceReread(javaRuntime)

            val versionInfo = Tools.getVersionInfo(minecraftVersion)
            val gameDirPath = minecraftVersion.getGameDir()

            //预处理
            Tools.disableSplash(gameDirPath)
            applyFrameRateCap(gameDirPath)
            applyOpenGlBackend(minecraftVersion, versionInfo, gameDirPath)
            prepareSdlLaunch(activity, minecraftVersion, versionInfo)
            val launchClassPath = Tools.generateLaunchClassPath(versionInfo, minecraftVersion)

            copyCustomSkinToGameDir(account, gameDirPath)
            startLocalSkinServer(account)

            val launchArgs = LaunchArgs(
                account,
                gameDirPath,
                minecraftVersion,
                versionInfo,
                minecraftVersion.getVersionName(),
                runtime,
                launchClassPath
            ).getAllArgs()

            FFmpegPlugin.discover(activity)

            JREUtils.launchWithUtils(activity, runtime, minecraftVersion, launchArgs, customArgs)
        }

        /**
         * Writes the launcher's frame-rate cap into options.txt BEFORE the JVM starts. Only adds
         * the key when it is missing, so a value the user changed in-game is never overwritten.
         * Both key spellings are written because Mojang renamed maxFps to frameRate in 1.21.
         */
        @JvmStatic
        internal fun frameRateEntries(lines: List<String>, cap: Int): List<String> {
            if (cap <= 0) return lines
            val keys = arrayOf("maxFps", "frameRate")
            val result = lines.toMutableList()
            val values = keys.associateWith { key ->
                result.firstOrNull { it.startsWith("$key:") }?.substringAfter(":")
            }
            // options.txt ships with maxFps:260. Keeping that key meant the launcher cap was
            // silently ignored on every MC version below 1.21. Treat 260 as "unset", and keep
            // both spellings in sync so the cap cannot differ by game version.
            val preferred = values.values.firstOrNull { it != null && it != "260" } ?: cap.toString()
            for (key in keys) {
                val index = result.indexOfFirst { it.startsWith("$key:") }
                if (index < 0) result.add("$key:$preferred")
                else if (values[key] == "260") result[index] = "$key:$preferred"
            }
            return result
        }

        /** Version-id candidates for SdlCompat, most reliable first. */
        private fun versionCandidates(
            minecraftVersion: Version,
            versionInfo: JMinecraftVersionList.Version?
        ): List<String?> = listOf(
            minecraftVersion.getVersionInfo()?.minecraftVersion,
            versionInfo?.inheritsFrom,
            versionInfo?.id,
            minecraftVersion.getVersionName()
        )

        private fun libraryNames(
            versionInfo: JMinecraftVersionList.Version?
        ): List<String?> = versionInfo?.libraries?.map { it?.name } ?: emptyList()

        /**
         * True when this version needs SDL3 and no libSDL3.so is present.
         * [precisePluginDir] checks only the selected renderer plugin (the
         * runGame backstop); otherwise any installed renderer plugin that
         * ships SDL counts, so preLaunch never false-blocks a plugin SDL
         * layer before the renderer selection is settled. Any failure to
         * inspect the version JSON falls back to the version id alone and
         * never blocks a version that does not look SDL-required.
         */
        private fun isSdlLaunchBlocked(
            minecraftVersion: Version,
            versionInfo: JMinecraftVersionList.Version? = null,
            precisePluginDir: Boolean
        ): Boolean = runCatching {
            val info = versionInfo
                ?: runCatching { Tools.getVersionInfo(minecraftVersion) }.getOrNull()
            val requiresSdl = SdlCompat.requiresSdl(
                versionCandidates(minecraftVersion, info), libraryNames(info)
            )
            if (!requiresSdl) return@runCatching false
            val nativeLibDir = runCatching { File(PathManager.DIR_NATIVE_LIB) }.getOrNull()
            val abi = Build.SUPPORTED_ABIS.firstOrNull()
            val pageSize = runCatching { android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) }
                .getOrDefault(4096L)
            val problems = SdlCompat.validateSdlLayer(
                nativeLibDir,
                File(PathManager.DIR_GAME_HOME, "lwjgl341"),
                abi,
                pageSize
            )
            if (problems.isNotEmpty()) {
                Logging.w("LaunchGame", "SDL layer validation failed: ${problems.joinToString()}")
                Logger.appendToLog("WARNING: SDL layer validation failed: ${problems.joinToString()}")
            }
            problems.isNotEmpty()
        }.getOrDefault(false)

        /**
         * SDL-required launch preparation: extract LWJGL 3.4.1 natives,
         * publish the SDL flags JREUtils reads for env/args, and floor
         * TEngine enableNoError at 2 (old/SAFE configs at 0 break 26.3+
         * shader handling). Non-SDL launches reset the flags and keep the
         * existing 3.3.6 path exactly as before.
         */
        private fun prepareSdlLaunch(
            activity: AppCompatActivity,
            minecraftVersion: Version,
            versionInfo: JMinecraftVersionList.Version
        ) {
            val requiresSdl = SdlCompat.requiresSdl(
                versionCandidates(minecraftVersion, versionInfo), libraryNames(versionInfo)
            )
            JREUtils.sdlLaunch = requiresSdl
            JREUtils.lwjgl341NativesDir = null
            if (!requiresSdl) return
            val abi = Lwjgl341Natives.primaryAbi()
                ?: throw IllegalStateException("No supported ABI for SDL launch")
            val nativesDir = Lwjgl341Natives.prepare(activity, abi)
                ?: throw IllegalStateException(
                    "LWJGL 3.4.1 natives for $abi could not be prepared; see launcher log"
                )
            JREUtils.lwjgl341NativesDir = nativesDir.absolutePath
            Logger.appendToLog("Info: SDL launch, LWJGL 3.4.1 natives: ${nativesDir.absolutePath}")
            runCatching {
                val renderer = Renderers.getCurrentRenderer()
                if (TEngine.BUILTIN_UNIQUE_ID.equals(renderer.getUniqueIdentifier())) {
                    val store = TEngineConfigStore(TEngine.ensureConfigDir(activity))
                    val config = store.load()
                    var changed = false
                    if (config.enableNoError < 2) {
                        config.enableNoError = 2
                        changed = true
                    }
                    // Compute shader stays off on Mali/PowerVR/unknown GPUs.
                    val gpu = runCatching {
                        val egl = android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY)
                        android.opengl.EGL14.eglInitialize(egl, null, 0, null, 0)
                        android.opengl.EGL14.eglQueryString(egl, android.opengl.EGL14.EGL_VENDOR)
                    }.getOrNull().orEmpty().lowercase()
                    if (config.enableExtComputeShader &&
                        (gpu.contains("mali") || gpu.contains("powervr") || gpu.isEmpty())
                    ) {
                        config.enableExtComputeShader = false
                        changed = true
                    }
                    if (changed) {
                        store.save(config)
                        Logger.appendToLog(
                            "Info: TEngine config floored for SDL launch " +
                                "(enableNoError=${config.enableNoError}, " +
                                "computeShader=${config.enableExtComputeShader})"
                        )
                    }
                }
            }.onFailure {
                Logging.w("LaunchGame", "TEngine SDL config floor failed", it)
            }
        }

        /**
         * Forces Prefer OpenGL for 26.2+ on OpenGL/GLES renderers (TEngine,
         * GL4ES, MobileGlues plugin) before the JVM starts, so 26.4 never
         * picks its Vulkan default against a GLES translator. A write
         * failure is logged loudly but never blocks the launch, mirroring
         * the frame-rate cap.
         */
        private fun applyOpenGlBackend(
            minecraftVersion: Version,
            versionInfo: JMinecraftVersionList.Version,
            gameDirPath: File
        ) {
            runCatching {
                val renderer = runCatching { Renderers.getCurrentRenderer() }.getOrNull()
                val force = SdlCompat.shouldForceOpenGl(
                    versionCandidates(minecraftVersion, versionInfo),
                    renderer?.getRendererId(),
                    renderer?.getRendererEGL()
                )
                if (!force) return@runCatching
                val changed = SdlCompat.writeOpenGlBackend(gameDirPath)
                val note = "Info: Forced preferredGraphicsBackend:\"opengl\" for " +
                    "${minecraftVersion.getVersionName()} on renderer " +
                    "${renderer?.getRendererName()} (changed=$changed)"
                Logging.i("LaunchGame", note)
                Logger.appendToLog(note)
            }.onFailure {
                Logging.w("LaunchGame", "Could not force the OpenGL backend", it)
                Logger.appendToLog(
                    "WARNING: Could not force preferredGraphicsBackend to opengl: ${it.message}"
                )
            }
        }

        private fun applyFrameRateCap(gameDirPath: File) {
            val cap = AllSettings.maxFps.getValue()
            if (cap <= 0) return
            runCatching {
                val options = File(gameDirPath, "options.txt")
                val lines = if (options.isFile) options.readLines() else emptyList()
                val updated = frameRateEntries(lines, cap)
                if (updated != lines) options.writeText(updated.joinToString("\n") + "\n")
            }.onFailure {
                // A bad options.txt must never block a launch.
                Logging.w("LaunchGame", "Could not write the frame-rate cap", it)
            }
        }

        /**
         * Starts the small local Yggdrasil server that serves the custom skin of an offline
         * account to the game.
         *
         * The server is only used when the account is a local one and has a custom skin, and it
         * never makes a launch fail: if anything goes wrong the game simply starts without it.
         */
        private fun startLocalSkinServer(account: MinecraftAccount) {
            runCatching {
                // A cape without a skin still needs the server, so the condition is "has a
                // custom skin or a cape" instead of "has a custom skin".
                val hasCape = CapeLibrary.capeFile(account).exists()
                if ((!account.customSkin && !hasCape) || !AccountUtils.isNoLoginRequired(account)) {
                    LocalSkinServer.stop()
                    return
                }
                if (LocalSkinServer.start(account)) {
                    Logger.appendToLog("Info: Local skin server started at ${LocalSkinServer.baseUrl}")
                } else {
                    Logger.appendToLog("Info: The local skin server is unavailable, the custom skin will not show in game")
                }
            }.onFailure {
                LocalSkinServer.stop()
                Logging.e("LaunchGame", "Failed to start the local skin server", it)
            }
        }

        /**
         * Copies the skin picked by the user into the game directory.
         *
         * The file is read by the game when it runs in offline mode, and by the servers that
         * are configured to show the skin of a local player.
         */
        private fun copyCustomSkinToGameDir(account: MinecraftAccount, gameDirPath: File) {
            if (!account.customSkin) return
            val skinFile = File(PathManager.DIR_USER_SKIN, "${account.uniqueUUID}.png")
            if (!skinFile.exists()) return

            runCatching {
                val skinsDir = File(gameDirPath, "skins")
                if (!skinsDir.exists()) skinsDir.mkdirs()
                val target = File(skinsDir, "${account.username}.png")
                FileUtils.copyFile(skinFile, target)
                Logging.i("LaunchGame", "Custom skin copied to ${target.absolutePath}")
            }.onFailure { e ->
                Logging.e("LaunchGame", "Failed to copy the custom skin", e)
            }
        }

        private fun checkMemory(activity: AppCompatActivity) {            var freeDeviceMemory = Tools.getFreeDeviceMemory(activity)
            val freeAddressSpace =
                if (Architecture.is32BitsDevice())
                    Tools.getMaxContinuousAddressSpaceSize()
                else -1
            Logging.i("MemStat",
                "Free RAM: $freeDeviceMemory Addressable: $freeAddressSpace")

            val stringId: Int = if (freeDeviceMemory > freeAddressSpace && freeAddressSpace != -1) {
                freeDeviceMemory = freeAddressSpace
                R.string.address_memory_warning_msg
            } else R.string.memory_warning_msg

            if (AllSettings.ramAllocation.value.getValue() > freeDeviceMemory) {
                val builder = TipDialog.Builder(activity)
                    .setTitle(R.string.generic_warning)
                    .setMessage(activity.getString(stringId, freeDeviceMemory, AllSettings.ramAllocation.value.getValue()))
                    .setWarning()
                    .setCenterMessage(false)
                    .setShowCancel(false)
                if (LifecycleAwareTipDialog.haltOnDialog(activity.lifecycle, builder)) return
                // If the dialog's lifecycle has ended, return without
                // actually launching the game, thus giving us the opportunity
                // to start after the activity is shown again
            }
        }
    }
}
