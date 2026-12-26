package com.lifecyclebot.engine

/**
 * A fill invalidates every earlier balance request, even one still waiting for an RPC.
 * A second request can finish first. Only an observed balance can replace a valid read.
 * The caller passes the connected wallet object by identity, never its key material.
 */
internal class WalletReadWindow {
    class Read internal constructor(val owner: Any, val epoch: Long, val order: Long)
    class Balance(val sol: Double, val atMs: Long)
    private var epoch = 0L
    private var order = 0L
    private var last: Read? = null
    private var balance: Balance? = null
    private var pendingOwner: Any? = null
    // Change both on settlement and on recovery. Neither the old allow nor an intervening
    // defer can be reused by the decision cache on the other side of this observation.
    @Volatile var revision = 0L
        private set

    @Synchronized fun afterFill(owner: Any): Read {
        invalidate()
        pendingOwner = owner
        revision++
        return begin(owner)
    }
    @Synchronized fun pending(owner: Any?): Boolean = owner != null && pendingOwner === owner
    @Synchronized fun accountChanged() { invalidate(); pendingOwner = null; revision++ }
    @Synchronized fun current(read: Read, connected: Any?): Boolean =
        read.owner === connected && read.epoch == epoch && read.order > (last?.order ?: 0L)


    @Synchronized fun invalidate() { epoch++; last = null; balance = null }
    @Synchronized fun begin(owner: Any) = Read(owner, epoch, ++order)

    @Synchronized fun cached(owner: Any?, nowMs: Long): Balance? =
        balance?.takeIf { owner != null && last?.owner === owner && nowMs - it.atMs in 0L until 25_000L }

    @Synchronized fun publish(read: Read, connected: Any?, amount: Double?, atMs: Long, write: (Balance) -> Unit): Boolean {
        if (!current(read, connected)) return false
        if (amount == null || !amount.isFinite() || amount < 0.0 || atMs <= 0L) return false
        val next = Balance(amount, atMs)
        val changed = pendingOwner != null || balance?.sol != next.sol
        write(next)
        last = read
        balance = next
        pendingOwner = null
        if (changed) revision++
        return true
    }

    companion object {
        fun settled(mode: String, side: String, proof: String, historical: Boolean): Boolean =
            !historical && mode.equals("live", true) &&
                (side.equals("BUY", true) || side.equals("SELL", true) || side.equals("PARTIAL_SELL", true)) &&
                (proof.equals("LIVE_FINALIZED", true) || proof.equals("LIVE_RECONCILED", true) ||
                    proof.equals("LIVE_BALANCE_CONFIRMED", true))
    }
}
