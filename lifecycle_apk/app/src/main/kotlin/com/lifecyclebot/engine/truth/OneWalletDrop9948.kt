package com.lifecyclebot.engine.truth

/**
 * V5.0.9948 §NO_BUY_WHILE_ONE_WALLET_CAN_CRASH_THE_COIN (R941) — owner, 31 Dec 2026 (main channel, answering the
 * concentration question, option 2 "Wait on any coin: no buy while one wallet's sale could drop the price 75 % or more"): "2".
 *
 * mimbo (pAbky8RW..pump, chain tape 30 Dec): two early wallets held most of the supply bought on its curve (HXos9G 388 M tokens
 * for 59 SOL at +31 s, 8oi3cD 373 M for 15.98 SOL); at 19 min one sale of about 90 SOL into its 103.6 SOL pool took the price
 * down 97 % in about 3 s. No exit survives that: the price is gone in one transaction.
 *
 * So no lane buys a coin, at any age, while the largest bag any one wallet holds in it could, sold at once into the coin's
 * present venue, drop its price by [DROP_9948] or more. Per coin only:
 *  - the bag: the larger of the coin's own wallets from its decoded trades since birth (LaunchFacts8840, the creator included)
 *    and its chain holder read's largest wallet (OnChainHolderConcentration7379, curve and pool vaults excluded);
 *  - the venue: its curve's reserves (CurveReserves7951, a sale can take only the curve's real SOL) or its pool's
 *    (OnChainDepth8038); the fall is the constant-product price after that sale.
 * Unread (no bag or no venue) does not wait here: the coin's other reads decide. The wait ends when the wallet sells or the
 * venue deepens; the coin is read again on its next look.
 */
object OneWalletDrop9948 {
    /** The price fall one wallet's whole sale must not be able to cause. */
    private const val DROP_9948 = 0.75
    const val REASON_9948 = "ONE_WALLET_CAN_DROP_75PCT_9948"
    private const val VENUE_MAX_AGE_MS_9948 = 60_000L
    private const val HOLDER_MAX_AGE_MS_9948 = 10L * 60_000L

    /**
     * Pure: the share by which the price falls if [bag] tokens are sold at once into a constant-product venue of [vSol] SOL
     * and [vTok] tokens of which only [drainableSol] can be taken (a curve's real SOL; a pool's whole SOL). 0 when unread.
     */
    fun drop9948(bag: Double, vSol: Double, vTok: Double, drainableSol: Double): Double {
        if (!(bag > 0.0) || !(vSol > 0.0) || !(vTok > 0.0) || !(drainableSol > 0.0)) return 0.0
        val floorSol = (vSol - drainableSol).coerceAtLeast(0.0)
        val maxTok = if (floorSol > 0.0) vSol * vTok / floorSol else Double.POSITIVE_INFINITY
        val after = minOf(vTok + bag, maxTok)
        val r = vTok / after
        return (1.0 - r * r).coerceIn(0.0, 1.0)
    }

    /** Pure: the reason to wait when [drop] reaches the bar, else null. */
    fun wait9948(drop: Double): String? = if (drop.isFinite() && drop >= DROP_9948) REASON_9948 else null

    /** The largest bag (tokens) one wallet holds in [mint] by the coin's own reads, or null when neither is read. */
    internal fun largestBag9948(ts: com.lifecyclebot.data.TokenState, nowMs: Long): Double? {
        val pump = try { com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(ts.mint) } catch (_: Throwable) { false }
        val supply = if (pump) LaunchFacts8840.SUPPLY_TOKENS else ts.mintSupply8418?.let { s ->
            s.rawAmount.toBigDecimal().movePointLeft(s.decimals).toDouble() }?.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
        val own = try { LaunchFacts8840.snapshot8840(ts.mint)?.first?.top1Pct } catch (_: Throwable) { null }
            ?.takeIf { it.isFinite() && it > 0.0 }?.let { it / 100.0 * LaunchFacts8840.SUPPLY_TOKENS }
        val chain = try { OnChainHolderConcentration7379.peek8522(ts.mint, HOLDER_MAX_AGE_MS_9948, nowMs)?.top1UnnamedPct } catch (_: Throwable) { null }
            ?.takeIf { it.isFinite() && it > 0.0 && supply.isFinite() }?.let { it / 100.0 * supply }
        return when { own == null -> chain; chain == null -> own; else -> maxOf(own, chain) }
    }

    /** CandidateAdmission8136: the wait for [ts] now, or null (no such wallet, or unread). */
    fun waitFor9948(ts: com.lifecyclebot.data.TokenState, nowMs: Long): String? {
        val bag = largestBag9948(ts, nowMs) ?: return null
        val curve = try { CurveReserves7951.activeExitObservation(ts.mint, nowMs, VENUE_MAX_AGE_MS_9948) } catch (_: Throwable) { null }
        val drop = if (curve != null) drop9948(bag, curve.virtualSol, curve.virtualTokens, curve.realSol)
        else {
            val pool = try { OnChainDepth8038.freshRead8198(ts.mint, VENUE_MAX_AGE_MS_9948, nowMs) } catch (_: Throwable) { null } ?: return null
            drop9948(bag, pool.quoteSol, pool.baseTokens, pool.vaultSol)
        }
        return wait9948(drop)
    }
}
