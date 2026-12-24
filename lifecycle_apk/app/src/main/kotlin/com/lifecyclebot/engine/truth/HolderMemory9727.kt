package com.lifecyclebot.engine.truth

import java.math.BigInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9727 §A_FACT_THAT_DOES_NOT_CHANGE_IS_READ_ONCE — repair order P0-02 / P0-08; owner, 24 Dec: "theres too much being
 * reread constantly that has no use or benefit".
 *
 * 24 Dec, 5.0.9724, 27 minutes: the holder read ([OnChainHolderConcentration7379]) sent about 12,800 of the app's 18,390
 * Helius calls. Every read of a coin asked again for its total supply, for the owner of each listed token account and for the
 * program behind each owner, and 1,017 reads were of coins whose whole supply sits in their curve: nobody holds them, which
 * is a complete answer, yet each was asked again after 15 seconds.
 *
 * Only the LIST of largest accounts says who holds a coin now, and it is still read as often as before. What is kept here is
 * what cannot move between two of those lists: an account's owner, an owner's program, and "nobody holds it" until somebody
 * trades it. A failed or partial read is never kept.
 */
internal object HolderMemory9727 {
    private const val KEPT = 4_000
    private const val FACT_MS = 30 * 60_000L
    /** An empty coin is asked again after this even without a trade the phone saw (tokens can also be sent). */
    internal const val EMPTY_MS = 120_000L

    private class Fact(val value: String, val atMs: Long)
    private class Kept<V> : LinkedHashMap<String, V>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>): Boolean = size > KEPT
    }

    private val ownerOf = Kept<Fact>()
    private val programOf = Kept<Fact>()
    private val emptyAt = Kept<Long>()
    private val served = AtomicLong(0L)
    private val asked = AtomicLong(0L)
    private val emptySkips = AtomicLong(0L)
    private val joined = AtomicLong(0L)

    /** What [kept] knows of [keys], completed by [read] for the rest. A key that could not be read is absent, as it was. */
    private fun complete(kept: Kept<Fact>, keys: List<String>, nowMs: Long, read: (List<String>) -> Map<String, String>?): Map<String, String> {
        val out = HashMap<String, String>()
        synchronized(kept) { for (k in keys) kept[k]?.takeIf { nowMs - it.atMs in 0L until FACT_MS }?.let { out[k] = it.value } }
        val unknown = keys.filter { it !in out }
        served.addAndGet((keys.size - unknown.size).toLong())
        if (unknown.isEmpty()) return out
        asked.addAndGet(unknown.size.toLong())
        val got = read(unknown) ?: return out
        synchronized(kept) { for ((k, v) in got) if (v.isNotBlank()) kept[k] = Fact(v, nowMs) }   // "no such account" can change
        out.putAll(got)
        return out
    }

    /** Every account's owner, or null when any account was left unread. */
    fun owners(accounts: List<String>, nowMs: Long, read: (List<String>) -> Map<String, String>?): Map<String, String>? =
        complete(ownerOf, accounts, nowMs, read).takeIf { it.keys.containsAll(accounts) }

    fun programs(owners: List<String>, nowMs: Long, read: (List<String>) -> Map<String, String>?): Map<String, String> =
        complete(programOf, owners, nowMs, read)

    /** The coin's exact supply when the mint itself was read inside [maxAgeMs]. */
    fun supply(mint: String, nowMs: Long, maxAgeMs: Long): BigInteger? = MintSupply8418.of8418(mint)
        ?.takeIf { MintSupply8418.chainRead8418(mint) && nowMs - it.observedAtMs in 0L..maxAgeMs }?.rawAmount?.takeIf { it.signum() > 0 }

    /** A complete list showed only venues and burned tokens. */
    fun noteEmpty(mint: String, asOfMs: Long) { synchronized(emptyAt) { emptyAt[mint] = asOfMs } }

    /** Pure: is "nobody holds it", read at [emptyAtMs], still the coin's state after its last trade [lastTradeMs]? */
    internal fun stillEmpty(emptyAtMs: Long?, lastTradeMs: Long?, nowMs: Long): Boolean =
        emptyAtMs != null && nowMs - emptyAtMs in 0L until EMPTY_MS && (lastTradeMs == null || lastTradeMs <= emptyAtMs)

    fun empty(mint: String, nowMs: Long): Boolean {
        val at = synchronized(emptyAt) { emptyAt[mint] } ?: return false
        val still = stillEmpty(at, TradeTape8100.lastExecutedAt9727(mint), nowMs)
        if (still) emptySkips.incrementAndGet()
        return still
    }

    fun noteJoined() { joined.incrementAndGet() }

    fun statusLine(): String = "holderFacts9727{served=${served.get()} asked=${asked.get()} emptySkips=${emptySkips.get()} joined=${joined.get()}}"

    internal fun resetForTest() {
        synchronized(ownerOf) { ownerOf.clear() }; synchronized(programOf) { programOf.clear() }; synchronized(emptyAt) { emptyAt.clear() }
        served.set(0L); asked.set(0L); emptySkips.set(0L); joined.set(0L)
    }
}
