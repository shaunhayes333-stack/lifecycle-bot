package com.lifecyclebot.engine.truth

/** Offline runner replay. All cross times are absolute until they join the stored path.
 * The same mint may have different first-seen and on-chain birth clocks.
 * Scores and selections never enter this join. No live trade authority. */
internal object RunnerClock9494 {
    const val BIRTHS = "SELECT m,min(b) AS first_ms FROM birth GROUP BY m HAVING min(b)>=CAST(? AS INTEGER) ORDER BY min(b) DESC LIMIT ?"
    // Limit the launch set before looking up evidence. The count protects against two clocks for one mint.
    const val WITH_CROSS = """SELECT z.m,z.first_ms,c.n,c.b,c.t,c.r,c.p,c.sol_usd,c.x,
        CASE WHEN c.n=1 THEN (SELECT count(*) FROM trade q WHERE q.m=z.m AND q.t=c.t
        AND q.p=c.p AND q.r=c.r AND q.history_only=0 AND length(trim(q.s))>0) ELSE 0 END
        FROM (""" + BIRTHS + """) z LEFT JOIN
        (SELECT m,count(*) AS n,b,t,r,p,sol_usd,x FROM runner_cross_9050 GROUP BY m) c
        ON c.m=z.m ORDER BY z.first_ms DESC"""
    const val RATES = "SELECT t,price FROM sol_usd WHERE t BETWEEN ? AND ? ORDER BY t"
    const val RATE_AGE = 120_000L

    class Receipt(val records: Int, val born: Long, val event: Long, val received: Long,
                  val price: Double, val solUsd: Double, val encoded: String, val witnesses: Int)
    class Matched(val offset: Long, val price: Double, val features: DoubleArray)

    /** The trigger print and original input vector stay paired. Missing features may be NaN.
     * A receipt with a broken link is never silently replaced by a different crossing. */
    fun match(r: Receipt, pathBorn: Long, t: LongArray, p: DoubleArray, live: BooleanArray,
              features: Int, maxPrints: Int, supply: Double, floor: Double): Matched? {
        if (r.records != 1 || r.witnesses != 1 || pathBorn <= 0L || r.born <= 0L ||
            r.event - r.born !in 0L..3_600_000L || r.received - r.event !in 0L..15_000L ||
            !r.price.isFinite() || r.price <= 0.0 || !r.solUsd.isFinite() || r.solUsd <= 0.0 ||
            t.size != p.size || t.size != live.size || features < 2) return null
        val cap = r.price * supply * r.solUsd
        if (!cap.isFinite() || cap < floor) return null
        val offset = r.event - pathBorn
        if (offset !in 0L..3_600_000L) return null
        var index = t.binarySearch(offset)
        if (index < 0) return null
        while (index > 0 && t[index-1] == offset) index--
        var matches = 0
        while (index < t.size && t[index] == offset) {
            if (live[index] && p[index] == r.price) matches++
            index++
        }
        if (matches != 1) return null
        val tokens = r.encoded.split('|')
        if (tokens.size != features) return null
        val x = DoubleArray(features) { i ->
            val v = tokens[i].toDoubleOrNull() ?: return null
            if (v.isInfinite()) return null
            v
        }
        if (!x[0].isFinite() || x[0] < 0.0 || x[1] !in 1.0..maxPrints.toDouble() || x[1] % 1.0 != 0.0) return null
        return Matched(offset,r.price,x)
    }

    /** Arrival order can differ from event order. Insert after equal clocks, keeping five columns together.
     * Return the length of the prefix ending on this trade, even if a later trade arrived first. */
    fun insert(t: LongArray, p: DoubleArray, v: DoubleArray, b: BooleanArray, w: IntArray,
               n: Int, tm: Long, px: Double, sol: Double, isBuy: Boolean, key: Int): Int {
        var i = n
        while (i > 0 && t[i-1] > tm) i--
        if (i < n) {
            System.arraycopy(t,i,t,i+1,n-i)
            System.arraycopy(p,i,p,i+1,n-i)
            System.arraycopy(v,i,v,i+1,n-i)
            System.arraycopy(b,i,b,i+1,n-i)
            System.arraycopy(w,i,w,i+1,n-i)
        }
        t[i] = tm; p[i] = px; v[i] = sol; b[i] = isBuy; w[i] = key
        return i + 1
    }

    /** The launch tape records SOL/USD at most once per minute. No interpolation from later prices. */
    class Rates {
        private val prices = java.util.TreeMap<Long,Double>()
        fun put(at: Long, value: Double) {
            if (at > 0L && value.isFinite() && value > 0.0) prices[at] = value
        }
        fun at(time: Long): Double? = prices.floorEntry(time)?.takeIf { time - it.key <= RATE_AGE }?.value
    }
}
