package com.treelaunch.zalith.feature.accounts

import android.content.Context
import android.widget.Toast
import com.treelaunch.zalith.R
import com.treelaunch.zalith.context.ContextExecutor
import com.treelaunch.zalith.context.ContextExecutor.Companion.showToast
import com.treelaunch.zalith.event.single.AccountUpdateEvent
import com.treelaunch.zalith.feature.accounts.AccountUtils.Companion.isMicrosoftAccount
import com.treelaunch.zalith.feature.accounts.AccountUtils.Companion.isNoLoginRequired
import com.treelaunch.zalith.feature.accounts.AccountUtils.Companion.isOtherLoginAccount
import com.treelaunch.zalith.feature.accounts.AccountUtils.Companion.microsoftLogin
import com.treelaunch.zalith.feature.accounts.AccountUtils.Companion.otherLogin
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.setting.AllSettings
import com.treelaunch.zalith.task.TaskExecutors
import com.treelaunch.zalith.ui.dialog.TipDialog
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.authenticator.listener.DoneListener
import net.kdt.pojavlaunch.authenticator.listener.ErrorListener
import net.kdt.pojavlaunch.authenticator.microsoft.PresentedException
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

object AccountsManager {
    private val accountsLock = Any()
    private val accounts = CopyOnWriteArrayList<MinecraftAccount>()

    /**
     * The current account, cached so that the many reads on the user interface thread do not
     * each parse a file from disk. It is cleared when the account list is reloaded, so it cannot
     * outlive the list it points into.
     */
    @Volatile
    private var cachedCurrentAccount: MinecraftAccount? = null

    /** False when any account file failed to parse; callers must not derive deletions from a partial list. */
    @Volatile
    var accountsReadable: Boolean = true
        private set

    val doneListener by lazy {
        DoneListener { account ->
            TaskExecutors.runInUIThread {
                showToast(R.string.account_login_done, Toast.LENGTH_SHORT)
            }

            synchronized(accountsLock) {
                val alreadyKnown = accounts.any { it.uniqueUUID == account.uniqueUUID }
                if (!alreadyKnown) {
                    reloadInternal()
                    if (accounts.isEmpty()) setCurrentAccountLocked(account)
                }
            }
            // Posting is kept out of the lock: a listener that reads currentAccount again would
            // otherwise re-enter the account lock and deadlock the user interface thread.
            EventBus.getDefault().post(AccountUpdateEvent())
        }
    }

    val errorListener by lazy {
        ErrorListener { error ->
            ContextExecutor.executeTaskWithAllContext { context ->
                when (error) {
                    is PresentedException -> handlePresentedException(context, error)
                    else -> Tools.showError(context, error)
                }
            }
        }
    }

    @JvmOverloads
    fun performLogin(
        context: Context,
        minecraftAccount: MinecraftAccount,
        doneListener1: DoneListener = doneListener,
        errorListener1: ErrorListener = errorListener
    ) {
        // Every path must call exactly one callback. An unknown account type used to fall
        // through the when with no callback at all, leaving the login progress spinning
        // forever and Play looking dead.
        try {
            when {
                isNoLoginRequired(minecraftAccount) -> doneListener1.onLoginDone(minecraftAccount)
                isOtherLoginAccount(minecraftAccount) -> otherLogin(context, minecraftAccount, doneListener1, errorListener1)
                isMicrosoftAccount(minecraftAccount) -> microsoftLogin(context, minecraftAccount, doneListener1, errorListener1)
                else -> {
                    val error = IllegalStateException(
                        "Unknown account type: ${minecraftAccount.accountType}"
                    )
                    Logging.e("AccountsManager", "Login refused for unknown account type", error)
                    errorListener1.onLoginError(error)
                }
            }
        } catch (t: Throwable) {
            Logging.e("AccountsManager", "Login failed to start", t)
            errorListener1.onLoginError(
                if (t is Exception) t else RuntimeException(t.message, t)
            )
        }
    }

    private val reloadExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "accounts-reload").apply { isDaemon = true }
    }
    private val reloadQueued = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * Reload account files off the main thread (resume path). Repeat requests while a
     * reload is queued/running are coalesced into that one reload.
     */
    fun reloadAsync() {
        if (!reloadQueued.compareAndSet(false, true)) return
        reloadExecutor.execute {
            try {
                reload()
            } finally {
                reloadQueued.set(false)
            }
        }
    }

    fun reload() {
        synchronized(accountsLock) {
            reloadInternal()
        }
    }

    /**
     * The current account.
     *
     * Reading loads the account once and then caches it; the skin screen alone reads it half a
     * dozen times per refresh, so re-parsing its file every time would be a stall. The cache is
     * invalidated whenever the account list changes, so it never returns a stale account.
     */
    var currentAccount: MinecraftAccount?
        get() {
            cachedCurrentAccount?.let { return it }
            synchronized(accountsLock) {
                val loaded = MinecraftAccount.loadFromUniqueUUID(AllSettings.currentAccount.getValue())
                    ?: accounts.firstOrNull()
                cachedCurrentAccount = loaded
                return loaded
            }
        }
        set(value) {
            requireNotNull(value) { "Account cannot be null" }
            val changed: Boolean
            synchronized(accountsLock) {
                changed = cachedCurrentAccount?.uniqueUUID != value.uniqueUUID
                AllSettings.currentAccount.put(value.uniqueUUID).save()
                cachedCurrentAccount = value
            }
            // Posting outside the lock, see [doneListener].
            if (changed) EventBus.getDefault().post(AccountUpdateEvent())
        }

    /** Writes the current account while already holding [accountsLock]. */
    private fun setCurrentAccountLocked(value: MinecraftAccount) {
        AllSettings.currentAccount.put(value.uniqueUUID).save()
        cachedCurrentAccount = value
    }

    val allAccounts: List<MinecraftAccount>
        get() = synchronized(accountsLock) { accounts.toList() }

    fun hasMicrosoftAccount(): Boolean = synchronized(accountsLock) {
        accounts.any(::isMicrosoftAccount)
    }

    private fun reloadInternal() {
        // The cached current account points into the list being rebuilt; drop it so a later read
        // re-resolves from disk instead of returning an account that no longer exists.
        cachedCurrentAccount = null
        accounts.clear()
        accountsReadable = true
        File(PathManager.DIR_ACCOUNT_NEW).takeIf { it.exists() && it.isDirectory }
            ?.listFiles()
            ?.forEach { file ->
                try {
                    MinecraftAccount.parse(Tools.read(file))?.let {
                        if (!accounts.contains(it)) accounts.add(it)
                    }
                } catch (e: IOException) {
                    accountsReadable = false
                    Logging.e("AccountsManager", "Failed to read account file: ${file.name}", e)
                } catch (e: Exception) {
                    accountsReadable = false
                    Logging.e("AccountsManager", "Invalid account format in file: ${file.name}", e)
                }
            }
        Logging.i("AccountsManager", "Reloaded ${accounts.size} accounts")
    }

    private fun handlePresentedException(activity: Context, exception: PresentedException) {
        exception.cause?.let {
            Tools.showError(activity, exception.toString(activity), it)
        } ?: run {
            TipDialog.Builder(activity)
                .setTitle(R.string.generic_error)
                .setMessage(exception.toString(activity))
                .setWarning()
                .setConfirm(android.R.string.ok)
                .setShowCancel(false)
                .showDialog()
        }
    }
}