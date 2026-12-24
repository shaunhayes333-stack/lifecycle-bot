package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.ConcentratedPrice8418
import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.engine.truth.PumpFunCoin9032
import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.DexPools8285
import com.lifecyclebot.network.HeliusCurveTape8354
import com.lifecyclebot.network.PoolVirtualQuote8952
import com.lifecyclebot.network.PumpSwapTape8307
import com.lifecyclebot.network.QuoteTruth8952
import org.json.JSONArray
import org.json.JSONObject
import com.lifecyclebot.network.PumpCurveKeys7269
import com.lifecyclebot.network.PumpMints9105
import com.lifecyclebot.network.PumpSwapPools8750
import io.github.novacrypto.base58.Base58
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * V5.0.9105 — a pump.fun coin is known by the program that emitted its events (or created its PumpSwap pool), not by a
 * "pump" suffix: the owner's 30 Nov manual trade 4uA8HhXaoi9AAPa6QWWsSX9AaAsdmssLJQBfNYEXZKXZ was invisible to the bot.
 */
class Aate9105SuffixlessPumpTest {
    private val PUMP = HeliusCurveTape8354.PUMP_PROGRAM_8354
    private val OWNER_COIN = "4uA8HhXaoi9AAPa6QWWsSX9AaAsdmssLJQBfNYEXZKXZ"
    private val OTHER_PROGRAM = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
    private val USER = "4Nd1mBQtrMJVYVfKf2PJy9NZUZdTAsp7D4xWLs4gDB4T"
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private val TSLAX = "XsDoVfqeBukxuZHWhdvWHBhgEHjGNst4MLodqsJHzoB"   // Tesla xStock (pump.fun Supported Pair Assets)
    private val USDC = ChainLaunchFeed8179.USDC_8179
    private val rate0 = OnChainDepth8038.rateFor9105

    @Before fun fresh() { PumpMints9105.resetForTest9105(); PumpFunCoin9032.resetForTest9032(); QuoteTruth8952.resetForTest8952(); PoolVirtualQuote8952.resetForTest8952(); ConcentratedPrice8418.resetForTests8418() }
    @After fun back() { PumpMints9105.resetForTest9105(); PumpFunCoin9032.resetForTest9032(); QuoteTruth8952.resetForTest8952(); OnChainDepth8038.rateFor9105 = rate0; ConcentratedPrice8418.resetForTests8418() }

