package com.lifecyclebot.util

import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * V5.0.9728 §A_POOL_WITH_NOTHING_TO_DO_HOLDS_NO_THREADS — the phone held 437 live threads (5.0.9727, 24 Dec), most of them parked
 * in pools built by Executors.newSingleThreadExecutor / newFixedThreadPool, which never let one go. Each keeps its stack and is
 * stopped and walked by every collection. These two are those pools with the same size, order and queue; a thread idle for
 * [IDLE_S_9728] ends and the next task starts a new one. Stop, sell, close and shutdown pools are not built here.
 */
internal object IdleThreads9728 {
    private const val IDLE_S_9728 = 20L

    fun fixed(n: Int, factory: ThreadFactory): ExecutorService =
        ThreadPoolExecutor(n, n, IDLE_S_9728, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>(), factory).apply { allowCoreThreadTimeOut(true) }

    /** An existing pool, unchanged but for its idle threads. */
    fun release(pool: ThreadPoolExecutor) {
        if (pool.getKeepAliveTime(TimeUnit.MILLISECONDS) <= 0L) pool.setKeepAliveTime(IDLE_S_9728, TimeUnit.SECONDS)
        pool.allowCoreThreadTimeOut(true)
    }

    fun single(factory: ThreadFactory): ExecutorService = fixed(1, factory)
}
