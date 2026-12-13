package com.lifecyclebot.engine

/** Establish the named closed-window precondition independently of suite duration; restore existing meter state. */
internal fun <T> inClosedAllocWindow9467(block: () -> T): T = synchronized(AllocMeter9261) {
    val meter = AllocMeter9261
    val fields = listOf("openUntil", "nextAt", "countersAnswer").map { name ->
        meter.javaClass.getDeclaredField(name).apply { isAccessible = true }
    }
    val saved = fields.map { it.get(meter) }
    try {
        fields[0].setLong(meter, 0L)
        fields[1].setLong(meter, Long.MAX_VALUE)
        fields[2].setBoolean(meter, true)
        block()
    } finally {
        fields.zip(saved).forEach { (field, value) -> field.set(meter, value) }
    }
}
