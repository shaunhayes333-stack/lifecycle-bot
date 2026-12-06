package com.lifecyclebot.engine.cortex

/** Freeze owned mutable values under their monitor; serialization never owns that live monitor. */
internal object SnapshotEncoding9310 {
    fun <T : Any, R> encode(owner: Any, capture: () -> T?, encode: (T) -> R): R? {
        val frozen = synchronized(owner) { capture() } ?: return null
        // An enclosing synchronized caller would silently put all encoding back on the live path.
        check(!Thread.holdsLock(owner)) { "Checkpoint encoding still owns the live monitor" }
        return encode(frozen)
    }

    fun number(out: StringBuilder, value: Double) {
        require(value.isFinite()) { "A required checkpoint number is not finite" }
        out.append(value)
    }

    fun nullableNumber(out: StringBuilder, value: Double) {
        if (value.isFinite()) out.append(value) else out.append("null")
    }

    fun quote(out: StringBuilder, value: String) = CortexLedger7885.quote9028(out, value)
}