    private fun u64(v: Long) = ByteArray(8) { i -> ((v ushr (8 * i)) and 0xFF).toByte() }
    private fun tradeLine(mint: String): String {
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte()))
        out.write(Base58.base58Decode(mint)); out.write(u64(1_000_000_000L)); out.write(u64(30_000_000_000_000L))
        out.write(byteArrayOf(1)); out.write(Base58.base58Decode(USER)); out.write(u64(1_760_000_123L))
        out.write(u64(31_000_000_000L)); out.write(u64(1_040_000_000_000_000L))
        out.write(u64(1_000_000_000L)); out.write(u64(760_000_000_000_000L))
        return "Program data: " + java.util.Base64.getEncoder().encodeToString(out.toByteArray())
    }

    @Test fun theProgramThatEmittedTheLineIsReadFromTheStack() {
        val logs = listOf(
            "Program $OTHER_PROGRAM invoke [1]",
            "Program data: AAAA",                                   // 1: the router's own line
            "Program $PUMP invoke [2]",
            "Program log: Instruction: Buy",
            "Program data: BBBB",                                   // 4: pump.fun's
            "Program $PUMP consumed 30000 of 200000 compute units",
            "Program $PUMP success",
            "Program data: CCCC",                                   // 7: the router's again
            "Program $OTHER_PROGRAM success")
        assertEquals(setOf(4), HeliusCurveTape8354.pumpEmitted9105(logs))
        assertEquals("a truncated stack vouches for nothing", emptySet<Int>(),
            HeliusCurveTape8354.pumpEmitted9105(listOf("Program $PUMP invoke [1]", "Log truncated", "Program data: BBBB")))
    }

    @Test fun aSuffixlessCoinThePumpProgramTradedIsAPumpFunCoin() {
        assertFalse(PumpCurveKeys7269.isPumpMint8658(OWNER_COIN))
        // the same event under another program is not pump.fun's word
        HeliusCurveTape8354.tradesInLogs8354(listOf("Program $OTHER_PROGRAM invoke [1]", tradeLine(OWNER_COIN), "Program $OTHER_PROGRAM success"))
        assertFalse(PumpCurveKeys7269.isPumpMint8658(OWNER_COIN))
        assertFalse(PumpFunCoin9032.programKnows9032(OWNER_COIN))
        val evs = HeliusCurveTape8354.tradesInLogs8354(listOf("Program $PUMP invoke [1]", tradeLine(OWNER_COIN), "Program $PUMP success"))
        assertEquals(OWNER_COIN, evs.single().mint)
        assertTrue(PumpCurveKeys7269.isPumpMint8658(OWNER_COIN))
        assertTrue("LP custody consumes the same full-mint program attestation", PumpFunCoin9032.programKnows9032(OWNER_COIN))
        assertTrue(PumpMints9105.statusLine9105().contains("withoutPumpSuffix=1"))
        assertTrue("the suffix still counts", PumpCurveKeys7269.isPumpMint8658("B6DfUsHYvvDjunsCWFiYcJSNMghfW7W3Hr82wSGqpump"))
    }

    @Test fun aTradeThatCannotBePricedYetStillNamesItsCoin() {
        // discriminator + mint only: too short to decode, as a paired coin's event is undecodable until its quote has a rate
        val short = java.io.ByteArrayOutputStream().also {
            it.write(byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte()))
            it.write(Base58.base58Decode(OWNER_COIN)); it.write(ByteArray(20))
        }.toByteArray()
        val line = "Program data: " + java.util.Base64.getEncoder().encodeToString(short)
        assertEquals(OWNER_COIN, ChainLaunchFeed8179.tradeEventMint9105(line))
        assertNull(ChainLaunchFeed8179.tradeEventMint9105("Program data: AAAA"))
        assertNull(ChainLaunchFeed8179.decodeTradeEventLine8179(line))
        assertTrue(HeliusCurveTape8354.tradesInLogs8354(listOf("Program $PUMP invoke [1]", line, "Program $PUMP success")).isEmpty())
        assertTrue(PumpCurveKeys7269.isPumpMint8658(OWNER_COIN))
        assertTrue("quote pricing is not needed to recognize who created the coin", PumpFunCoin9032.programKnows9032(OWNER_COIN))
    }

    @Test fun aRegistryAttestationDoesNotLeakToAnotherMintOrSurviveAReset() {
        PumpMints9105.confirm9105(OWNER_COIN, "PROGRAM_CREATE", 1_800_000_000_000L)
        assertTrue(PumpFunCoin9032.programKnows9032(OWNER_COIN))
        assertFalse(PumpFunCoin9032.programKnows9032(OWNER_COIN.dropLast(1) + "Y"))
        PumpMints9105.resetForTest9105()
        PumpFunCoin9032.resetForTest9032()
        assertFalse(PumpFunCoin9032.programKnows9032(OWNER_COIN))
        assertFalse("a valid vanity suffix still is not program evidence",
            PumpFunCoin9032.programKnows9032("C6DfUsHYvvDjunsCWFiYcJSNMghfW7W3Hr82wSGqpump"))
        assertFalse("the established Mayhem supply exclusion is unchanged",
            PumpFunCoin9032.byConstruction9032(true, true, 2.0e9))
    }

    @Test fun aPoolPumpFunsMigrationCreatedVouchesForItsBase() {
        val authority = PumpCurveKeys7269.findProgramAddress7392(listOf("pool-authority".toByteArray(), Base58.base58Decode(OWNER_COIN)), PUMP)!!
        fun pool(index: Int, creator: String) = ByteArray(211).also { b ->
            b[9] = index.toByte(); b[10] = 0
            Base58.base58Decode(creator).copyInto(b, 11)
            Base58.base58Decode(OWNER_COIN).copyInto(b, 43)
        }
        assertEquals(0 to authority, PumpSwapPools8750.indexAndCreator9105(pool(0, authority)))
        assertTrue(PumpSwapPools8750.pumpMigratedPool9105(pool(0, authority), OWNER_COIN))
        assertFalse("another index is not the migration's pool", PumpSwapPools8750.pumpMigratedPool9105(pool(1, authority), OWNER_COIN))
        assertFalse("another creator is not pump.fun", PumpSwapPools8750.pumpMigratedPool9105(pool(0, USER), OWNER_COIN))
    }

    @Test fun everySuffixTestAsksTheOneQuestion() {
        val root = File("src/main/kotlin/com/lifecyclebot")
        val left = root.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .flatMap { f -> f.readLines().filter { "endsWith(\"pump\"" in it && !it.trimStart().startsWith("//") }.map { "${f.name}: $it" } }
            .filterNot { it.startsWith("PumpCurveKeys7269.kt:") || it.startsWith("PumpMints9105.kt:") }.toList()
        assertTrue(left.joinToString("\n"), left.isEmpty())
        assertTrue(src("network/PumpCurveKeys7269.kt").contains("it.endsWith(\"pump\", ignoreCase = true) || PumpMints9105.known9105(it)"))
        val tape = src("network/HeliusCurveTape8354.kt")
        // V5.0.9728 — the same question, asked once where the frame arrives: only a trade the pump.fun program logged names its coin
        assertTrue(tape.contains("if (t.emitted == true) try { PumpMints9105.confirm9105(t.mint, \"PROGRAM_TRADE\") }"))
        assertTrue(src("network/PumpLogEvents9728.kt").contains("val emitted by lazy(LazyThreadSafetyMode.NONE) { HeliusCurveTape8354.pumpEmitted9105(logs) }"))
        assertTrue(tape.contains("PumpMints9105.confirm9105(ev.mint, \"PROGRAM_CREATE\")"))
        assertTrue(src("network/PumpSwapPools8750.kt").contains("PumpMints9105.confirm9105(base, \"PUMPSWAP_MIGRATED_POOL\")"))
    }

    // ── the paired pools: a coin quoted in another asset, and that asset's own price ──

    private fun vault(mint: String, raw: String, dec: Int) = JSONObject().put("data", JSONObject().put("parsed", JSONObject().put("info",
        JSONObject().put("mint", mint).put("tokenAmount", JSONObject().put("amount", raw).put("decimals", dec)
            .put("uiAmountString", java.math.BigDecimal(raw).movePointLeft(dec).toPlainString())))))

    @Test fun aPoolAgainstAnotherAssetIsReadAtThatAssetsRate() {
        assertEquals(Triple(TSLAX, 2.5, 1_000_000.0), OnChainDepth8038.crossSides9105(OWNER_COIN, OWNER_COIN to 1_000_000.0, TSLAX to 2.5))
        assertNull("a wSOL pool is the old read", OnChainDepth8038.crossSides9105(OWNER_COIN, OWNER_COIN to 1.0, OnChainDepth8038.WSOL to 1.0))
        assertNull(OnChainDepth8038.crossSides9105(OWNER_COIN, TSLAX to 1.0, USDC to 1.0))
        // 250 TSLAx (8 decimals) against 800M coins (6 decimals); no rate yet -> not kept, and not written off as a wrong pool
        OnChainDepth8038.rateFor9105 = { _, _, _ -> Double.NaN }
        val a = vault(OWNER_COIN, "800000000000000", 6); val b = vault(TSLAX, "25000000000", 8)
        assertEquals(OnChainDepth8038.Accept8418.QUOTE_UNPRICED_9105,
            OnChainDepth8038.accept8418(OWNER_COIN, "PairPool9105", OnChainDepth8038.PUMP_AMM, a, b, null, 7_000L))
        assertNull(OnChainDepth8038.freshRead8198(OWNER_COIN, 90_000L, 7_500L))
        OnChainDepth8038.rateFor9105 = { q, _, _ -> if (q == TSLAX) 1.6 else Double.NaN }   // SOL per TSLAx
        assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT,
            OnChainDepth8038.accept8418(OWNER_COIN, "PairPool9105", OnChainDepth8038.PUMP_AMM, a, b, null, 8_000L))
        val r = OnChainDepth8038.freshRead8198(OWNER_COIN, 90_000L, 8_500L)!!
        assertEquals(400.0, r.quoteSol, 1e-9)
        assertEquals(800_000_000.0, r.baseTokens, 1e-3)
        assertTrue(OnChainDepth8038.line9105().contains("quoteUnpriced="))
    }

    @Test fun aQuoteAssetsDollarPoolPricesItWhenItHasNoSolPool() {
        fun row(base: String, quote: String, addr: String, depth: Double) = DexPools8285.PoolRow8285(base, addr, "venue", quote, depth, 1.0, 1.0, 123L)
        val rows = listOf(row(TSLAX, USDC, "deep", 900_000.0), row(TSLAX, ChainLaunchFeed8179.USDT_8179, "thin", 40_000.0),
            row(TSLAX, USDC, "excluded", 5_000_000.0), row(OWNER_COIN, TSLAX, "child", 60_000.0))
        assertTrue(PumpSwapTape8307.independentSolPools9104(TSLAX, "excluded", rows).isEmpty())
        assertEquals(listOf("deep", "thin"), PumpSwapTape8307.independentStablePools9105(TSLAX, "excluded", rows))
        // the concentrated pool's state price is decoded against its own other mint, then converted
        val data = ByteArray(1544)
        Base58.base58Decode(TSLAX).copyInto(data, 73); Base58.base58Decode(USDC).copyInto(data, 105); data[233] = 8; data[234] = 6
        // 400 USDC per TSLAx: raw (USDC base units per TSLAx base unit) = 400 x 10^(6-8) = 4
        val sqrt = java.math.BigDecimal(2.0).multiply(java.math.BigDecimal(java.math.BigInteger.ONE.shiftLeft(64))).toBigInteger().toByteArray()
        for (i in 0 until 16) data[253 + i] = if (i < sqrt.size) sqrt[sqrt.size - 1 - i] else 0
        assertEquals(400.0, ConcentratedPrice8418.decode8418(OnChainDepth8038.RAYDIUM_CLMM_8418, data, TSLAX, 8, 6, USDC)!!, 1e-6)
        assertNull("not a wSOL pool", ConcentratedPrice8418.decode8418(OnChainDepth8038.RAYDIUM_CLMM_8418, data, TSLAX, 8, 9))
        OnChainDepth8038.rateFor9105 = { q, _, _ -> if (q == USDC) 1.0 / 160.0 else Double.NaN }   // SOL at 160 USD
        val poolAcct = JSONObject().put("data", JSONArray().put(java.util.Base64.getEncoder().encodeToString(data)).put("base64"))
        assertEquals(OnChainDepth8038.Accept8418.CONCENTRATED, OnChainDepth8038.accept8418(TSLAX, "TslaUsdc9105", OnChainDepth8038.RAYDIUM_CLMM_8418,
            vault(TSLAX, "100000000000", 8), vault(USDC, "400000000000", 6), poolAcct, 9_000L))
        assertEquals(2.5, ConcentratedPrice8418.fresh8418(TSLAX, 60_000L, 9_500L)!!.solPerCoin, 1e-9)
    }

    @Test fun everyQuoteAssetIsCountedByItsOwnMint() {
        QuoteTruth8952.noteQuoteMint9105(TSLAX, OWNER_COIN, Double.NaN, false, 1_000L)
        QuoteTruth8952.noteQuoteMint9105(TSLAX, OWNER_COIN, Double.NaN, true, 2_000L)
        QuoteTruth8952.noteQuoteMint9105(TSLAX, OWNER_COIN, 1.6, true, 3_000L)
        QuoteTruth8952.noteQuoteMint9105(ChainLaunchFeed8179.WSOL_8179, OWNER_COIN, 1.0, true, 3_000L)   // SOL is not a paired asset
        assertEquals(TSLAX, QuoteTruth8952.quoteMintOf9105(OWNER_COIN))
        val line = QuoteTruth8952.pairedLine9105(8_000L)
        assertTrue(line, line.contains("assets=1 coins=1 XsDoVf..HzoB{OTHER coins=1 priced=1 unpriced=1 noDecimals=1 rate=1.60000SOL age=5s}"))
        // a pool's virtual quote reserves are raw units of its own quote mint
        PoolVirtualQuote8952.note8952("PoolVirt9105aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", 5_000_000_000.0, 1L)   // 50 TSLAx at 8 decimals
        assertEquals(300.0, PoolVirtualQuote8952.effectiveUnits9105("PoolVirt9105aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", 250.0, 8)!!, 1e-9)
        assertEquals(250.0, PoolVirtualQuote8952.effectiveUnits9105("UnknownPool9105aaaaaaaaaaaaaaaaaaaaaaaaaaaaa", 250.0, 8)!!, 1e-9)
    }

    @Test fun thePairedPoolIsWired() {
        val depth = src("engine/truth/OnChainDepth8038.kt")
        assertTrue(depth.contains("val sides = sides8038(mint, parsedSide(acctA), parsedSide(acctB)) ?: cross9105?.let { it.second * rate9105 to it.third }"))
        // superseded by V5.0.9130 — the chain launch feed's pool joins the proven pair; was "(listOfNotNull(provenPairPool9105(ts.mint)) + ..."
        assertTrue(depth.contains("(listOfNotNull(provenPairPool9105(ts.mint), chainLaunchPool9130(ts.mint)) + listOf(ts.lastPricePoolAddr"))
        val pools = src("network/PumpSwapPools8750.kt")
        assertTrue(pools.contains("PumpSwapTape8307.noteCanonical9105(base, pool, quote)"))
        val tape = src("network/PumpSwapTape8307.kt")
        assertTrue(tape.contains("val stable9105 = if (addresses.isEmpty() && candidates.isNotEmpty()) independentStablePools9105(quote, excludedPool, candidates) else emptyList()"))
        assertTrue(src("network/ChainLaunchFeed8179.kt").contains("QuoteTruth8952.noteQuoteMint9105(tail.quoteMint, mint, rate, dec in 0..18)"))
        val report = src("engine/PipelineHealthCollector.kt")
        assertTrue(report.contains("PumpMints9105.statusLine9105()") && report.contains("QuoteTruth8952.pairedLine9105()") && report.contains("OnChainDepth8038.line9105()"))
    }
}
