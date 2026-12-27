package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.LaunchReplay8744
import com.lifecyclebot.engine.truth.ObservationCheckpointText9325
import org.junit.Assert.assertEquals
import org.junit.Test

class ColdWorkerParityTest {
    @Test fun triggerZeroRepeatedRulesAndNoHits() {
        val ids = intArrayOf(2, 0, 1, 0, 2, 2)
        for (a in -1..3) for (b in -1..3) for (c in -1..3) {
            val t = intArrayOf(a,b,c)
            val seen = ArrayList<Pair<Int, Int>>()
            LaunchReplay8744.forTriggeredRules9764(ids,t) { rule, i -> seen.add(rule to i) }
            assertEquals(ids.indices.filter { t[ids[it]] >= 0 }.map { it to t[ids[it]] }, seen)
        }
        LaunchReplay8744.forTriggeredRules9764(intArrayOf(), intArrayOf()) { _, _ -> error("empty") }
    }

    @Test fun everyCodeUnitAndBoundaryRetainsExactEncoding() {
        fun original(s: String) = buildString {
            append('"')
            for (c in s) when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c == '\n' -> append("\\n")
                c < ' ' || c == '\u2028' || c == '\u2029' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
            append('"')
        }
        val units = String(CharArray(65536) { it.toChar() })
        for (s in listOf("", "plain", "a\n", "\nq", "\n\n", "\\\"q\u0000z", "🌊\u2029🎯", units)) {
            val encoded = original(s)
            assertEquals("{$encoded:$encoded}", ObservationCheckpointText9325().put(s,s).finish())
        }
    }
}
