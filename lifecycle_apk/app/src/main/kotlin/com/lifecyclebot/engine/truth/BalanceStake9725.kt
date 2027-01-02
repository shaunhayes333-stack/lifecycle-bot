package com.lifecyclebot.engine.truth

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9725 §BALANCE_STAKE (R200, supersedes R142 and R190 as the live order's size). Owner, 24 December 2026: "trade sizing is
 * too small. its literally trading with $1", then, choosing between 10 %, 17 % and 25 % of the balance: "17% of balance".
 *
 *   balance   LiveRiskPolicy7807's live equity: free SOL plus the cost still deployed in open live positions, so the second and
 *             third buys are not cut because the first is open. The stake grows and shrinks with it.
 *   cuts      what this order can do to the wallet: lane position cap, lane book room, pool and curve depth, the hard loss at the
 *             stop, cash that can be spent. When one binds it is counted by name below.
 *   no cut    a lane's, a setup's or the book's past results. They are other coins' trades (owner: no aggregate authority).
 */
object BalanceStake9725 {
    private const val SHARE_9725 = 0.17
    const val LABEL_9725 = "BALANCE_STAKE_9725"

    private val sealed = AtomicLong(0)
    private val full = AtomicLong(0)
    private val cutBy = ConcurrentHashMap<String, AtomicLong>()
    private val aboveBy = ConcurrentHashMap<String, AtomicLong>()
    @Volatile private var last = "-"

    /** Pure: the stake for a balance of [equitySol]; 0 when the balance is not known. */
    fun stakeSol9725(equitySol: Double): Double =
        if (equitySol.isFinite() && equitySol > 0.0) equitySol * SHARE_9725 else 0.0

    /** Pure (V5.0.10019): on a 0.10–0.50 SOL wallet a native-qualified order is not shaped under 0.015 SOL; first two positions only. */
    fun smallWalletFloor10019(equitySol: Double, minExecutableSol: Double, openLive: Int, nativeQualified: Boolean): Double =
        if (nativeQualified && openLive in 0 until 2 && equitySol >= 0.10 && equitySol <= 0.50) maxOf(minExecutableSol, 0.015) else 0.0

    /** Pure: the wallet share the seal and the executor check, lifted so [stakeSol] fits the free cash; 1.0 at most. */
    fun walletShare9725(configured: Double, stakeSol: Double, cashSol: Double): Double =
        if (!stakeSol.isFinite() || stakeSol <= 0.0 || !cashSol.isFinite() || cashSol <= 0.0) configured
        else maxOf(configured, minOf(1.0, stakeSol / cashSol * (1.0 + 1e-9)))

    /** A balance order remains risk-sized even if the only legal ticket was the approved minimum.
     * Reapplying lane multipliers here could shrink it below that floor and demand another promotion. */
    fun sized9725(d: LiveRiskPolicy7807.Decision?): Boolean = d != null && d.open && LABEL_9725 in d.labels &&
        (d.reason == "OPEN_7807" || d.reason == "OPEN_RISK_SAFE_MIN_PROMOTED_7840" ||
            d.reason == "OPEN_RISK_SAFE_COST_FLOOR_PROMOTED_8269")

    /** One sealed live order: what it was asked, what was sealed, and what cut it. */
    fun note9725(mint: String, lane: String, equitySol: Double, sealedSol: Double, binding: String) {
        val stake = stakeSol9725(equitySol)
        sealed.incrementAndGet()
        when {
            sealedSol > stake + 1e-9 -> aboveBy.computeIfAbsent(binding.take(40)) { AtomicLong(0) }.incrementAndGet()
            sealedSol + 1e-9 < stake -> cutBy.computeIfAbsent(binding.take(40)) { AtomicLong(0) }.incrementAndGet()
            else -> full.incrementAndGet()
        }
        last = String.format(Locale.US, "%s %s balance=%.4f stake=%.4f sealed=%.4f", mint.take(8), lane, equitySol, stake, sealedSol)
    }

    fun line9725(): String = "balanceStake9725{share=${(SHARE_9725 * 100).toInt()}% sealed=${sealed.get()} full=${full.get()} " +
        "aboveBy=${aboveBy.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}:${it.value.get()}" }.ifBlank { "-" }} " +
        "cutBy=${cutBy.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}:${it.value.get()}" }.ifBlank { "-" }} last=$last}"
}
