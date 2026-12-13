package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** A pending debit or an unmatched ledger stamp can clear without changing any field in stateKey8372.
 * Only a reconciler that actually saw this transient state can request work. Never replay under a ledger lock. */
internal class SettlementWake9472 {
    private val serial = AtomicLong()
    private val waiter = AtomicReference<(() -> Unit)?>(null)

    fun beforeRead(): Long = serial.get()
    fun awaitSettlement(before: Long, schedule: () -> Unit) {
        waiter.compareAndSet(null, schedule)
        if (serial.get() != before) wake()
    }
    fun settled() {
        serial.incrementAndGet()
        wake()
    }
    fun clear() { waiter.set(null) }
    private fun wake() {
        val schedule = waiter.getAndSet(null) ?: return
        try { schedule() } catch (_: Exception) { waiter.compareAndSet(null, schedule) }
    }
    companion object { val paper = SettlementWake9472() }
}
