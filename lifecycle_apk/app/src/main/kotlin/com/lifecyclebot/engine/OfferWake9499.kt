package com.lifecyclebot.engine

/** A final, ownable lane opinion can arrive outside a token pass. Permit one ordinary
 * reevaluation if its exact candidate still has no gate receipt. No trading authority. */
internal class OfferWake9499(private val cap: Int = 256) {
    data class Offer(val mint: String, val version: Long, val generation: Long, val at: Long) {
        val key = "$mint|$version|$generation|$at"
        fun fresh(now: Long) = now - at in 0L..5_000L
    }
    private val pending = LinkedHashMap<String, Offer>()
    private val answered = LinkedHashMap<String, Long>()
    private val claimed = LinkedHashMap<String, Offer>()
    private var lastDispatch = 0L
    private var skipped = 0L
    private var wakes = 0L
    private var answeredFirst = 0L
    private var busy = 0L
    private var dispatched = 0L

    private var activeGeneration = 0L
    @Synchronized fun start(generation: Long) {
        if (generation <= 0L || generation == activeGeneration) return
        pending.clear()
        claimed.clear()
        answered.clear()
        lastDispatch = 0L
        activeGeneration = generation
    }

    @Synchronized fun offer(o: Offer) {
        if (o.generation != activeGeneration) return
        if (o.mint.isBlank() || o.version <= 0L || o.generation <= 0L || o.at <= 0L ||
            (answered[o.mint] ?: 0L) >= o.version) return
        val last = claimed[o.mint]
        if (last != null && last.generation == o.generation && last.version >= o.version) return
        val old = pending[o.mint]
        if (old != null && old.generation == o.generation && old.version >= o.version) return
        if (pending.size >= cap && old == null) { pending.remove(pending.keys.first()); skipped++ }
        pending[o.mint] = o
    }

    @Synchronized fun gate(mint: String, version: Long, generation: Long) {
        if (generation != activeGeneration) return
        if (version <= 0L) return
        if (answered.size >= cap && mint !in answered) answered.remove(answered.keys.first())
        answered[mint] = maxOf(version, answered[mint] ?: 0L)
        if ((pending[mint]?.version ?: Long.MAX_VALUE) <= version) { pending.remove(mint); answeredFirst++ }
        if ((claimed[mint]?.version ?: Long.MAX_VALUE) <= version) claimed.remove(mint)
    }

    @Synchronized fun due(now: Long, generation: Long): Offer? {
        if (generation != activeGeneration) return null
        if (lastDispatch != 0L && now - lastDispatch in 0L until 1_000L) return null
        val it = pending.values.iterator()
        while (it.hasNext()) {
            val o = it.next()
            if (o.generation != generation || !o.fresh(now)) { it.remove(); skipped++; continue }
            if (now - o.at < 1_250L) continue
            it.remove()
            if (claimed.size >= cap && o.mint !in claimed) claimed.remove(claimed.keys.first())
            claimed[o.mint] = o
            lastDispatch = now
            wakes++
            return o
        }
        return null
    }

    // A competing token cycle may have started since selection, even during slot acquisition.
    @Synchronized fun readyForWorker(o: Offer, now: Long, active: Boolean): Boolean {
        if (!current(o, now)) return false
        if (!active) return true
        busy(o, now)
        return false
    }

    // Keep the original observation and deadline while another pass owns the mint or no slot is free.
    @Synchronized fun busy(o: Offer, now: Long) {
        if (!current(o, now) || pending.size >= cap) return
        claimed.remove(o.mint)
        pending[o.mint] = o
        busy++
    }

    @Synchronized fun launched() { dispatched++ }

    @Synchronized fun current(o: Offer, now: Long) = claimed[o.mint] == o && o.fresh(now) &&
        (answered[o.mint] ?: 0L) < o.version && (pending[o.mint]?.version ?: 0L) <= o.version

    @Synchronized fun line() = "offerWake9499[pending=${pending.size} answeredFirst=$answeredFirst selected=$wakes busy=$busy dispatched=$dispatched expiredOrEvicted=$skipped]"
    companion object {
        const val ORIGIN = "OFFER_REVIEW_9499"
        val live = OfferWake9499()
    }
}
