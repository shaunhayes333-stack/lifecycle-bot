package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9729 — how long a read of a streamed account is known to still hold. Owner, 25 Dec: stops and profit locks must fire.
 *
 * A node sends an account's new state on every change. While a subscription is open and its socket keeps bringing messages,
 * silence about one account means it did not change. The exits treated that silence as a missing price: after 5 s the profit
 * lock, and after 20 s the stop, had nothing to compare. A coin that crashes goes quiet, so both went blind exactly then (the
 * report of 25 Dec: 5,054 lock polls without a value against 58 with one; 4PFY sat two minutes under its -15 % stop).
 *
 * One instance per socket. A read counts only if it was made after the subscription began and after the account's last message.
 */
internal class AccountQuiet9729 {
    private val since = ConcurrentHashMap<String, Long>()
    private val changed = ConcurrentHashMap<String, Long>()
    @Volatile private var lastMessageMs = 0L

    /** The node confirmed the subscription of [account]. */
    fun subscribed(account: String, nowMs: Long) { since.putIfAbsent(account, nowMs) }
    fun unsubscribed(account: String) { since.remove(account); changed.remove(account) }
    /** The connection ended: nothing is known until the accounts are subscribed and read again. */
    fun ended() { since.clear(); changed.clear(); lastMessageMs = 0L }
    /** A message about [account] arrived; the read it leads to must be at or after [nowMs]. */
    fun changed(account: String, nowMs: Long) { changed[account] = nowMs }
    /** Any message arrived at [arrivedMs] and has been filed. */
    fun message(arrivedMs: Long) { if (arrivedMs > lastMessageMs) lastMessageMs = arrivedMs }

    /** The time through which a read of all [accounts] at [readAtMs] is known unchanged; 0 = this socket does not say. */
    fun holdsThrough(readAtMs: Long, vararg accounts: String): Long {
        val last = lastMessageMs
        if (last <= readAtMs || accounts.isEmpty()) return 0L
        for (a in accounts) {
            val from = since[a] ?: return 0L
            if (from > readAtMs || (changed[a] ?: 0L) > readAtMs) return 0L
        }
        return last
    }
}
