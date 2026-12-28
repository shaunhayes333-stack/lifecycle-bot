package com.lifecyclebot.engine

/** The exact six features consumed at FDG decision time; immutable primitive values. */
data class PolicyVector9866 private constructor(
    val ml: Double, val symbolic: Double, val ev: Double, val meta: Double, val forward: Double, val candidate: Double,
) {
    fun values(): DoubleArray = doubleArrayOf(ml, symbolic, ev, meta, forward, candidate)
    companion object {
        fun from(x: DoubleArray): PolicyVector9866? =
            if (x.size != 6 || x.any { !it.isFinite() || it !in 0.0..1.0 }) null
            else PolicyVector9866(x[0],x[1],x[2],x[3],x[4],x[5])
    }
}
