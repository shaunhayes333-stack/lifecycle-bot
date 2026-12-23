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

    fun noteAsk(mint: String = "") { asks.incrementAndGet(); if (mint.isNotBlank()) ringAdd9515(mint, "OTHER") }
    fun noteExempted() { exempted.incrementAndGet() }
    fun noteOpened(mint: String = "") { opened.incrementAndGet(); if (mint.isNotBlank()) outcome9515(mint, "OPENED") }
    fun noteDenied(why: String, mint: String = "") {
        denied.getOrPut(why) { AtomicLong() }.incrementAndGet()
        if (mint.isNotBlank()) outcome9515(mint, why)
    }

    // ── V5.0.9515 §A_GRADUATED_COIN_UNDER_DECISION_TAKES_A_SLOT — 14 Dec 22:01 report: asks=151 opened=16
    //    denied{STREAM_CAP_8=99,STREAM_CAP_12=17}. A graduated coin under decision (not held) could only take a slot from a
    //    launch LaunchTape7921.evictionVictim chose, and that never picks a promoted launch. Slots are now ranked (held,
    //    graduated under decision, curve under decision, promoted launch, discovery): such a coin evicts the lowest-ranked
    //    slot below it that is past its observation lease, and its stream is released once it is neither near a decision
    //    nor held. The last 64 asks are kept coin by coin. ──
    const val RANK_HELD_9515 = 4
    const val RANK_GRAD_DECISION_9515 = 3
    const val RANK_CURVE_DECISION_9515 = 2
    const val RANK_PROMOTED_9515 = 1
    const val RANK_DISCOVERY_9515 = 0
    private const val RING_9515 = 64
    private val slotWon9515 = AtomicLong(); private val slotNoVictim9515 = AtomicLong(); private val released9515 = AtomicLong()

    /** One graduated coin's ask: when, what answered it, and how many held positions sat in the slots then. */
    private class Ask9515(val mint: String, val atMs: Long, var outcome: String, val held: Int)
    private val ring9515 = ArrayDeque<Ask9515>()

    /** Pure: a stream slot's rank (held > graduated under decision > curve under decision > promoted launch > discovery). */
    fun slotRank9515(held: Boolean, graduated: Boolean, nearDecision: Boolean, promoted: Boolean): Int = when {
        held -> RANK_HELD_9515
        graduated && nearDecision -> RANK_GRAD_DECISION_9515
        nearDecision -> RANK_CURVE_DECISION_9515
        promoted -> RANK_PROMOTED_9515
        else -> RANK_DISCOVERY_9515
    }

    /** Pure: the lowest-ranked slot ranked below [askerRank] (the eldest of equals: [ranked] is in eviction order), or null. */
    fun victim9515(ranked: List<Pair<String, Int>>, askerRank: Int): String? =
        ranked.filter { it.second < askerRank }.minByOrNull { it.second }?.first

    /** Pure: is a graduated coin's stream released (neither near a decision nor held: the caller excludes held). */
    fun releasable9515(graduated: Boolean, nearDecision: Boolean): Boolean = graduated && !nearDecision

    fun noteSlot9515(won: Boolean) { if (won) slotWon9515.incrementAndGet() else slotNoVictim9515.incrementAndGet() }
    fun noteReleased9515(n: Int) { if (n > 0) released9515.addAndGet(n.toLong()) }

    private fun ringAdd9515(mint: String, outcome: String, nowMs: Long = System.currentTimeMillis()) {
        val held = try { HeliusSubscriptionTelemetry7807.pinnedHeld } catch (_: Throwable) { -1 }
        synchronized(ring9515) {
            ring9515.addLast(Ask9515(mint, nowMs, outcome, held))
            while (ring9515.size > RING_9515) ring9515.removeFirst()
        }
    }

    /** The newest ask of [mint] in the ring takes its outcome. */
    private fun outcome9515(mint: String, outcome: String) {
        synchronized(ring9515) { ring9515.lastOrNull { it.mint == mint }?.outcome = outcome }
    }

    /** The ring, oldest first: mint (8 chars) @ local time : outcome / held count. */
    private fun ringText9515(): String {
        val f = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        val rows = synchronized(ring9515) { ring9515.map { "${it.mint.take(8)}@${f.format(java.util.Date(it.atMs))}:${it.outcome}/h${it.held}" } }
        return rows.joinToString(" ").ifBlank { "-" }
    }

    internal fun resetForTest9515() {
        synchronized(ring9515) { ring9515.clear() }
        slotWon9515.set(0L); slotNoVictim9515.set(0L); released9515.set(0L)
    }

    fun statusLine(): String = "gradStream9447[asks=${asks.get()} budgetExempted=${exempted.get()} opened=${opened.get()} " +
        "denied{${denied.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }}} " +
        "otherGates9448=${(asks.get() - opened.get() - denied.values.sumOf { it.get() }).coerceAtLeast(0L)} " +   // credits, mint scope, undecodable, already open
        "gradSlotWon9515=${slotWon9515.get()} gradSlotNoVictim9515=${slotNoVictim9515.get()} gradReleased9515=${released9515.get()} " +
        "last${RING_9515}_9515{${ringText9515()}} " +

        "rule=owner 12 Dec: a graduated coin the bot is deciding on or holding streams its trades outside the data budget]"
}
