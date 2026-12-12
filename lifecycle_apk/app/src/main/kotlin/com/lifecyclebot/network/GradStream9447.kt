package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9447 §A_GRADUATED_COIN_IS_HEARD — owner, 12 Dec 02:50: "we are reading data totally wrong" (his BCAT screen: a
 * graduated coin with 5m volume $0, buy 20 % against a bar of 50, holders blank, whales 0, while DexScreener had 3 buys /
 * 3 sells and $222 in the five minutes, $2,096 in the hour). The always-on tape is the pump.fun bonding-curve program only
 * (HeliusCurveTape8354); a PumpSwap coin's trades reach the bot through its per-mint logs stream (HeliusWebSocket, the
 * PumpSwap Buy / SellEvent decoder 8191) or the PumpSwap program stream (parked by its governor; 23:35: 586 swaps seen, 90
 * taped, 495 on pools it could not name). The 12 Dec decision dataset, 7,512 decisions on migrated coins: buyer flow on
 * 11.9 %, buy share 8.4 %, largest wallet 10.7 %, creator holding 2.1 % (curve coins: 81.0 / 50.0 / 57.5 / 40.0 %).
 * Asked 12 Dec, the owner chose: the per-mint stream runs for graduated coins the bot is deciding on or holding, outside the
 * daily data budget (as the curve tape since 9429). The Helius credit gates, the heap-led cap and the 16-stream ceiling stay.
 * Every ask of a graduated coin is counted with what answered it, so the next report names the gate that still holds.
 */
object GradStream9447 {
    private val asks = AtomicLong(); private val exempted = AtomicLong(); private val opened = AtomicLong()
    private val denied = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: does a graduated coin's stream skip the data budget's gates? (graduated, and asked for a decision or held) */
    fun exempt9447(graduated: Boolean, decisionOrHeld: Boolean): Boolean = graduated && decisionOrHeld

    fun noteAsk() { asks.incrementAndGet() }
    fun noteExempted() { exempted.incrementAndGet() }
    fun noteOpened() { opened.incrementAndGet() }
    fun noteDenied(why: String) { denied.getOrPut(why) { AtomicLong() }.incrementAndGet() }

    fun statusLine(): String = "gradStream9447[asks=${asks.get()} budgetExempted=${exempted.get()} opened=${opened.get()} " +
        "denied{${denied.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }}} " +
        "otherGates9448=${(asks.get() - opened.get() - denied.values.sumOf { it.get() }).coerceAtLeast(0L)} " +   // credits, mint scope, undecodable, already open

        "rule=owner 12 Dec: a graduated coin the bot is deciding on or holding streams its trades outside the data budget]"
}
