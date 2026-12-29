package com.lifecyclebot.engine.truth

/** A CONTINUE still needs MinPromotion8188 and every hard size and execution limit. */
internal enum class Promotion9879 {
    CONTINUE, CONVICTION, NO_EDGE;

    companion object {
        inline fun review(paper: Boolean, requested: Long, minimum: Long, funded: Boolean,
                          collapsed: Boolean, specific: () -> Boolean, slotFree: () -> Boolean): Promotion9879 {
            if (!funded || requested <= 0L || requested >= minimum) return CONTINUE
            if (!paper && specific()) return CONTINUE
            if (collapsed) return CONVICTION
            if (!paper && !slotFree()) return NO_EDGE
            return CONTINUE
        }
    }
}
