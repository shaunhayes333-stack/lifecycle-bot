package com.lifecyclebot.perps

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One generation at a time. Revocation immediately closes the order gate and wakes a
 * sleeping worker. A worker awaiting a receipt finishes its own bookkeeping before
 * the next generation can enter. Never block the settings or service thread on it.
 */
internal class CryptoWorker9764(
    private val scope: CoroutineScope,
    private val generationNow: () -> Long,
) {
    internal inner class Run(val generation: Long) {
        internal val retired = CompletableDeferred<Unit>()
        fun current(): Boolean = !retired.isCompleted && generation == generationNow()

        suspend fun waitTick(ms: Long): Boolean {
            if (!current()) return false
            withTimeoutOrNull(ms) { retired.await() }
            return current()
        }
    }

    private var tail: Job? = null
    @Volatile private var requested: Run? = null
    @Volatile private var executing: Run? = null

    fun ticket(): Run? = executing?.takeIf { it.current() }
    fun active(): Boolean = ticket() != null

    @Synchronized
    fun start(generation: Long, work: suspend Run.() -> Unit) {
        if (generation == 0L || generation != generationNow()) return
        if (requested?.generation == generation && tail?.isActive == true) return
        retire()
        val previous = tail
        val run = Run(generation)
        requested = run
        tail = scope.launch {
            previous?.join()
            if (!run.current()) return@launch
            executing = run
            try { run.work() } finally {
                run.retired.complete(Unit)
                executing = null
            }
        }
    }

    @Synchronized
    fun retire() {
        requested?.retired?.complete(Unit)
        requested = null
    }

    companion object {
        fun sameBook(paper: Boolean, epoch: Long, currentPaper: Boolean, currentEpoch: Long, paperOnly: Boolean): Boolean =
            paper == currentPaper && epoch == currentEpoch && (!paperOnly || paper)

        /** BotService.isRuntimeActive() also includes STARTING and a draining loop. */
        fun generation(id: Long, running: Boolean, loopActive: Boolean, stopping: Boolean, ready: Boolean): Long =
            if (id > 0L && running && loopActive && !stopping && ready) id else 0L
    }
}

/** Bind one pass to its original worker and paper/live book, even across a round trip.
 * Only use read for observations. A submitted trade must always finish its receipt.
 */
internal class CryptoScan9769(
    private val owner: CryptoWorker9764.Run,
    private val epochNow: () -> Long,
) {
    val epoch = epochNow()
    fun current(): Boolean = owner.current() && epoch == epochNow()

    suspend inline fun <T : Any> read(fetch: () -> T): T? {
        if (!current()) return null
        val result = fetch()
        return if (current()) result else null
    }
}
