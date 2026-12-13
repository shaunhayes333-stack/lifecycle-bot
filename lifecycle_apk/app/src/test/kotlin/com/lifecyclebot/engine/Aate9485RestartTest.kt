package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9485RestartTest {
    private val mark = LabelMark8386("fullMint", "POOL", 1.5, 6000L, 6100L, "CHAIN")
    private fun checkpoint(n: Int, unknown: Boolean = false): JSONObject {
        val out = ObservationCheckpointText9325()
        AcceptedCount9485.write(out, unknown, n, "CORE", 1000L)
        if (n > 0) out.put("accepted8395", mark.json())
        return JSONObject(out.finish())
    }
    private fun restore(row: JSONObject, mint: String = "fullMint", lane: String = "CORE",
                        at: Long = 1000L, last: Long = 6000L, now: Long = 7000L): Int? =
        AcceptedCount9485.read(row, mint, lane, at, last, now, row.optJSONObject("accepted8395")?.let { LabelMark8386.decode(it) })

    @Test fun coverageSurvivesBothWritersAndRepeatedRestarts() {
        assertEquals(0, restore(checkpoint(0), last = 0L))
        for (n in listOf(1, 3, 4, 10_000)) {
            val once = restore(checkpoint(n))
            assertEquals(n, once)
            val tree = ObservationCheckpointTree9325()
            AcceptedCount9485.write(tree, false, once!!, "CORE", 1000L)
            tree.put("accepted8395", mark.json())
            assertEquals(n, restore(JSONObject(tree.value.toString())))
        }
    }

    @Test fun noBorrowingCoverageFromAnotherPositionOrClock() {
        val row = checkpoint(4)
        assertNull(restore(row, mint = "fullMint2"))
        assertNull(restore(row, lane = "EXPRESS"))
        assertNull(restore(row, at = 999L))
        assertNull(restore(row, last = 5999L))
        assertNull(restore(row, now = 6099L))
        assertNull(restore(row.put("acceptedCount9485", 4.1)))
    }

    @Test fun legacyRowsStayUnknownAcrossAnotherSave() {
        assertNull(restore(JSONObject()))
        assertNull(restore(checkpoint(40, unknown = true)))
        assertNull(restore(checkpoint(4).apply { remove("accepted8395") }))
        assertNull(restore(checkpoint(4).put("acceptedCount9485", -1)))
    }

    @Test fun frozenFeatureValuesHaveTheSameBitsAfterRestart() {
        val rng = java.util.Random(9485L)
        repeat(10_000) {
            val d = Double.fromBits(rng.nextLong()).toString()
            assertEquals(d.toDoubleOrNull()!!.toRawBits(), CheckpointNumber9485.read(d).toRawBits())
        }
        for (v in listOf("", "NaN", "-0.0", "0.0", "1.0", "null", "broken", "Infinity", "1E-30")) {
            assertEquals((v.toDoubleOrNull() ?: Double.NaN).toRawBits(), CheckpointNumber9485.read(v).toRawBits())
        }
    }
}
