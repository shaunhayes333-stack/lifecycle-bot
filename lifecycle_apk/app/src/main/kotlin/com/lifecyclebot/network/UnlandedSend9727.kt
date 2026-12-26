package com.lifecyclebot.network

/**
 * V5.0.9727 §A_SENT_SELL_IS_PUSHED_UNTIL_IT_LANDS_OR_DIES — P0-04 of the 24 Dec repair order. The confirmation wait re-sent the
 * same signed bytes for 25 s and only asked whether they had expired after 30 s. 24 Dec 5mvYp9Wv: sent +16.7 s, failed
 * +57.9 s, the next signature landed in 2.9 s; ESDSyW4K: sent +16.1 s, landed +71.4 s on the second. The bytes are now
 * re-sent for as long as they can still land, and expiry is asked from 10 s. The same bytes carry one signature, so they land
 * at most once, and a new sell is still signed only when the old one is proven dead (SignedTxLedger8085.expiredProven).
 */
object UnlandedSend9727 {
    private const val FIRST_RESEND_MS = 1_500L
    private const val RESEND_EVERY_MS = 2_000L
    private const val ASK_EXPIRY_AFTER_MS = 10_000L
    private const val ASK_EXPIRY_EVERY_MS = 4_000L

    /** Pure: re-send now, [elapsedMs] after the wait began and [sinceLastMs] after the last send? */
    fun resend(elapsedMs: Long, sinceLastMs: Long): Boolean = elapsedMs >= FIRST_RESEND_MS && sinceLastMs >= RESEND_EVERY_MS

    /** Pure: ask the chain whether the signature's blockhash has expired? */
    fun askExpiry(elapsedMs: Long, sinceLastMs: Long): Boolean = elapsedMs > ASK_EXPIRY_AFTER_MS && sinceLastMs >= ASK_EXPIRY_EVERY_MS

    /**
     * Pure (V5.0.9742): seconds to the next look at a send whose own wait has ended. A sale is looked at every 3 s for its first
     * two minutes, because no new sale is signed until the old one is proven dead; it was every 15 s. 26 Dec, 7H9uoaK9: sent at
     * +26.0 s, its wait ended at +47.2 s, the sale that landed was signed at +108 s.
     */
    fun nextLookS9742(side: String, sinceFirstLookMs: Long): Long = if (side == "SELL" && sinceFirstLookMs in 0L until 120_000L) 3L else 15L
}
