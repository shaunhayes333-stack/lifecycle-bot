package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ExecTrace9087
import com.lifecyclebot.engine.truth.SellLane9511
import kotlinx.coroutines.CoroutineScope

/**
 * V5.0.9511 — owner, 14 Dec: "it needs to speed up the point from where a decision is made to landing."
 *
 * A live exit sale (CoinExit9452 stops and takes, the profit floor, the runner rungs, mode and plan partials) started
 * on Dispatchers.IO: the shared pool every provider read, research call and intake blocks on (BotService's own 6647 /
 * 7807 notes record it wedged; 7807 B1 already moved full exits off it). After its rule fired the sale waited there for
 * a free thread. CHROME (EoyU9N, 14 Dec 20:45:07.211) decided its profit-floor sale at -7.0 %; the executor reserved it
 * at 20:45:10.294, 3.1 s later, and it landed at -22.9 %. That wait was unmeasured: the sale carried no decision time,
 * so the report's decided->call read 0.0 s (CALL_FALLBACK).
 *
 * Live exit sales now start on their own threads (SellLane9511), which nothing else uses, and each stamps the instant
 * its rule decided (ExecTrace9087.sellTrigger9087), so decision -> landing is measured from the decision. Paper, and a
 * blank mint, keep the caller's IO launch. No exit rule, door, size, price or route changes.
 */
internal object LiveSellLane9511 {
    private val lane by lazy { SellLane9511() }

    /** BotService: true when the live exit [sale] for [mint] was started on the lane; false = the caller launches it. */
    fun launch9511(scope: CoroutineScope, paper: Boolean, mint: String, reason: String, sale: suspend () -> Boolean): Boolean {
        if (paper || mint.isBlank()) return false
        // A quarter has its own lot-bound clock. It must never overwrite or withdraw a full stop.
        val bank = RunnerBank9499.bank(reason)
        var stamp: Pair<Long, String>? = null
        lane.launch(scope, reason, System.currentTimeMillis(),
            stamp = { decided -> if (!bank) stamp = ExecTrace9087.sellTrigger9087(mint, reason, decided) },
            withdraw = { if (!bank) ExecTrace9087.withdrawLaunch9747(mint, stamp) },
            sale = sale)
        return true
    }

    fun statusLine9511(): String = lane.statusLine9511()
}
