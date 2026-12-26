package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicReference

/** A completed forensic publication can wake one waiting observer between periodic ticks.
 * No verdict is transported. The observer still has to read current proof for its own window. */
internal class PublicationRetick9743 {
    private val waiter = AtomicReference<Runnable?>()

    fun arm(task: Runnable) { waiter.set(task) }
    fun disarm(task: Runnable) { waiter.compareAndSet(task, null) }

    fun published() {
        // No allocations on the normal path. Never run the observer on the publisher.
        waiter.getAndSet(null)?.run()
    }
}
