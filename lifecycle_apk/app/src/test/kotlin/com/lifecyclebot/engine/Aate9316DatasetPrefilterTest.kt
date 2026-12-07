package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AgeProof9001
import com.lifecyclebot.engine.truth.DatasetReplay8863
import com.lifecyclebot.engine.truth.EdgeModel8537
import com.lifecyclebot.engine.truth.ForwardLabelRecipe9043
import com.lifecyclebot.engine.truth.FrozenEdgeTarget9043
import com.lifecyclebot.engine.truth.LearningEpoch8164
import com.lifecyclebot.engine.truth.PocketLedger8610
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Aate9316DatasetPrefilterTest {
    private val epoch = 1_796_482_363_785L
    private val mint = "Frozen9043AAAAAAAAAAAAAAAAAAAAAAAAAAAAAApump"

    @After fun reset() {
        LearningEpoch8164.setForTest8164(0L)
        AgeProof9001.resetForTest9001()
        DatasetReplay8863.resetForTest8863()
    }

    private fun written(at: Long = epoch + 1, filled: Boolean = false): String {
        val raw = EdgeModel8537.Raw("CORE", "TEST", 25_000.0, 50_000.0, 3.0, 1.0, 2.0, -1.0,
            60.0, 1.0, 2.0, 1.2, 20.0, "BASE", 60.0, 3.0)
        val play = ForwardLabelRecipe9043.Play(15.0, listOf(40.0 to 0.6, 120.0 to 0.7))
        val recipe = ForwardLabelRecipe9043(at, play, play, play, false, true, 10_000L, 0L, 35.0, 10.0, 0.55)
        val snap = EdgeModel8537.Snap(raw, EdgeModel8537.vectorOf(raw), 12.0, "CORE", at, mint, true,
            PocketLedger8610.targetHorizon("CORE"), targetStopPct9043 = 15.0,
            targetRecipe9043 = FrozenEdgeTarget9043.RECIPE, targetStopBasis9043 = "LANE_POLICY",
            labelRecipe9043 = recipe.json9043().toString())
        return EdgeModel8537.datasetLine(snap, 10.0, filled = filled, labelObservedAtMs = at + 900_000L)
    }

    private fun legacy(at: Long = epoch + 1, filled: Boolean = false, admitted: Boolean = true): String =
        """{"t":$at,"horizonMs":900000,"mint":"$mint","lane":"CORE","age":3.0,"mcap":50000.0,"cost":3.0,"net":10.0,"modelEpoch":8801,"venueScopeEpoch":8660,"admitted":$admitted,"fill":$filled,"witness":false}"""

    @Test fun currentWriterUnfilledRecipeIsRefusedWithoutChangingItsRecord() {
        val line = written()
        val before = JSONObject(line)
        assertTrue(before.has("labelRecipe9043"))
        assertFalse(EdgeModel8537.replayAccept8642(before))
        assertTrue(EdgeModel8537.refusedUnparsed8863(line, epoch))
        assertEquals(line, written())
        assertEquals(FrozenEdgeTarget9043.DECISION_FROZEN, before.getString("targetOrigin9043"))
        assertEquals(10.0, before.getDouble("targetInputNet9043"), 0.0)
    }

    @Test fun filledAndUnknownRootTypesRemainForTheParser() {
        LearningEpoch8164.setForTest8164(epoch)
        val filled = written(filled = true)
        assertTrue(EdgeModel8537.replayAccept8642(JSONObject(filled)))
        assertFalse(EdgeModel8537.refusedUnparsed8863(filled, epoch))
        for (value in listOf("true", "null", "0", "1", "\"false\"", "[]", "{}", "[false]")) {
            assertFalse(value, EdgeModel8537.refusedUnparsed8863("""{"t":2001,"fill":$value,"nested":{"fill":false}}""", 2000L))
        }
    }

    @Test fun nestedValuesAndStringPayloadsCannotImpersonateRootFill() {
        val lines = listOf(
            """{"t":2001,"nested":{"fill":false},"fill":true}""",
            """{"t":2001,"items":[{"fill":false}]}""",
            """{"t":2001,"text":"\"fill\":false","fill":true}""",
            """{"t":2001,"text":"{\"fill\":false}","items":[false,true,null]}""",
            """[{"t":2001,"fill":false}]""",
        )
        for (line in lines) assertFalse(line, EdgeModel8537.refusedUnparsed8863(line, 2000L))
    }

    @Test fun whitespaceAndNestedPayloadsKeepTheRootMeaning() {
        val line = " \n\t{\"t\" : 2001, \"fill\" \t: false, \"recipe\" : {\"tiers\":[[40,0.6],[120,7e-1]],\"s\":\"brace } [ \\\" \\u0061\"},\"v\":-1.5E+2}\r\n"
        assertFalse(JSONObject(line).getBoolean("fill"))
        assertTrue(EdgeModel8537.refusedUnparsed8863(line, 2000L))
        val nestedBefore = """{"t":2001,"recipe":{"tiers":[[40,0.6]],"n":null},"fill":false}"""
        assertTrue(EdgeModel8537.refusedUnparsed8863(nestedBefore, 2000L))
    }

    @Test fun duplicateAndEscapedRootKeysStayWithTheParser() {
        val rows = listOf(
            """{"t":1000,"t":3000,"fill":true}""",
            """{"t":1000,"t" :3000,"fill":true}""",
            """{"t":1000,"\u0074":3000,"fill":true}""",
            """{"t":3000,"fill":false,"fill":true}""",
            """{"t":3000,"fill":false,"fill" :true}""",
            """{"t":3000,"fill":false,"\u0066ill":true}""",
            """{"t":3000,"\u0066ill":true,"fill":false}""",
            """{"t":3000,"fill":false,"fill":false}""",
            """{"t":3000,"fill":false,"unrelated\u006bey":1}""",
        )
        // Android's JSONObject and the host JSON implementation have different duplicate-key leniency.
        // Neither gets preempted: ambiguous root spelling is always left to the installed parser.
        for (row in rows) assertFalse(row, EdgeModel8537.refusedUnparsed8863(row, 2000L))
    }

    @Test fun malformedNonstandardAndTrailingTextStayWithTheParser() {
        val rows = listOf(
            """{"t":1000,"fill":true} trailing""",
            """{"fill":false}[]""", """{"fill":false} {}""", """{"fill":false,}""",
            """{"fill":false,"x":[1,]}""", """{"fill":false,"x":{"a":1,}}""",
            """{"fill":false,"x":[}""", """{"fill":false,"x":01}""",
            """{"fill":false,"x":1.}""", """{"fill":false,"x":1e+}""",
            """{"fill":false,"x":+1}""", """{"fill":false,"x":NaN}""",
            """{"fill":false,"x":Infinity}""", """{"fill":false,"x":"\u00xz"}""",
            """{"fill":false,"x":"\q"}""", "{\"fill\":false,\"x\":\"newline\n\"}",
            """{"fill":falseness}""", """{"fill":false true}""", """{"fill":false;"x":1}""",
            """{'fill':false}""", """{fill:false}""", """{"fill":false/*comment*/}""",
            """{"fill":false,"x":"unterminated}""", """{"fill":false""", "",
        )
        for (row in rows) assertFalse(row, EdgeModel8537.refusedUnparsed8863(row, 2000L))
    }

    @Test fun legacyTimestampRecognitionKeepsItsOriginalBoundaries() {
        assertTrue(EdgeModel8537.refusedUnparsed8863(legacy(epoch - 1, filled = true), epoch))
        assertFalse(EdgeModel8537.refusedUnparsed8863(legacy(epoch, filled = true), epoch))
        assertFalse(EdgeModel8537.refusedUnparsed8863(legacy(epoch + 1, filled = true), epoch))
        for (row in listOf(
            """{"fill":true,"t":1000}""", """{"t":0777,"fill":true}""",
            """{"t":"1000","fill":true}""", """{"t":1000}""",
            """{"t":1000000000000000000000,"fill":true}""", """{"t":1000.0,"fill":true}""",
        )) assertFalse(row, EdgeModel8537.refusedUnparsed8863(row, 2000L))
    }

    @Test fun excessiveNestingFallsBackWithoutRecursingUnboundedly() {
        val row = """{"fill":false,"nested":${"[".repeat(64)}0${"]".repeat(64)}}"""
        assertFalse(EdgeModel8537.refusedUnparsed8863(row, epoch))
        assertFalse(JSONObject(row).getBoolean("fill"))
    }

    @Test fun productionReplayPreservesEveryAcceptedRowAndItsOrder() {
        LearningEpoch8164.setForTest8164(epoch)
        val lines = listOf(written(epoch - 1, true), written(epoch + 1, true), written(epoch + 2, false),
            written(epoch + 3, true), legacy(epoch + 4, false), written(epoch + 5, true))
        val direct = ArrayList<String>()
        val fast = ArrayList<String>()
        val plain = DatasetReplay8863.pass8863(lines.asSequence(), EdgeModel8537::replayAccept8642,
            listOf({ direct.add(it.toString()) }), refused = { false })
        val filtered = DatasetReplay8863.pass8863(lines.asSequence(), EdgeModel8537::replayAccept8642,
            listOf({ fast.add(it.toString()) }))
        assertEquals(direct, fast)
        assertEquals(3L, filtered.accepted)
        assertEquals(plain.accepted, filtered.accepted)
        assertEquals(6L, plain.parsed)
        assertEquals(3L, filtered.parsed)
        assertEquals(3L, filtered.refusedUnparsed)
    }

    private fun seedAge(rows: List<String>) {
        val file = File.createTempFile("aate-9316-age-", ".jsonl")
        try {
            file.writeText(rows.joinToString("\n", postfix = "\n"))
            val method = EdgeModel8537::class.java.getDeclaredMethod("seedAgeProof9005", File::class.java)
            method.isAccessible = true
            method.invoke(EdgeModel8537, file)
        } finally { file.delete() }
    }

    @Test fun ageReplayMatchesLiveCoverageForFlatAndFrozenRecipes() {
        LearningEpoch8164.setForTest8164(epoch)
        AgeProof9001.resetForTest9001()
        repeat(3) { AgeProof9001.note9001("CORE", 3.0, 10.0, true, true) }
        repeat(2) { AgeProof9001.note9001("CORE", 3.0, Double.NaN, true, false) }
        val warm = AgeProof9001.unpricedPct9006("CORE|UNDER_15M")
        assertEquals(40, warm)
        AgeProof9001.resetForTest9001()
        seedAge(listOf(written(epoch + 1, true), legacy(epoch + 2, true), written(epoch + 3, true),
            legacy(epoch + 4, false), written(epoch + 5, false)))
        assertEquals(warm, AgeProof9001.unpricedPct9006("CORE|UNDER_15M"))
        val status = AgeProof9001.statusLine9001()
        assertTrue(status, status.contains("seeded:3/5"))
        assertTrue(status, status.contains("UNDER_15M=n3/+10.0%/unpriced40%"))
    }

    @Test fun ageReplayExcludesOldOrRefusedRowsAndRetainsTheEpochBoundary() {
        LearningEpoch8164.setForTest8164(epoch)
        AgeProof9001.resetForTest9001()
        val oldReordered = legacy(epoch - 1).replace("{\"t\":${epoch - 1},", "{").dropLast(1) + ",\"t\":${epoch - 1}}"
        seedAge(listOf(legacy(epoch, true), written(epoch + 1, true), legacy(epoch, false),
            written(epoch - 1, false), oldReordered, legacy(epoch + 2, false, admitted = false)))
        assertEquals(33, AgeProof9001.unpricedPct9006("CORE|UNDER_15M"))
        val status = AgeProof9001.statusLine9001()
        assertTrue(status, status.contains("seeded:2/6"))
        assertTrue(status, status.contains("UNDER_15M=n2/+10.0%/unpriced33%"))
    }

    @Test fun ageCoverageModeRetainsCurrentUnfilledRowsInBothSchemas() {
        for (row in listOf(legacy(), written())) {
            assertTrue(EdgeModel8537.refusedUnparsed8863(row, epoch))
            assertFalse(EdgeModel8537.refusedUnparsed8863(row, epoch, requireFilled = false))
        }
        assertTrue(EdgeModel8537.refusedUnparsed8863(written(epoch - 1), epoch, requireFilled = false))
    }
}
