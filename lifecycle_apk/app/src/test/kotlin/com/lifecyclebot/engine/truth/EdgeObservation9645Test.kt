package com.lifecyclebot.engine.truth

import java.io.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EdgeObservation9645Test {
    private val k = EdgeObservationBook9645.Key("a|b", "CORE", 1_001L, 900_000L, "LIVE", 8801)
    private val v = EdgeObservationBook9645.Outcome(true, 7.0, 6.0, true, false)
    private val first = EdgeObservationBook9645.Result.FIRST
    private val repeated = EdgeObservationBook9645.Result.REPEATED
    private val conflict = EdgeObservationBook9645.Result.CONFLICT

    @Test fun exactReplayAndConflictDoNotReplaceTheFirstOutcomeAcrossRestart() {
        val book = EdgeObservationBook9645()
        assertEquals(first, book.record(k, v))
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { book.write(it) }
        val restored = EdgeObservationBook9645()
        DataInputStream(out.toByteArray().inputStream()).use { restored.restore(it) }
        for (changed in listOf(v.copy(net = -1.0), v.copy(target = -3.0), v.copy(seen = false),
            v.copy(filled = false), v.copy(witnessed = true))) {
            assertEquals(conflict, restored.record(k, changed))
        }
        assertEquals(repeated, restored.record(k, v))
        for (other in listOf(k.copy(mint = "a"), k.copy(lane = "EXPRESS"), k.copy(at = 1_002L),
            k.copy(mode = "PAPER"), k.copy(horizon = 300_000L), k.copy(epoch = 8802))) {
            assertEquals(first, restored.record(other, v))
        }
    }

    @Test fun seedRowsMatchFullIdentityAndUseExactTargetInput() {
        val seed = EdgeObservationBook9645()
        assertEquals(first, seed.record(k, v))
        val row = JSONObject().put("mint", k.mint).put("lane", " core ").put("t", k.at).put("horizonMs", k.horizon)
            .put("mode9645", k.mode).put("modelEpoch", k.epoch).put("fill", true).put("net", 7.000001)
            .put("targetInputNet9043", 7.0).put("sawLow9204", true)
        assertEquals(repeated, seed.record(row, v.target))
        assertEquals(conflict, seed.record(row.put("fill", false), v.target))
        row.remove("mode9645")
        assertEquals(first, seed.record(row, v.target))
    }

    @Test fun legacyCheckpointLoadsAndCapacityRetainsOnlyTheMostRecentDistinctKeys() {
        val book = EdgeObservationBook9645(2)
        book.restore(DataInputStream(ByteArray(0).inputStream()))
        assertEquals(first, book.record(k, v))
        assertEquals(first, book.record(k.copy(at = 2), v))
        assertEquals(first, book.record(k.copy(at = 3), v))
        assertEquals(repeated, book.record(k.copy(at = 2), v))
        assertEquals(first, book.record(k, v))
        assertThrows(EOFException::class.java) {
            book.restore(DataInputStream(byteArrayOf(0,0,37,-83,0,0,0,1).inputStream()))
        }
    }

    @Test fun fallbackAndRetainedValuesNeverAcquireCurrentV3Provenance() {
        val source = EdgeScoreSource9645
        assertEquals("ENTRY_SCORE", source.origin(null, 65.0, null, null))
        assertEquals("MISSING", source.origin(null, 0.0, null, null))
        assertEquals("UNVERIFIED_CACHE", source.origin(60, 2.0, null, null))
        assertEquals("CACHE_MISMATCH", source.origin(60, 2.0, "EXECUTE", 10))
        for (state in listOf("ERROR","SHADOW_ONLY","BLOCKED","REJECTED","FATAL","NOT_READY"))
            assertEquals("SUPERSEDED", source.origin(60, 2.0, state, 60))
        for (state in listOf("EXECUTE","WATCH")) assertEquals(state, source.origin(0, 2.0, state, 0))
    }

    @Test fun learnerClaimsBeforeOosModelAndSecondaryConsumersAndEachSeedChecksItsOwnRows() {
        val src = File("src/main/kotlin/com/lifecyclebot/engine/truth/EdgeModel8537.kt").readText()
        val learn = src.substringAfter("fun learn(s: Snap, netPct: Double").substringBefore("fun verdict(")
        val check = learn.indexOf("if (!firstObservation9645(")
        for (call in listOf("oos.getOrPut(", "seen9204.getOrPut(", "global.learn(", "ownModel8722(",
            "Mind8746.learn8746(", "PocketLedger8610.learn8610(", "appendDataset(")) assertTrue(call, check in 0 until learn.indexOf(call))
        assertTrue(src.contains("observations9645.write(o)"))
        assertTrue(src.contains("observations9645.restore(i)"))
        assertTrue(src.contains("observations9645.record(o, y)"))
        assertTrue(src.contains("seed.record(o, it.third)"))
        assertTrue(src.contains("seed.record(observation, r.third)"))
        assertTrue(src.contains("r.optString(\"scoreOrigin9645\", \"LEGACY_UNKNOWN\")"))
        assertTrue(src.contains("raw.put(\"scoreOrigin9645\", r.scoreOrigin9645)"))
        assertTrue(src.contains("org.json.JSONObject.quote(r.scoreOrigin9645)"))
    }
}
