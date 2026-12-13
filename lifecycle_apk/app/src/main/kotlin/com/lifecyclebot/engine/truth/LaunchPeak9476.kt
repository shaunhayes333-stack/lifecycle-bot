package com.lifecyclebot.engine.truth

import com.lifecyclebot.data.Candle

/** A history high can protect against a fade long after it stops being a current price.
 * Keep the original protective high and the dated comparison in the same per-mint slot. */
internal object LaunchPeak9476 {
    data class Session(val protective: Double, val high: Double, val first: Long, val through: Long,
                       val last: Double, val contested: Boolean) {
        fun merge(other: Session): Session {
            val newest = if (through > other.through) this else other
            val disagree = through == other.through && (contested || other.contested || last != other.last)
            return Session(maxOf(protective, other.protective), maxOf(high, other.high),
                minOf(first, other.first), newest.through, newest.last, newest.contested || disagree)
        }
    }

    data class Window(val session: Session, val protectiveLast: Double, val usableBars: Int) {
        fun ratio(merged: Session, now: Long): Double {
            val at = session.through
            // A repeated read of one print cannot be its own historical comparator.
            if (merged.contested || merged.first >= at || merged.through != at || !fresh(at, now)) return Double.NaN
            return LaunchPriceTruth9308.peakRatio(session.last, merged.high) ?: Double.NaN
        }
    }

    fun fresh(at: Long, now: Long) =
        at > 0L && at <= now && now - at <= CandidateMarkFresh8094.FRESH_MS_8094

    fun read(price: Double, at: Long, bars: List<Candle>, now: Long): Window {
        var current = Double.NaN
        var latest = 0L
        var first = Long.MAX_VALUE
        var high = 0.0
        var protective = 0.0
        var conflict = false
        var protectiveLast = Double.NaN
        var usableBars = 0
        if (price.isFinite() && price > 0.0 && at <= now) {
            protective = price
            if (at > 0L) {
                current = price
                latest = at
                first = at
                high = price
            }
        }
        for (bar in bars) {
            if (bar.ts > now || bar.intervalMs8521 < 0L || !bar.priceUsd.isFinite() || bar.priceUsd <= 0.0) continue
            if (bar.ts > 0L && bar.intervalMs8521 > now - bar.ts) continue
            protective = maxOf(protective, bar.priceUsd)
            protectiveLast = bar.priceUsd
            usableBars++
            if (bar.synthetic || bar.ts <= 0L) continue
            val close = bar.ts + bar.intervalMs8521
            first = minOf(first, close)
            high = maxOf(high, bar.priceUsd)
            if (close > latest) {
                latest = close
                current = bar.priceUsd
                conflict = false
            } else if (close == latest && current != bar.priceUsd) conflict = true
        }
        if (price.isFinite() && price > 0.0 && (at <= 0L || at > now) && price != current) conflict = true
        return Window(Session(protective, high, first, latest, current, conflict), protectiveLast, usableBars)
    }
}
