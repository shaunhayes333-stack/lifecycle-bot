package com.lifecyclebot.engine.truth

/** What the existing candidate fence actually did. This is not a new policy or final gate attribution. */
object SheetFence8323 {
    enum class Use { CHECKED_NEUTRAL, FAVOUR_CHECKED, AVOID_ADVISORY, AVOID_PIVOT, AVOID_PROBE, AVOID_REFUSAL, CHECKED_NEUTRAL_AFTER_SHEET_REPROBE, NO_SHEET_RECORD }
    data class Read internal constructor(val setup: String, val use: Use)

    internal fun read(setup: String?, use: Use): Read? =
        setup?.takeIf { it.isNotBlank() && it.length <= 96 }?.let { Read(it, use) }

    internal fun decode(setup: String, use: String): Read? =
        Use.entries.firstOrNull { it.name == use }?.let { read(setup, it) }
}
