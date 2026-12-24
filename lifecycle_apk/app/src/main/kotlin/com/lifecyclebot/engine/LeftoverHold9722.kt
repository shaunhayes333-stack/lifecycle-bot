package com.lifecyclebot.engine

/**
 * V5.0.9722 — a saved "live position" the bot does not own.
 *
 * 24 Dec 16:33 (5.0.9720): canonical live rows 0, yet 47 coins read as open live positions. They are old saved rows with
 * no position ID and no canonical row or close (entries from 19 to 21 November), so RuntimeRetire8094, which needs a recorded close, kept
 * them, and PositionPersistence, which matches a removal on the position ID, could never drop them: every start restored
 * them. They took every one of the 12 live-stream slots (new coins refused STREAM_CAP_12/h47, so no trade tape), and one
 * of them (RoSeiV) asked for an emergency sale every 2 s, 250+ wallet reads in six minutes, while the free wallet
 * endpoints answered 429 and the wallet-blind door refused every buy.
 *
 * Nothing here books a trade, sells, or relaxes a stop on a holding: a row goes only when the wallet is proven not to hold
 * the coin. A coin the wallet does hold is adopted again by the wallet reconciler.
 */
object LeftoverHold9722 {
    /** A fresh buy may not have its canonical row or show in the wallet yet: only an older row is judged. */
    private const val MIN_AGE_MS = 60L * 60_000L
    private const val QUICK_SALE_TRIES = 20
    private const val UNBACKED_SALE_GAP_MS = 10_000L

    /** Pure: may this live row leave the runtime book? The wallet proof must be at least an hour newer than the entry. */
    fun retirable9722(entryTimeMs: Long, pendingVerify: Boolean, canonicalReady: Boolean, unfinishedCanonicalRow: Boolean,
                      transactionUnresolved: Boolean, frozenInWallet: Boolean, walletZeroProvenAtMs: Long): Boolean =
        entryTimeMs > 0L && !frozenInWallet && !pendingVerify && canonicalReady && !unfinishedCanonicalRow && !transactionUnresolved &&
            walletZeroProvenAtMs - entryTimeMs >= MIN_AGE_MS

    /** Pure: may a runtime live row with no canonical row hold one of the few live-stream slots? Only while it is fresh. */
    fun streams9722(entryTimeMs: Long, pendingVerify: Boolean, unfinishedCanonicalRow: Boolean, nowMs: Long): Boolean =
        unfinishedCanonicalRow || pendingVerify || nowMs - entryTimeMs < MIN_AGE_MS

    private class Refused(val inARow: Int, val lastAtMs: Long)
    private val refusedSales = java.util.concurrent.ConcurrentHashMap<String, Refused>()

    /** A sale of [mint] came back WAITING_POSITION_PROOF: no position could be reserved for it. */
    fun noteUnbackedSale9722(mint: String, nowMs: Long) {
        refusedSales.compute(mint) { _, was -> Refused((was?.inARow ?: 0) + 1, nowMs) }
    }

    /**
     * Is this sale request to be answered "still no position" without running it again? Only for a row older than an hour with no
     * canonical row behind it, after 20 such answers in a row, and then once every 10 s. A coin with a canonical row is never
     * held back: the moment one exists its count is dropped.
     */
    fun saleTooSoon9722(mint: String, entryTimeMs: Long, nowMs: Long, unfinishedCanonicalRow: () -> Boolean): Boolean {
        val was = refusedSales[mint] ?: return false
        if (was.inARow < QUICK_SALE_TRIES || nowMs - entryTimeMs < MIN_AGE_MS) return false
        if (unfinishedCanonicalRow()) { refusedSales.remove(mint); return false }
        return nowMs - was.lastAtMs < UNBACKED_SALE_GAP_MS
    }

    /**
     * Pure: how long a wallet endpoint is left out after a failure. A 401 / 403 is the provider refusing the key or the
     * caller, which the next read does not change: 30 s, 1, 2, 4, then 5 minutes. Anything else keeps the 30 s of 4595.
     */
    fun endpointCooldownMs9722(code: String, refusalsInARow: Int, normalMs: Long): Long =
        if (!refused9722(code)) normalMs
        else (normalMs shl (refusalsInARow - 1).coerceIn(0, 4)).coerceAtMost(5L * 60_000L)

    /** Pure: did the provider refuse the caller (not a rate limit, not an outage)? */
    fun refused9722(code: String): Boolean = code == "HTTP401" || code == "HTTP403"

    /** Pure: the owner action when Helius refuses the saved key, or null. */
    fun heliusRefusal9722(live: Boolean, http: Int): String? =
        if (live || (http != 401 && http != 403)) null
        else "Helius refuses the saved API key (HTTP $http): wallet reads, coin streams and fast sends lose their main provider. " +
            "Only the key's owner can fix it: open dashboard.helius.dev, check the key's access rules (allowed IPs / domains), the plan and " +
            "the key's status, or create a new key and save it in the app -> KeyValidator"
}
