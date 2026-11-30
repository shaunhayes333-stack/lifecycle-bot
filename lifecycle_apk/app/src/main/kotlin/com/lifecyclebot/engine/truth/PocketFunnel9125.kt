package com.lifecyclebot.engine.truth

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9125 §WHERE_THE_WINNING_POCKET_STOPS — the 26-30 Nov edge dataset (7,800 meme coins, first decision each, net at
 * 15 min): coins with liquidity >= $8.7k, unified score (v3) >= 35 and model forecast (pred) >= 2.1 went +25 % 41 % of the
 * time (8.8 % of all coins), about 110 coins / 45 winners a day, every day Thu-Mon; about 60 a day were admitted, yet live
 * bought a handful. Before any door is changed for them, this records exactly where each pocket coin stops: every
 * decision the forward labeler observes (ForwardReturnLabeler7731, with the edge snapshot's liq / v3 / pred) marks a
 * pocket coin; DecisionEpisode8535's admission, final-gate and chain-stage notes then move that coin along its funnel and
 * keep the FIRST refusal that stopped it. Measurement only. Brief line `pocket9125{...}`.
 */
object PocketFunnel9125 {
    internal const val LIQ_MIN_9125 = 8_700.0
    internal const val V3_MIN_9125 = 35.0
    internal const val PRED_MIN_9125 = 2.1
    private const val KEEP_MS_9125 = 6L * 3_600_000L

    /** Pure: is a decision with [liq], [v3] and [pred] inside the measured pocket? */
    internal fun inPocket9125(liq: Double, v3: Double, pred: Double): Boolean =
        liq.isFinite() && v3.isFinite() && pred.isFinite() && liq >= LIQ_MIN_9125 && v3 >= V3_MIN_9125 && pred >= PRED_MIN_9125

    internal class Coin(val firstMs: Long) {
        @Volatile var step = 0          // 0 seen, 1 admitted, 2 final gate allowed, 3 ticket, 4 executed
        @Volatile var stop = ""         // the first refusal that held it
    }
    private val coins = ConcurrentHashMap<String, Coin>()
    internal val STEPS_9125 = listOf("seen", "admitted", "fdgAllowed", "ticket", "executed")

    /** ForwardReturnLabeler7731: a decision on [mint] with the edge snapshot's [liq] / [v3] / [pred]. */
    fun decision9125(mint: String, liq: Double, v3: Double, pred: Double, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || !inPocket9125(liq, v3, pred)) return
        coins.computeIfAbsent(mint) { Coin(nowMs) }
        if (coins.size > 5_000) coins.entries.removeIf { nowMs - it.value.firstMs > KEEP_MS_9125 }
    }

    private fun advance(mint: String, to: Int) { coins[mint]?.let { c -> if (to > c.step) c.step = to } }
    private fun stopAt(mint: String, why: String) { coins[mint]?.let { c -> if (c.stop.isBlank() && c.step < 4) c.stop = why.take(60) } }

    /** DecisionEpisode8535.noteAdmission8535. */
    fun admission9125(mint: String, terminal: String, reason: String) {
        if (terminal == "ADMIT") advance(mint, 1) else stopAt(mint, "ADMISSION:$terminal:$reason")
    }

    /** DecisionEpisode8535.noteFdg8535. */
    fun fdg9125(mint: String, allow: Boolean, reason: String?) {
        if (allow) advance(mint, 2) else stopAt(mint, "FDG:" + reason.orEmpty().substringBefore(':').ifBlank { "BLOCK" })
    }

    /** DecisionEpisode8535.noteStage8535 (OwnershipChain8364's chain steps). */
    fun stage9125(mint: String, stage: String) {
        when {
            stage.contains("TICKET") -> advance(mint, 3)
            stage.contains("EXEC") || stage.contains("CLOSE") -> advance(mint, 4)
        }
    }

    /** Pure: per-step counts (each coin counted at every step it reached) of [steps]. */
    internal fun funnel9125(steps: List<Int>): IntArray = IntArray(5) { s -> steps.count { it >= s } }

    fun statusLine9125(nowMs: Long = System.currentTimeMillis()): String {
        val live = coins.values.filter { nowMs - it.firstMs <= KEEP_MS_9125 }
        val f = funnel9125(live.map { it.step })
        val stops = live.filter { it.step < 4 && it.stop.isNotBlank() }.groupingBy { it.stop }.eachCount().entries.sortedByDescending { it.value }.take(8)
        return "pocket9125{${STEPS_9125.indices.joinToString(" -> ") { "${STEPS_9125[it]} ${f[it]}" }} stops{${stops.joinToString(",") { "${it.key}=${it.value}" }.ifBlank { "-" }}} " +
            "rule=coins with liq>=8.7k, v3>=35, pred>=2.1 (26-30 Nov: +25 % in 15 min 41 % vs 8.8 % of all), last 6 h; each stop is the first refusal that held the coin}"
    }

    internal fun resetForTest9125() { coins.clear() }
}
