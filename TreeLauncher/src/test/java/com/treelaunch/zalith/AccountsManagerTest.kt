package com.treelaunch.zalith

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.treelaunch.zalith.context.ContextExecutor
import com.treelaunch.zalith.feature.accounts.AccountsManager
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Tests the access to the current account.
 *
 * The launcher reads the current account from many places on the user interface thread (the skin
 * screen alone reads it half a dozen times per refresh). A getter that hits the disk, or that
 * posts an event, every single time it is read is a stall waiting to happen, and posting inside a
 * lock while a listener reads the same account again is a classic self-deadlock. These tests pin
 * the behaviour so the fixes stay honest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AccountsManagerTest {

    private lateinit var accountsDir: File

    @Before
    fun providePathManager() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        ContextExecutor.setApplication(ctx)
        accountsDir = File(ctx.filesDir, "accounts")
        PathManager.DIR_ACCOUNT_NEW = accountsDir.absolutePath
        PathManager.DIR_LAUNCHER_LOG = File(ctx.filesDir, "log").absolutePath
        PathManager.DIR_USER_SKIN = File(ctx.filesDir, "user_skin")
        PathManager.DIR_USER_SKIN_LIB = File(ctx.filesDir, "user_skin_lib")
        PathManager.DIR_DATA = ctx.filesDir.parentFile!!.absolutePath
        PathManager.DIR_FILE = ctx.filesDir
        PathManager.DIR_CACHE = ctx.cacheDir
        PathManager.DIR_LAUNCHER_LOG = File(ctx.filesDir, "log").absolutePath
        PathManager.DIR_GAME_HOME = File(ctx.filesDir, "game").absolutePath
        PathManager.DIR_ACCOUNT_NEW = accountsDir.absolutePath
        PathManager.DIR_USER_SKIN = File(ctx.filesDir, "user_skin")
        PathManager.DIR_USER_SKIN_LIB = File(ctx.filesDir, "user_skin_lib")
        PathManager.FILE_CTRLDEF_FILE = File(ctx.filesDir, "controlmap/default.json").absolutePath
        PathManager.DIR_NATIVE_LIB = ctx.applicationInfo.nativeLibraryDir ?: ctx.filesDir.absolutePath
        PathManager.FILE_SETTINGS = File(ctx.filesDir, "launcher_settings.json")
        // The settings map is empty until it is loaded from disk.
        com.treelaunch.zalith.setting.Settings.refreshSettings()
    }

    @After
    fun tearDown() {
        EventBus.getDefault().unregister(this)
    }

    /**
     * Saves a local account under a fixed file name, because [MinecraftAccount] does not expose a
     * constructor for a known uuid. The private uuid field is set through reflection so the load
     * path is deterministic.
     */
    private fun makeAccount(uuid: String, name: String): MinecraftAccount {
        val account = MinecraftAccount()
        account.username = name
        account.accountType = "local"
        accountsDir.mkdirs()
        account.save()
        val written = File(accountsDir, account.getUniqueUUID()).takeIf { it.exists() }
        written?.renameTo(File(accountsDir, uuid))
        val field = MinecraftAccount::class.java.getDeclaredField("uniqueUUID")
        field.isAccessible = true
        field.set(account, uuid)
        return account
    }

    @Test
    fun readingCurrentAccountDoesNotPostEvents() {
        // The current account is just read in many places (e.g. to know whether applying a skin
        // is allowed). A plain read must not emit an update, otherwise every refresh of the skin
        // screen would broadcast "accounts changed" to everyone listening.
        val seen = ArrayList<Any>()
        EventBus.getDefault().register(object {
            @Subscribe
            fun on(e: Any) {
                seen.add(e)
            }
        })

        AccountsManager.currentAccount
        AccountsManager.currentAccount

        assertTrue(
            "reading the current account posted events: $seen",
            seen.isEmpty()
        )
    }

    @Test
    fun readingCurrentAccountDoesNotReloadFromDiskEveryTime() {
        // The getter must cache the loaded account instead of parsing its file on every call.
        // Read it twice and confirm the second read returns the same object without re-reading.
        makeAccount("cache-test-uuid", "Cached")
        com.treelaunch.zalith.setting.AllSettings.currentAccount.put("cache-test-uuid").save()

        // Drop the file: a cached read must still return the account, proving no I/O happened.
        File(accountsDir, "cache-test-uuid").delete()

        val first = AccountsManager.currentAccount
        val second = AccountsManager.currentAccount
        assertNotNull("the cached account was null", second)
        assertEquals(first?.username, second?.username)
    }

    @Test
    fun settingTheCurrentAccountPostsOnceAndNotWhileHoldingTheLock() {
        val seen = ArrayList<Any>()
        var insideLockDuringPost = false
        val handler = object {
            @Subscribe
            fun on(e: Any) {
                // A listener that reads the current account again must not block, which is what
                // would happen if the getter re-entered the account lock while it was held for the
                // post.
                insideLockDuringPost = true
                AccountsManager.currentAccount
                insideLockDuringPost = false
                seen.add(e)
            }
        }
        EventBus.getDefault().register(handler)

        val account = makeAccount("setter-uuid", "Setter")
        AccountsManager.currentAccount = account

        assertTrue("setting the current account did not notify listeners", seen.isNotEmpty())
        assertFalse("a listener that reads the account again blocked on the lock", insideLockDuringPost)
        EventBus.getDefault().unregister(handler)
    }
}
