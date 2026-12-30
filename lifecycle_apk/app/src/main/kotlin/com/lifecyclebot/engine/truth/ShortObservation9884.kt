package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.market.BuyerFlow8666
import com.lifecyclebot.network.PumpCurveKeys7269
import java.util.concurrent.ConcurrentHashMap

/**
 * Targeted pre-buy probation, not a direction/price gate. An otherwise admitted
 * pump candidate with unread birth and only a handful of recent, tiny executions
 * has not yet demonstrated sustained trading. Do not classify an unread tape as
 * a thin one, infer birth from first sight, or apply this to verified-age coins.
 * Strong immediate demand and previously observed histories retain their doors.
 */
internal object ShortObservation9884 {
    const val REASON = "PROBATION_SHORT_EXECUTED_OBSERVATION_9884"
    internal const val MIN_SPAN_MS = 20_000L
    private const val WINDOW_MS = 60_000L
    private const val FRESH_MS = 5_000L
    private const val MIN_PRINTS = 6
    private const val CAP = 2_048
    private const val WAIT_MS = 30 * 60_000L

    internal data class Sample(val firstMs: Long, val latestMs: Long, val count: Int, val buysSol: Double,
        val sellsSol: Double = 0.0, val lastBuyMs: Long = latestMs, val lastSellMs: Long = 0L)
    internal data class Wait(val firstMs: Long, val parkedMs: Long)
    private val waiting = ConcurrentHashMap<String, Wait>()

    /** Only timestamped, sized executions available at this decision; not price-only or inferred marks. */
    internal fun sample(q: TradeTape8100.TapeBuf9652, nowMs: Long): Sample? {
        var first = Long.MAX_VALUE
        var last = 0L
        var count = 0
        var buys = 0.0
        var sells = 0.0
        var lastBuy = 0L
        var lastSell = 0L
        val venue = TradeTape8100.venueIdLocked9652(q, true, nowMs, observedByCutoff = true)
        for (i in 0 until q.size) {
            val at = q.atMsAt(i)
            val recv = q.recvMsAt(i)
            val sol = q.solAt(i)
            if (q.isPriceOnlyAt(i) || q.isInferredAt(i) || at !in 1L..nowMs || recv !in at..nowMs ||
                !sol.isFinite() || sol <= 0.0 || (venue != 0 && q.poolIdAt(i) != 0 && q.poolIdAt(i) != venue)) continue
            first = minOf(first, at)
            last = maxOf(last, at)
            if (nowMs - at <= WINDOW_MS) {
                count++
                if (q.isBuyAt(i)) {
                    buys += sol
                    lastBuy = maxOf(lastBuy, at)
                } else {
                    sells += sol
                    lastSell = maxOf(lastSell, at)
                }
            }
        }
        return if (count > 0 && buys.isFinite() && sells.isFinite() && nowMs - last in 0L..FRESH_MS) Sample(first, last, count, buys, sells, lastBuy, lastSell) else null
    }

    /** Positive evidence of sparse observed activity, not missing-data refusal or a price condition. */
    internal fun short(s: Sample?, nowMs: Long): Boolean = s != null &&
        s.count > 0 && s.latestMs - s.firstMs in 0L until MIN_SPAN_MS &&
        nowMs - s.latestMs in 0L..FRESH_MS &&
        ((s.count < MIN_PRINTS && s.buysSol < ChartDirection9607.OUTSIDE_SOL_9751) ||
            s.sellsSol >= s.buysSol)

    /** A timer alone cannot release the watch; executions must extend the observed interval and new signed buyers exist. */
    internal fun ready(w: Wait, s: Sample?, nowMs: Long, signedFollowThrough: Boolean): Boolean =
        s != null && signedFollowThrough && s.buysSol > s.sellsSol &&
            s.lastBuyMs > w.parkedMs && nowMs - s.lastBuyMs in 0L..FRESH_MS &&
            nowMs - s.latestMs in 0L..FRESH_MS &&
            ((s.count >= MIN_PRINTS && s.latestMs - w.firstMs >= MIN_SPAN_MS) ||
                (s.buysSol - s.sellsSol >= ChartDirection9607.OUTSIDE_SOL_9751 &&
                    s.lastBuyMs > s.lastSellMs))

    private fun read(mint: String, nowMs: Long): Sample? =
        TradeTape8100.onTape9737(mint) { sample(it, nowMs) }

    private fun current(mint: String, nowMs: Long): Wait? = waiting[mint]?.let {
        if (nowMs - it.parkedMs in 0L..WAIT_MS) it else { waiting.remove(mint, it); null }
    }

    internal fun parked(mint: String, nowMs: Long): Boolean {
        val w = current(mint, nowMs) ?: return false
        if (!PumpCurveKeys7269.isGraduated7392(mint)) return true
        waiting.remove(mint, w)
        return false
    }
    internal fun ready(mint: String, nowMs: Long): Boolean {
        val w = current(mint, nowMs) ?: return false
        if (!BuyerFlow8666.followThroughAfter(mint, w.parkedMs, nowMs)) return false
        return ready(w, read(mint, nowMs), nowMs, true)
    }

    internal fun holds(mint: String, nowMs: Long): Boolean =
        parked(mint, nowMs) && !ready(mint, nowMs)

    /** Called only after ordinary live admission. Keep one wait per full mint across all lane retries. */
    internal fun review(ts: TokenState, nowMs: Long): String? {
        val mint = ts.mint
        if (!PumpCurveKeys7269.isPumpMint8658(mint) || PumpCurveKeys7269.isGraduated7392(mint) ||
            ts.tokenMap.migratedOrGraduated || ts.position.isOpen || ts.position.pendingVerify) {
            waiting.remove(mint)
            return null
        }
        current(mint, nowMs)?.let {
            if (!ready(mint, nowMs)) return REASON
            waiting.remove(mint, it)
            return null
        }
        if (CanonicalTokenBirthTime7440.launchAgeMs7767(ts, nowMs) != null) return null
        val s = read(mint, nowMs) ?: return null
        if (!short(s, nowMs)) return null
        if (waiting.size >= CAP) waiting.entries.removeIf { nowMs - it.value.parkedMs !in 0L..WAIT_MS }
        if (waiting.size >= CAP) return null // bounded observation book; never evict an active watch for a new one
        waiting.putIfAbsent(mint, Wait(s.firstMs, nowMs))
        return REASON
    }

    internal fun resetForTest() = waiting.clear()
}
