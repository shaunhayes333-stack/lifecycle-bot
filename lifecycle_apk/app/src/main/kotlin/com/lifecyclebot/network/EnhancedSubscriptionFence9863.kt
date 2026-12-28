package com.lifecyclebot.network

/** The numeric subscription ID belongs to one acknowledged stream, never the latest request/filter. */
internal object EnhancedSubscriptionFence9863 {
    enum class Owner { CURVE, TAPE, WHALE, UNKNOWN }

    fun owner(id: Long, curve: Long, tape: Long, whale: Long): Owner = when {
        id < 0L -> Owner.UNKNOWN
        id == curve -> Owner.CURVE
        id == tape -> Owner.TAPE
        id == whale -> Owner.WHALE
        else -> Owner.UNKNOWN
    }

    fun liveOrPending(active: Long, pending: Long): Boolean = active >= 0L || pending >= 0L

    fun retireUnknown(id: Long, curve: Long, tape: Long, whale: Long, pending: Boolean, exactLateAck: Boolean): Boolean =
        id >= 0L && owner(id, curve, tape, whale) == Owner.UNKNOWN && (exactLateAck || !pending)
}
