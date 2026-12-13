package com.lifecyclebot.engine.truth

import java.util.concurrent.atomic.AtomicLong

/** Single-stack native observation. No expiry, map, worker, order, or reference from a pending label. */
class NativePricePass9492 internal constructor(
    private val state: Any, private val mint: String, private val at: Long, private val mode: String,
) {
    internal class Read(val mark: LabelMark8386?)
    private var first: Read? = null

    /** Missing/contradicted is a result as well. A subsequent decision always gets a fresh pass. */
    internal inline fun read(owner: Any, asset: String, now: Long, runMode: String?, select: () -> Read): Read {
        if (owner !== state || asset != mint || now != at || mode != runMode) return select()
        first?.let { reused.incrementAndGet(); return it }
        val r = select()
        if (r.mark != null && (r.mark.mint != mint || r.mark.readAtMs != at || r.mark.observedAtMs > at))
            return NO_PRICE
        first = r
        reads.incrementAndGet()
        return r
    }

    internal companion object {
        val NO_PRICE = Read(null)
        val CONTRADICTED = Read(null)
        private val reads = AtomicLong()
        private val reused = AtomicLong()
        fun line() = "nativePricePass9492[reads=${reads.get()} reused=${reused.get()}]"
    }
}
