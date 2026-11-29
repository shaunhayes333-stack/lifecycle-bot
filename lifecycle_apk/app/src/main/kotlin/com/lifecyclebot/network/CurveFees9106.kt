package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9106 §EVERY_CURVE_TRADE_STATES_ITS_OWN_FEE — owner, 30 Nov 05:21: "do a deep forensic learning dive on the pumpfun
 * documents ... to maximise trading profits".
 *
 * pump.fun's fee page (30 Nov 2026): a bonding-curve trade pays 1.25 % (0.95 protocol + 0.30 creator); a Custom Pair coin
 * pays the same on its curve and a flat 0.30 % in its migrated pool; a Custom Pair coin with Holder Rewards replaces the
 * creator fee with a rate its creator set once, 0.01 % to 3 %, on the curve and in the pool. The bot's cost model charges
 * every curve trade 1.25 % (PaperVenueCost7287).
 *
 * The program's TradeEvent states what each trade paid: fee_basis_points (u64 @161) and creator_fee_basis_points (u64
 * @209) in the fixed part (the fields between real_token_reserves @121 and the 258-byte end sum to exactly that layout),
 * and cashback_fee_bps / buyback_fee_bps after the instruction name. This object keeps what each coin's last trade stated
 * and counts the combinations, SOL curves apart from paired ones. A record: nothing reads it for a decision yet.
 */
object CurveFees9106 {
    private const val CAP_9106 = 6_000
    private const val MAX_BPS_9106 = 2_000L
    private val byMint = ConcurrentHashMap<String, Int>()            // protocol + creator bps the coin's last trade stated
    private val combos = ConcurrentHashMap<String, AtomicLong>()     // "SOL:95+30" -> trades
    private val unreadable = AtomicLong(0L)

    /** The stated fee of one decoded TradeEvent (bps): protocol + creator, and the cashback / buyback rates beside them. */
    data class Stated9106(val protocolBps: Int, val creatorBps: Int, val cashbackBps: Int, val buybackBps: Int)

    private fun u64(b: ByteArray, off: Int): Long {
        var v = 0L
        for (k in 7 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xFF)
        return v
    }

    /** Pure: the fees a TradeEvent's own bytes state, or null (an event older than the fee fields, or an implausible value). */
    fun stated9106(b: ByteArray): Stated9106? {
        if (b.size < 258) return null
        val protocol = u64(b, 161); val creator = u64(b, 209)
        if (protocol !in 0L..MAX_BPS_9106 || creator !in 0L..MAX_BPS_9106) return null
        var cashback = 0L; var buyback = 0L
        if (b.size >= 262) {
            var nameLen = 0L
            for (k in 3 downTo 0) nameLen = (nameLen shl 8) or (b[258 + k].toLong() and 0xFF)
            val at = 262 + nameLen.toInt() + 1                       // ix_name, mayhem_mode u8
            if (nameLen in 0L..64L && b.size >= at + 32) {
                cashback = u64(b, at); buyback = u64(b, at + 16)    // cashback_fee_bps, cashback, buyback_fee_bps, buyback_fee
                if (cashback !in 0L..MAX_BPS_9106 || buyback !in 0L..MAX_BPS_9106) { cashback = 0L; buyback = 0L }
            }
        }
        return Stated9106(protocol.toInt(), creator.toInt(), cashback.toInt(), buyback.toInt())
    }

    /** HeliusCurveTape8354: one taped curve trade of [mint] (quote kind [quoteKind]) and its event bytes' stated fee. */
    fun note9106(mint: String, quoteKind: String, stated: Stated9106?) {
        if (stated == null) { unreadable.incrementAndGet(); return }
        if (byMint.size > CAP_9106 && !byMint.containsKey(mint)) byMint.keys.take(CAP_9106 / 10).forEach { byMint.remove(it) }
        byMint[mint] = stated.protocolBps + stated.creatorBps
        val key = (if (quoteKind == QuoteTruth8952.SOL) "SOL" else "PAIRED") + ":${stated.protocolBps}+${stated.creatorBps}" +
            (if (stated.cashbackBps > 0 || stated.buybackBps > 0) "(cb${stated.cashbackBps},bb${stated.buybackBps})" else "")
        if (combos.size < 120 || combos.containsKey(key)) combos.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
    }

    /** The protocol + creator fee (bps) [mint]'s last curve trade stated, or null when none was read. */
    fun totalBps9106(mint: String): Int? = byMint[mint.trim()]

    fun statusLine9106(): String {
        val over = byMint.values.count { it > 125 }
        return "curveFees9106[coins=${byMint.size} coinsOver125bps=$over unreadable=${unreadable.get()} trades{" +
            combos.entries.sortedByDescending { it.value.get() }.take(14).joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} rule=the protocol+creator fee (bps) each pump.fun curve trade states in its own event, SOL curves and paired ones; a record, the cost model still charges 125]"
    }

    internal fun resetForTest9106() { byMint.clear(); combos.clear(); unreadable.set(0L) }
}
