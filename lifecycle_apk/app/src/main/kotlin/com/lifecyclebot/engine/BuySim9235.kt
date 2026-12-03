package com.lifecyclebot.engine

import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9235 §A_BUY_IS_SIMULATED_ONLY_WHERE_IT_MUST_BE — owner, 4 Dec 01:44: "yup remove it unless outright needed" (the
 * pre-send simulation of a buy). A buy's minimum-out is written into the signed transaction, so a buy the market has moved
 * past fails on chain for its network and priority fee (the Sender tip inside the failed transaction is not paid); the
 * sell-back quote that runs beside the build answers the can-it-be-sold question. The Jupiter buy simulation walked the
 * RPC ladder serially (each rung up to a 12 s call) and, until this build, read a simulator exception as a pass; the
 * PumpPortal preflight held an entry up to 900 ms. Both are off while their routes land. A build the bot has not yet proven (the local pump.fun
 * builder until PumpLocalProof9117 marks it proven, buys and sells alike) is still simulated first: that is outright needed,
 * because a wrong account list fails every trade; and a route whose own recent buys are failing to land on chain is
 * simulated again until its record recovers.
 */
object BuySim9235 {
    /**
     * The Jupiter-built buy is simulated only when it is outright needed: when the route's own recent sends are failing to
     * land (Costs8369.jupiterBuysFailing8369: the signed-transaction ledger's resolved Jupiter buys in the window mostly
     * failed or expired), so a doomed buy is caught before its fee is paid. Otherwise it is sent on its minimum-out.
     */
    fun jupiterBuySim9235(): Boolean = try { Costs8369.jupiterBuysFailing8369() } catch (_: Throwable) { false }

    /** The PumpPortal-built ordinary buy keeps its 900 ms preflight only while the pump route's own buys are failing to land. */
    fun pumpPortalBuySim9235(): Boolean = try {
        val now = System.currentTimeMillis()
        Costs8369.capLandFailing8369(com.lifecyclebot.network.SignedTxLedger8085.rows8288(now - 30L * 60_000L), true, now - 30L * 60_000L, now)
    } catch (_: Throwable) { false }

    private val jupiterSkipped = AtomicLong()
    private val jupiterSimulated = AtomicLong()
    private val pumpPortalSkipped = AtomicLong()

    fun noteJupiter9235(simulated: Boolean) { (if (simulated) jupiterSimulated else jupiterSkipped).incrementAndGet() }
    fun notePumpPortalSkipped9235() { pumpPortalSkipped.incrementAndGet() }

    fun statusLine9235(): String = "buySim9235[jupiterBuy{sent=${jupiterSkipped.get()} simulated=${jupiterSimulated.get()}} " +
        "pumpPortalBuy{sentWithoutPreflight=${pumpPortalSkipped.get()}} " +
        "rule=a buy carries its minimum-out on chain; it is simulated only while its route's own sends are failing to land, " +
        "and an unproven builder (local pump.fun) until proven]"
}
