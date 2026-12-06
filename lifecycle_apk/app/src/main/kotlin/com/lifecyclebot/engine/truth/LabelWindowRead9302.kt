package com.lifecyclebot.engine.truth

/** The two deadline questions answered by one pass over a pending observation's open
 * targets. No concatenated horizon/grace arrays or sequence wrappers are needed. */
internal class LabelWindowRead9302(private val atMs: Long, private val ageMs: Long,
                                  firstMarkDue: Boolean, rebaseMaxMs: Long, private val leadMs: Long) {
    var windowEndMs: Long = if (firstMarkDue && ageMs <= rebaseMaxMs) atMs + rebaseMaxMs else 0L
        private set
    var requiredAfterMs: Long = 0L
        private set
    private var requiredFound = false

    fun add(horizonMs: Long, graceMs: Long) {
        if (horizonMs < 0L) return
        val grace = graceMs.coerceAtLeast(0L)
        if (ageMs >= horizonMs - leadMs && ageMs <= horizonMs + grace) {
            val end = atMs + horizonMs + grace
            if (windowEndMs == 0L || end < windowEndMs) windowEndMs = end
        }
        if (ageMs in horizonMs..(horizonMs + grace)) {
            val required = atMs + horizonMs
            if (!requiredFound || required < requiredAfterMs) requiredAfterMs = required
            requiredFound = true
        }
    }
}
