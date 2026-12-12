package com.lifecyclebot.engine

/**
 * Standalone-harness service inputs only. The actual LiveHeadroom9464 cap rule
 * and both production learning books compile unchanged; no retention logic is
 * substituted. Android runtime-mode and heap-pressure observation are outside
 * this JVM harness, so tests control their values and failures explicitly.
 */
object HeadroomServiceInputs9464 {
    enum class Pressure { NORMAL, SOFT, HARD, CRITICAL }

    @Volatile var paper = true
    @Volatile var pressure = Pressure.NORMAL
    @Volatile var modeUnavailable = false
    @Volatile var pressureUnavailable = false

    fun reset() {
        paper = true
        pressure = Pressure.NORMAL
        modeUnavailable = false
        pressureUnavailable = false
    }
}

object RuntimeModeAuthority {
    fun isPaper(): Boolean {
        check(!HeadroomServiceInputs9464.modeUnavailable) { "Runtime mode unavailable in fixture" }
        return HeadroomServiceInputs9464.paper
    }
}

object MemoryGuard7977 {
    fun pressure8144(): HeadroomServiceInputs9464.Pressure {
        check(!HeadroomServiceInputs9464.pressureUnavailable) { "Heap pressure unavailable in fixture" }
        return HeadroomServiceInputs9464.pressure
    }
}
