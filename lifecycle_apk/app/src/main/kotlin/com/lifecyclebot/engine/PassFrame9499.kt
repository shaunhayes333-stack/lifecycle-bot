package com.lifecyclebot.engine

/** One lane-independent feature snapshot. Never retain TokenState or its history on a worker. */
internal class PassFrame9499<F>(token: Any, private val mint: String, private val at: Long,
                                private val key: Long, private val frame: F) {
    private val owner = java.lang.ref.WeakReference(token)
    fun read(token: Any, id: String, nowMs: Long, inputs: Long): F? =
        if (key != 0L && inputs == key && nowMs == at && mint == id && owner.get() === token) frame else null
}

internal object MinimumWalls9499 {
    fun all(ask: Double, cap: Double, depth: Double, safe: Boolean, cash: Double, laneRoom: Double): String =
        buildList {
            if (!(ask <= cap + 1e-12)) add("CAP")
            if (!(ask <= depth + 1e-12)) add("DEPTH")
            if (!safe) add("LOSS")
            if (!(ask <= cash + 1e-12)) add("CASH")
            if (!(ask <= laneRoom + 1e-12)) add("LANE")
        }.joinToString("+").ifEmpty { "OTHER" }
}
