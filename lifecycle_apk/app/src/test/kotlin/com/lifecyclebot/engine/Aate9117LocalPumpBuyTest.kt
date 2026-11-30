package com.lifecyclebot.engine

import com.lifecyclebot.network.HeliusSenderEnvelope7250
import com.lifecyclebot.network.PumpCurveKeys7269
import com.lifecyclebot.network.PumpLocalProof9117
import com.lifecyclebot.network.PumpLocalTx9117
import io.github.novacrypto.base58.Base58
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * V5.0.9117 — a SOL-paired pump.fun curve buy is built locally as pump.fun's published `buy_exact_quote_in_v3`
 * (idl/pump.json, docs/instructions/TRADE_V3.md), proven by on-chain simulation before it is trusted.
 */
class Aate9117LocalPumpBuyTest {
    private val x = PumpLocalTx9117
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()
    private val user = Base58.base58Encode(ByteArray(32) { (it * 7 + 3).toByte() })
    private val mint = Base58.base58Encode(ByteArray(32) { (it * 11 + 5).toByte() })

    private fun curveBytes(vTok: Long, vQuote: Long, realTok: Long, complete: Boolean = false, cashback: Boolean = false,
                           quote: ByteArray = ByteArray(32), creatorBps: Long = 0L): ByteArray {
        val b = ByteArray(200)
        x.DISC_BONDING_CURVE_9117.copyInto(b, 0)
        fun put(o: Int, v: Long) { for (i in 0 until 8) b[o + i] = ((v ushr (8 * i)) and 0xff).toByte() }
        put(8, vTok); put(16, vQuote); put(24, realTok); put(40, 1_000_000_000_000_000L)
        b[48] = if (complete) 1 else 0; b[82] = if (cashback) 1 else 0
        quote.copyInto(b, 83); put(115, creatorBps)
        return b
    }

    @Test fun thePdaRuleReproducesPumpFunsPublishedAddresses() {
        val pump = Base58.base58Decode(x.PUMP_PROGRAM_9117)
        assertEquals("fee_config as published in TRADE_V3.md", x.FEE_CONFIG_9117,
            PumpCurveKeys7269.findProgramAddress7392(listOf("fee_config".toByteArray(), pump), "pfeeUxB6jkeY1Hxd7CsFCAjcbHA9rWtchMGdZ6VojVZ"))
        assertEquals("4wTV1YmiEkRvAtNtsSGPtUrqRYQMe5SKy2uB4Jjaxnjf", PumpCurveKeys7269.findProgramAddress7392(listOf("global".toByteArray()), x.PUMP_PROGRAM_9117))
        assertEquals("Ce6TQqeHC9p8KetsN6JsjHK7UTZk7nasjjnr7XxXp9F1", PumpCurveKeys7269.findProgramAddress7392(listOf("__event_authority".toByteArray()), x.PUMP_PROGRAM_9117))
        assertEquals(8, x.BUYBACK_9117.toSet().size)
    }

    @Test fun theCurveIsReadAndOnlyAPlainSolCurveIsBuiltHere() {
        val c = x.decodeCurve9117(curveBytes(1_000_000_000_000_000L, 30_000_000_000L, 793_000_000_000_000L))!!
        assertEquals(1_000_000_000_000_000L, c.virtualTokens); assertEquals(30_000_000_000L, c.virtualQuote)
        assertEquals(x.WSOL_9117, c.quoteMint); assertFalse(c.cashback); assertFalse(c.complete)
        assertNull(x.refusal9117(c, 100_000_000L))
        assertEquals("LOCAL_PUMP_NO_CURVE_9117", x.refusal9117(x.decodeCurve9117(ByteArray(100)), 1L))
        assertEquals("LOCAL_PUMP_CASHBACK_COIN_9117", x.refusal9117(x.decodeCurve9117(curveBytes(1_000L, 1_000L, 500L, cashback = true)), 1L))
        assertEquals("LOCAL_PUMP_CURVE_COMPLETE_9117", x.refusal9117(x.decodeCurve9117(curveBytes(1_000L, 1_000L, 500L, complete = true)), 1L))
        assertEquals("LOCAL_PUMP_PAIRED_COIN_9117", x.refusal9117(x.decodeCurve9117(curveBytes(1_000L, 1_000L, 500L, quote = ByteArray(32) { 9 })), 1L))
        // near the end of the curve (real tokens almost gone) a buy becomes a synthetic migration: not built here
        val end = x.decodeCurve9117(curveBytes(300_000_000_000_000L, 100_000_000_000L, 10_000_000_000_000L))!!
        assertEquals("LOCAL_PUMP_NEAR_COMPLETION_9117", x.refusal9117(end, 2_000_000_000L))
        // an older, shorter account reads its new fields as defaults (SOL quote, not cashback)
        val short = curveBytes(1_000L, 1_000L, 500L).copyOf(81)
        assertEquals(x.WSOL_9117, x.decodeCurve9117(short)!!.quoteMint)
    }

