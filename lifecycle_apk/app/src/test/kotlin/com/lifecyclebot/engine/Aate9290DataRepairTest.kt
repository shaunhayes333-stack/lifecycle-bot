package com.lifecyclebot.engine

import com.lifecyclebot.network.LogsEnvelope9290
import com.lifecyclebot.engine.truth.CoinGrades9286
import com.lifecyclebot.engine.truth.RobustLabelRead8185
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9290DataRepairTest {
    @Test fun measuredPoolOwnershipCannotOverrideTheCustodyProof() {
        val root = java.io.File("src/main/kotlin/com/lifecyclebot/engine")
        for (file in listOf("LiquidityOwnership8522.kt", "PreTradeHardGate.kt", "TokenSafetyChecker.kt")) {
            val code = root.resolve(file).readText().replace(Regex("""/\*[\s\S]*?\*/|//[^\n]*"""), "")
            assertFalse("pool ownership measurements changed a money decision in $file",
                Regex("""PoolLock8895\.\w+8997\(""").containsMatchIn(code))
        }
    }

    @Test fun onlyTheMatchedLogsValueCanProveFailure() {
        val prefix = """{"jsonrpc":"2.0","method":"logsNotification","params":{"result":{"context":{"slot":42},"value":{"""
        val failure = """"err":{"InstructionError":[1,2]},"logs":[]}},"subscription":7}}"""
        assertTrue(LogsEnvelope9290.failed(prefix + failure))
        assertTrue(LogsEnvelope9290.failed(prefix + """"signature":"ABC123",""" + failure))
        assertFalse(LogsEnvelope9290.failed(prefix + """"err":null,"logs":["Program log: \"err\":{}"]}},"subscription":7}}"""))
        assertFalse(LogsEnvelope9290.failed(prefix + """"logs":[{"err":{}}],"err":null"""))
        assertFalse(LogsEnvelope9290.failed(prefix.replace("logsNotification","accountNotification") + failure))
    }

    @Test fun aLaneLearnsOnlyFromItsOwnDatedDesignAndBoundedUnits() {
        val exit = JSONObject().put("kind","TP").put("design","tp30/sl8/20m").put("net",1345457.7)
        val row = JSONObject().put("net",0.0).put("t",1800000000000L).put("lane","EXPRESS").put("horizonMs",3600000L).put("cost",3).put("laneExit9077",exit)
        assertNull(CoinGrades9286.modeledNet9290(row))
        exit.put("basis9286",1)
        assertNull("legacy modeled labels do not certify corrected observation clocks", CoinGrades9286.modeledNet9290(row))
        exit.put("pathBasis9308",com.lifecyclebot.engine.truth.PathCompletion9308.BASIS)
            .put("entryMs9308",1800000000000L).put("deadlineMs9308",1800001200000L)
            .put("quoteMs9308",1800000060000L).put("witnessMs9308",1800000060000L)
        assertEquals(RobustLabelRead8185.clampLabel8187(1345457.7), CoinGrades9286.modeledNet9290(row)!!, 0.0)
        row.put("lane","MOONSHOT")
        assertNull(CoinGrades9286.modeledNet9290(row))
        row.put("lane","EXPRESS").put("cost",-1)
        assertNull(CoinGrades9286.modeledNet9290(row))
    }
}
