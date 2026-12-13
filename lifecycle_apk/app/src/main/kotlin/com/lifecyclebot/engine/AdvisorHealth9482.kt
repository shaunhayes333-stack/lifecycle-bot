package com.lifecyclebot.engine

/** Advisor inputs are operational diagnostics. No full forensic report, network
 * byte counters, historical crash log, wallet identifiers or shadow-as-live data. */
internal object AdvisorHealth9482 {
    fun slows(key: String, delta: Double) =
        delta > 0.0 && (key == "pollSeconds" || key == "scanIntervalSecs")

    fun snapshot(): String = buildString(2048) {
        val rt = Runtime.getRuntime()
        val now = System.currentTimeMillis()
        val from = PipelineHealthCollector.sessionStartedAtMs7250()
        appendLine("Current session fromMs=$from sampledAtMs=$now")
        appendLine("managedUsedBytes=${rt.totalMemory() - rt.freeMemory()} managedLimitBytes=${rt.maxMemory()} pressure=${MemoryGuard7977.pressure8144()}")
        appendLine("anrHints=${PipelineHealthCollector.anrHintCountNow()} maxFrameGapMs=${PipelineHealthCollector.maxFrameGapMsNow()}")
        appendLine("attemptsLive=${PipelineHealthCollector.execLiveAttemptCount()} buyOkLive=${PipelineHealthCollector.execLiveBuyOkCount()}")
        appendLine(com.lifecyclebot.engine.truth.EntryStrategySnapshot6450.line9193())
        appendLine("Transient counters cannot establish an OOM cause or trading edge. No cadence slowdown.")
        append(com.lifecyclebot.engine.truth.CanonicalFinalizedTradeBus6464.advisorCloses9482(from, now))
    }
}
