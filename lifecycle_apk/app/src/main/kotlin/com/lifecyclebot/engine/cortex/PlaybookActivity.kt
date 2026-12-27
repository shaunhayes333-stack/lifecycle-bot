package com.lifecyclebot.engine.cortex

import java.util.concurrent.atomic.AtomicLong

/** Process-local activity only. Values are sampled once per counter and never enter a decision. */
internal class PlaybookActivity private constructor(val evaluations: Long, val matched: Long) {
    fun detail() = "process sample: counted classifications=$evaluations matched=$matched (includes re-evaluations, no fill evidence)"

    companion object {
        fun read(counters: Map<String, AtomicLong>): PlaybookActivity? {
            var evaluations = 0L
            var matched = 0L
            for ((key, counter) in counters) {
                val count = counter.get()
                if (count < 0 || count > Long.MAX_VALUE - evaluations) return null
                evaluations += count
                if (key.endsWith("|MATCHED")) matched += count
            }
            return if (evaluations > 0) PlaybookActivity(evaluations, matched) else null
        }
    }
}
