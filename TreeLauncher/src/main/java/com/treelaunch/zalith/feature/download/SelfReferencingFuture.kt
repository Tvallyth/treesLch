package com.treelaunch.zalith.feature.download

import com.treelaunch.zalith.feature.log.Logging.i
import okhttp3.internal.notify
import okhttp3.internal.wait
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future

class SelfReferencingFuture(private val mFutureInterface: FutureInterface) {
    private val mFutureLock = Any()
    private var mMyFuture: Future<*>? = null

    fun startOnExecutor(executorService: ExecutorService): Future<*> {
        val future = executorService.submit { this.run() }
        synchronized(mFutureLock) {
            mMyFuture = future
            mFutureLock.notify()
        }
        return future
    }

    private fun run() {
        try {
            synchronized(mFutureLock) {
                // wait() may return spuriously; a single if used to leave mMyFuture null and the
                // !! below threw on the download executor thread.
                while (mMyFuture == null) mFutureLock.wait()
            }
            val future = mMyFuture ?: return
            mFutureInterface.run(future)
        } catch (e: InterruptedException) {
            i("SelfReferencingFuture", "Interrupted while acquiring own Future")
        }
    }

    interface FutureInterface {
        fun run(myFuture: Future<*>)
    }
}
