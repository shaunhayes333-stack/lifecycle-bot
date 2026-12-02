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
 *
 * V5.0.9177 §THE_POCKET_IS_THE_ONE_THE_HOUR_MEASURED — the 9125 pocket (liq >= $8.7k, v3 >= 35, pred >= 2.1) was read off
 * 15-minute labels. The owner's bank (9 Nov - 2 Dec, the native specialist's READY decisions, first per coin, the hour after
 * the decision, exit at the 35 % trail, 6.4 % round trip) puts the edge on the venue and the coin's age, not on v3:
 *   off pump.fun, liq >= $8.7k, forecast >= 0, launch age <= 10 min   n1,196  +41.0 % +- 2.6  (halves +45.0 / +37.9)
 *     of which forecast 0-16 n295 +27.1 % +- 4.6, forecast >= 16 n901 +45.6 % +- 3.1; about 720 coins a week
 *   the 9125 pocket                                                    n944    +35.1 % +- 2.4
 *     it left out v3 < 35 at forecast >= 16, off pump.fun: n208 +65.2 % +- 10.0 (halves +70.7 / +55.3)
 *     it let in pump.fun coins: forecast >= 16 and liq >= $8.7k n50 +4.9 % +- 12.2 (halves -10.6 / +16.1)
 *   the same off-pump coins past 10 minutes: forecast 0-16 n128 -3.8 % +- 2.7; forecast >= 16 n14 +1.4 %
 * So the pocket is [inPocket9177]: a coin not minted on pump.fun, liquidity >= [LIQ_MIN_9125], the model's forecast >=
 * [PRED_MIN_9177] and a known launch age <= [AGE_MAX_MIN_9177] minutes. An unknown age is not in it. The superseded
 * `inPocket9125(liq, v3, pred)` (V3_MIN_9125 = 35, PRED_MIN_9125 = 2.1) is removed; nothing reads it.
 */
object PocketFunnel9125 {
    internal const val LIQ_MIN_9125 = 8_700.0
    internal const val PRED_MIN_9177 = 0.0
    internal const val AGE_MAX_MIN_9177 = 10.0
    private const val KEEP_MS_9125 = 6L * 3_600_000L

    /** Pure (V5.0.9177): is a decision on [mint] with [liq], launch age [ageMin] and forecast [pred] inside the measured pocket? */
    internal fun inPocket9177(mint: String, liq: Double, ageMin: Double, pred: Double): Boolean =
        mint.isNotBlank() && !com.lifecyclebot.network.PumpCurveKeys7269.isPumpMint8658(mint) &&
            liq.isFinite() && liq >= LIQ_MIN_9125 && pred.isFinite() && pred >= PRED_MIN_9177 &&
            ageMin.isFinite() && ageMin >= 0.0 && ageMin <= AGE_MAX_MIN_9177

    internal class Coin(val firstMs: Long) {
        @Volatile var step = 0          // 0 seen, 1 admitted, 2 final gate allowed, 3 ticket, 4 executed
        @Volatile var stop = ""         // the first refusal that held it
    }
    private val coins = ConcurrentHashMap<String, Coin>()
    internal val STEPS_9125 = listOf("seen", "admitted", "fdgAllowed", "ticket", "executed")

    /** ForwardReturnLabeler7731: a decision on [mint] with the edge snapshot's [liq] / launch age [ageMin] / [pred]. */
    fun decision9125(mint: String, liq: Double, ageMin: Double, pred: Double, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || !inPocket9177(mint, liq, ageMin, pred)) return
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
            "rule=coins off pump.fun with liq>=8.7k, forecast>=0, launch age<=10 min (the 9 Nov-2 Dec bank's +41.0% was read on labels that missed the coins' lows, V5.0.9203), last 6 h; each stop is the first refusal that held the coin}"
    }

    internal fun resetForTest9125() { coins.clear() }
}
