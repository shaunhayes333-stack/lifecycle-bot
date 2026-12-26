package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LiveBootRecovery8074

/**
 * A wallet answer is a reason to examine the same mint again, never an admission.
 * Reuse the service clock and ordinary worker slots. Never retain a token snapshot,
 * old size, transaction or wallet key. Only the original runtime and owner may resume.
 */
internal class WalletRecoveryReviews {
    internal class Wait(val mint: String, val generation: Long, val owner: Any, val sinceMs: Long,
                        val priorTokenReadMs: Long?) {
        var leased = false
        var attempts = 0
    }

    private val waiting = LinkedHashMap<String, Wait>()
    @Synchronized internal fun park(mint: String, generation: Long, owner: Any, at: Long, priorTokenReadMs: Long?) {
        if (mint.isBlank() || generation <= 0L || at <= 0L) return
        val prior = waiting[mint]
        if (prior != null && prior.generation == generation && prior.owner === owner &&
            at - prior.sinceMs in 0L..WINDOW && !prior.leased &&
            (priorTokenReadMs == null || prior.priorTokenReadMs == priorTokenReadMs)) return
        if (prior == null && waiting.size >= 128) waiting.remove(waiting.keys.first())
        waiting[mint] = Wait(mint, generation, owner, at, priorTokenReadMs)
    }

    @Synchronized internal fun claim(generation: Long, owner: Any, at: Long, ready: (Wait) -> Boolean): Wait? {
        val iter = waiting.values.iterator()
        while (iter.hasNext()) {
            val w = iter.next()
            if (w.generation != generation || w.owner !== owner || at - w.sinceMs !in 0L..WINDOW) {
                iter.remove()
            } else if (!w.leased && ready(w)) {
                w.leased = true
                w.attempts++
                return w
            }
        }
        return null
    }
    @Synchronized internal fun current(w: Wait, now: Long): Boolean =
        w.leased && waiting[w.mint] === w && now - w.sinceMs in 0L..WINDOW

    @Synchronized internal fun finish(w: Wait, retained: Boolean) {
        if (waiting[w.mint] !== w) return
        if (retained || w.attempts >= 3) waiting.remove(w.mint)
        else w.leased = false
    }
    @Synchronized internal fun empty() = waiting.isEmpty()

    companion object {
        private const val WINDOW = 120_000L // same horizon as a late proof
        private val reviews = WalletRecoveryReviews()
        internal fun waiting(mint: String, tokens: Boolean) {
            if (!RuntimeModeAuthority.isLive()) return
            val wallet = WalletManager.getWallet() ?: return
            val prior = if (tokens) WalletAccountCache.evidence()?.takeIf { it.owner == wallet.publicKeyB58 }?.observedAtMs ?: 0L else null
            reviews.park(mint, BotRuntimeController.currentGeneration(), wallet, System.currentTimeMillis(), prior)
        }

        internal fun proofReady(w: Wait, at: Long, tokenAt: Long?, cash: Double?, blind: Boolean, pending: Boolean): Boolean {
            if (blind || pending) return false
            val prior = w.priorTokenReadMs
            return if (prior == null) cash != null && cash.isFinite() && cash > 0.0
            else tokenAt != null && tokenAt > prior && at - tokenAt in 0L..WINDOW
        }

        private fun ready(w: Wait, at: Long): Boolean {
            val wallet = WalletManager.getWallet() ?: return false
            if (wallet !== w.owner || !BotRuntimeController.isLiveGeneration(w.generation) || !RuntimeModeAuthority.isLive()) return false
            val tokenAt = WalletAccountCache.evidence()?.takeIf { it.owner == wallet.publicKeyB58 }?.observedAtMs
            return proofReady(w, at, tokenAt, WalletManager.reportBalance(at), LiveBootRecovery8074.blindNow(at),
                WalletManager.liveBuyBalancePending())
        }

        internal fun next(generation: Long, now: Long): Wait? {
            if (reviews.empty() || !RuntimeModeAuthority.isLive() || !BotRuntimeController.isLiveGeneration(generation)) return null
            val owner = WalletManager.getWallet() ?: return null
            return reviews.claim(generation, owner, now) { ready(it, now) }
        }
        internal fun valid(w: Wait, now: Long): Boolean = reviews.current(w, now) && ready(w, now)
        internal fun done(w: Wait, retained: Boolean) = reviews.finish(w, retained)
    }
}