    @Test fun theMinimumOutIsTheCurvesConstantProductLessFeesAndSlippage() {
        val c = x.decodeCurve9117(curveBytes(1_073_000_000_000_000L, 30_000_000_000L, 793_100_000_000_000L))!!
        val lamports = 100_000_000L                                         // 0.1 SOL
        val net = lamports * 10_000L / (10_000L + 125L)
        val out = java.math.BigInteger.valueOf(1_073_000_000_000_000L) * java.math.BigInteger.valueOf(net) /
            java.math.BigInteger.valueOf(30_000_000_000L + net)
        assertEquals((out * java.math.BigInteger.valueOf(90L) / java.math.BigInteger.valueOf(100L)).toLong(), x.minTokensOut9117(c, lamports, 10))
        assertTrue("a custom creator fee lowers the floor", x.minTokensOut9117(x.decodeCurve9117(curveBytes(1_073_000_000_000_000L,
            30_000_000_000L, 793_100_000_000_000L, creatorBps = 300L))!!, lamports, 10) < x.minTokensOut9117(c, lamports, 10))
    }

    @Test fun theTransactionIsTheV3BuyInTheDocumentedAccountOrderAndTakesTheSenderTip() {
        val b64 = x.buyTx9117(user, mint, x.TOKEN_PROGRAM_9117, 100_000_000L, 123L, 1_000_000L)
        val raw = Base64.getDecoder().decode(b64)
        assertEquals(1, raw[0].toInt()); assertTrue("unsigned", raw.copyOfRange(1, 65).all { it.toInt() == 0 })
        assertEquals(0x80, raw[65].toInt() and 0xff)
        assertEquals("one signer: the user", 1, raw[66].toInt())
        val keys = x.keysOf9117(b64)
        assertEquals("the fee payer leads", user, keys[0])
        assertTrue(keys.containsAll(listOf(x.PUMP_PROGRAM_9117, x.FEE_CONFIG_9117, mint, x.WSOL_9117, "ComputeBudget111111111111111111111111111111",
            "ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL", x.ata9117(user, mint, x.TOKEN_PROGRAM_9117))))
        assertEquals("no duplicate keys", keys.size, keys.toSet().size)
        assertTrue(raw.size < 1_232)
        // the buy instruction's data: discriminator, spendable lamports, min tokens, partial_fill false
        val data = x.DISC_BUY_EXACT_QUOTE_IN_V3_9117 + ByteArray(8) { ((100_000_000L ushr (8 * it)) and 0xff).toByte() } +
            ByteArray(8) { ((123L ushr (8 * it)) and 0xff).toByte() } + byteArrayOf(0)
        assertTrue("buy data present", Base58.base58Encode(raw).isNotEmpty() && indexOf(raw, data) > 0)
        // the existing Sender envelope accepts it (it needs the CU price instruction) and the blockhash writer parses it
        val env = HeliusSenderEnvelope7250.build(b64, user, 200_000L)
        assertTrue(env.hasComputeUnitPrice); assertTrue(env.wireBytes < 1_232)
        assertNotNull(PumpLanding8288.replaceBlockhash8288(raw, ByteArray(32) { 1 }))
        // Token-2022 coins use their own program for the buyer's account
        assertTrue(x.keysOf9117(x.buyTx9117(user, mint, x.TOKEN_2022_9117, 1L, 1L, 1L)).contains(x.ata9117(user, mint, x.TOKEN_2022_9117)))
    }

    private fun indexOf(hay: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..hay.size - needle.size) { for (j in needle.indices) if (hay[i + j] != needle[j]) continue@outer; return i }
        return -1
    }

    @Test fun aLocalBuildIsSimulatedUntilProvenAndTurnedOffWhenItKeepsFailing() {
        PumpLocalProof9117.resetForTest9117()
        try {
            assertTrue(PumpLocalProof9117.mustSimulate9117()); assertTrue(PumpLocalProof9117.enabled9117())
            repeat(PumpLocalProof9117.PROVEN_AFTER_9117) { PumpLocalProof9117.noteSim9117(null) }
            assertFalse(PumpLocalProof9117.mustSimulate9117())
            PumpLocalProof9117.noteSim9117("Simulate failed: custom 6000")
            assertTrue("one failure re-arms the proof", PumpLocalProof9117.mustSimulate9117())
            repeat(PumpLocalProof9117.OFF_AFTER_9117 - 1) { PumpLocalProof9117.noteSim9117("x") }
            assertFalse(PumpLocalProof9117.enabled9117())
            assertTrue(PumpLocalProof9117.statusLine9117().contains("on=false"))
        } finally { PumpLocalProof9117.resetForTest9117() }
    }

    @Test fun wired() {
        val ex = src("engine/Executor.kt")
        assertTrue(ex.contains("val built = local9117 ?: com.lifecyclebot.network.PumpFunDirectApi.buildBuyTx("))
        assertTrue(ex.contains("if (com.lifecyclebot.network.PumpLocalProof9117.mustSimulate9117()) {"))
        assertTrue(ex.contains("PipelineHealthCollector.labelInc(\"BUY_LOCAL_PUMP_FIRST_9117\")"))
        assertTrue(src("engine/truth/ExecTrace9087.kt").contains("PumpLocalProof9117.statusLine9117()"))
    }
}
