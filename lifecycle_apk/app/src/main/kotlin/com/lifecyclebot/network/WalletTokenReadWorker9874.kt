package com.lifecyclebot.network

import java.util.concurrent.*

/**
 * The wallet snapshot has one wire owner (WalletTokenReadGate8268). An
 * admission/reconciliation waiter's deadline isn't that owner's deadline.
 * Only the transport ladder controls the wire timeout; there is deliberately
 * no cancellation method on this waiting handle. Queue saturation is explicit.
 */
internal object WalletTokenReadWorker9874 {
    private val executor = ThreadPoolExecutor(
        2, 2, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(2),
        ThreadFactory { r -> Thread(r, "wallet-snapshot-wire-9874").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    ).apply { allowCoreThreadTimeOut(true) }

    internal class Pending<T>(private val future: Future<T>) {
        fun await(): T = try {
            future.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw e
        }
    }

    fun <T> submit(read: () -> T): Pending<T> =
        Pending(executor.submit(Callable { read() }))
}
