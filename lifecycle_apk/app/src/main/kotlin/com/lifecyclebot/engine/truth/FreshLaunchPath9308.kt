package com.lifecyclebot.engine.truth

/**
 * The two existing fresh-launch modeled ladders, driven by source observation
 * clocks. This is label evidence; it does not execute a target or claim a fill.
 * Target/stop lines remain +50/-15 and +50/-30. A terminal NEITHER uses an
 * observed mark at the horizon, or the last mark before it when a nearby later
 * mark witnesses coverage within the existing two-minute gap budget. This
 * bounded sampled result is not an exact horizon fill.
 */
internal class FreshLaunchPath9308(private val mint: String, private val entryPrice: Double, private val atMs: Long) {
    data class Outcome(val kind: String, val grossPct: Double, val priceObservedAtMs: Long = 0L,
                       val boundaryWitnessAtMs: Long = priceObservedAtMs)
    data class Update(val ladder15: Outcome? = null, val ladder30: Outcome? = null, val needsRefresh: Boolean = false)

    private var resolved15 = false
    private var finished = false
    private var lastPricedMs = atMs
    private var lastPrice = entryPrice

    fun advance(mark: LabelMark8386?, nowMs: Long): Update {
        if (finished || nowMs < atMs) return NONE
        val deadline = atMs + HORIZON_MS
        val usable = mark != null && mark.mint == mint && mark.known() && mark.readAtMs <= nowMs &&
            mark.observedAtMs > lastPricedMs && mark.observedAtMs <= nowMs &&
            nowMs - mark.observedAtMs <= MAX_GAP_MS
        if (!usable) {
            if (nowMs >= deadline + LOST_GRACE_MS) return finishLost()
            return if (nowMs - lastPricedMs >= MAX_GAP_MS / 2) REFRESH else NONE
        }
        val observedAtMs = mark!!.observedAtMs
        // A gap hides which line was touched first. Repeated cached reads cannot
        // fill that gap; keep it unknown instead of selecting the eventual winner.
        if (observedAtMs - lastPricedMs > MAX_GAP_MS ||
            observedAtMs > deadline + MAX_GAP_MS) return finishLost()

        // A post-horizon mark witnesses coverage, never a price available inside
        // the hour. Keep the sampled terminal price and witness clocks distinct.
        if (observedAtMs > deadline) {
            if (lastPricedMs <= atMs || deadline - lastPricedMs > MAX_GAP_MS) return finishLost()
            finished = true
            val terminal = Outcome("NEITHER", (lastPrice / entryPrice - 1.0) * 100.0, lastPricedMs, observedAtMs)
            val small = if (!resolved15) terminal else null
            resolved15 = true
            return Update(small, terminal)
        }
        // The existing basis guard applies only to prices that enter this hour's path.
        // A future witness price cannot change the earlier observed terminal result.
        if (ForwardReturnLabeler7731.basisSuspect7738(entryPrice, mark.usd)) return finishLost()
        val gross = (mark.usd / entryPrice - 1.0) * 100.0
        if (!gross.isFinite()) return finishLost()
        lastPricedMs = observedAtMs
        lastPrice = mark.usd

        val small = if (resolved15) null else when {
            gross <= -STOP15 -> Outcome("STOP", -STOP15, observedAtMs)
            gross >= TARGET -> Outcome("TP", TARGET, observedAtMs)
            else -> null
        }
        if (small != null) resolved15 = true
        val large = when {
            gross <= -STOP30 -> Outcome("STOP", -STOP30, observedAtMs)
            gross >= TARGET -> Outcome("TP", TARGET, observedAtMs)
            else -> null
        }
        if (large != null) finished = true
        if (observedAtMs == deadline && large == null) {
            finished = true
            val terminal = Outcome("NEITHER", gross, observedAtMs)
            val horizonSmall = small ?: if (!resolved15) terminal else null
            resolved15 = true
            return Update(horizonSmall, terminal)
        }
        return if (small == null && large == null) NONE else Update(small, large)
    }

    private fun finishLost(): Update {
        finished = true
        val small = if (!resolved15) LOST else null
        resolved15 = true
        return Update(small, LOST)
    }

    companion object {
        private const val HORIZON_MS = FreshLaunchSelector7737.HORIZON_MS_7737
        private const val LOST_GRACE_MS = FreshLaunchSelector7737.LOST_GRACE_MS_7737
        private const val MAX_GAP_MS = FreshLaunchSelector7737.MARK_MAX_GAP_MS_7737
        private const val TARGET = FreshLaunchSelector7737.TP_PCT_7737
        private const val STOP15 = FreshLaunchSelector7737.STOP15_PCT_7742
        private const val STOP30 = FreshLaunchSelector7737.STOP_PCT_7737
        private val NONE = Update()
        private val REFRESH = Update(needsRefresh = true)
        private val LOST = Outcome("LOST", 0.0)
    }
}
