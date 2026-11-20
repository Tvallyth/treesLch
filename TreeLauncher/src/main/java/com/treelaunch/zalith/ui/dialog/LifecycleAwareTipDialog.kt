package com.treelaunch.zalith.ui.dialog

import android.annotation.SuppressLint
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.treelaunch.zalith.task.TaskExecutors
import java.util.concurrent.atomic.AtomicBoolean

abstract class LifecycleAwareTipDialog: LifecycleEventObserver {
    private var mLifecycle: Lifecycle? = null
    private var mDialog: TipDialog? = null
    private var mLifecycleEnded = false

    /**
     * Show the lifecycle-aware dialog.
     * Note that the DialogCreator may not be always invoked.
     * @param lifecycle the lifecycle to follow
     * Note that any dismiss listeners added to the dialog must be wrapped
     * with wrapDismissListener().
     */
    @SuppressLint("CheckResult")
    fun show(lifecycle: Lifecycle, builder: TipDialog.Builder) {
        this.mLifecycleEnded = false
        this.mLifecycle = lifecycle.apply {
            if (currentState == Lifecycle.State.DESTROYED) {
                mLifecycleEnded = true
                dialogHidden(true)
                return
            }
            builder.setDialogDismissListener {
                dispatchDialogHidden()
                true
            }
            addObserver(this@LifecycleAwareTipDialog)
        }
        mDialog = builder.buildDialog().apply {
            show()
        }
    }

    /**
     * Invoked when the dialog gets hidden either by cancel()/dismiss(), or if a lifecycle event
     * happens.
     * @param lifecycleEnded if the dialog was hidden due to a lifecycle event
     */
    protected abstract fun dialogHidden(lifecycleEnded: Boolean)

    private fun dispatchDialogHidden() {
        com.treelaunch.zalith.feature.log.Logging.w("LifecycleAwareTipDialog", "Dialog host is gone")
        dialogHidden(mLifecycleEnded)
        mLifecycle!!.removeObserver(this)
    }

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_DESTROY) {
            // Set the flag BEFORE dismiss(): dismiss fires the listener that reads it.
            mLifecycleEnded = true
            mDialog?.dismiss()
        }
    }

    companion object {
        @JvmStatic
        fun haltOnDialog(lifecycle: Lifecycle, builder: TipDialog.Builder): Boolean {
            val waitLock = Object()
            val hasLifecycleEnded = AtomicBoolean(false)

            // This runnable is moved here in order to reduce bracket/lambda hell
            val showDialogRunnable = Runnable {
                val dialogBuilder: LifecycleAwareTipDialog =
                    object : LifecycleAwareTipDialog() {
                        override fun dialogHidden(lifecycleEnded: Boolean) {
                            hasLifecycleEnded.set(lifecycleEnded)
                            synchronized(waitLock) { waitLock.notifyAll() }
                        }
                    }
                dialogBuilder.show(lifecycle, builder)
            }
            synchronized(waitLock) {
                TaskExecutors.runInUIThread(showDialogRunnable)
                // Never block forever if the dialog host disappears without a callback.
                var waited = 0L
                while (!hasLifecycleEnded.get() && waited < 30_000L) {
                    waitLock.wait(500L)
                    waited += 500L
                }
            }
            return hasLifecycleEnded.get()
        }
    }
}