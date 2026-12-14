package com.lifecyclebot.engine

import com.lifecyclebot.network.ChainLaunchFeed8179
import com.lifecyclebot.network.PoolVirtualQuote8952
import com.lifecyclebot.network.PumpFunWS
import com.lifecyclebot.network.QuoteTruth8952
import com.lifecyclebot.engine.truth.OnChainDepth8038
import io.github.novacrypto.base58.Base58
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * V5.0.8952 — a pump.fun curve is read in its own quote (SOL, USDC or a pump.fun coin), a PumpSwap pool on its effective
 * quote reserves, the curve's own price writes the cap, and pump.fun's paid per-trade stream carries only deserving coins.
 */
class Aate8952QuoteTruthTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private val mint = "7veuDdmUVkmaKBPHkRk3pBK2ro8WtgEzEgdt4LJupump"
    private val user = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
    private val pumpQuote = "Bz9kQ5Wq4BdFy9x2dhtJcSmDqHppGv8nR2iT6qkWpump"

    private fun u64(o: ByteArrayOutputStream, v: Long) { for (i in 0 until 8) o.write(((v ushr (8 * i)) and 0xFF).toInt()) }
    private fun u32(o: ByteArrayOutputStream, v: Int) { for (i in 0 until 4) o.write((v ushr (8 * i)) and 0xFF) }

    /** A TradeEvent: the fixed head, then (when [quote] is given) the 2026 tail up to holder_reward. */
    private fun event(sol: Long, tokens: Long, vSol: Long, vTok: Long, realSol: Long, quote: String?, quoteAmt: Long = 0L,
                      vQuote: Long = 0L, rQuote: Long = 0L, holders: Int = 0, ixName: String = "buy"): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf(189.toByte(), 219.toByte(), 127, 211.toByte(), 78, 230.toByte(), 97, 238.toByte()))
        o.write(Base58.base58Decode(mint)); u64(o, sol); u64(o, tokens); o.write(1); o.write(Base58.base58Decode(user))
        u64(o, 1_795_000_000L); u64(o, vSol); u64(o, vTok); u64(o, realSol); u64(o, 700_000_000_000_000L)
        if (quote == null) return o.toByteArray()
        o.write(ByteArray(32)); u64(o, 95); u64(o, 0); o.write(ByteArray(32)); u64(o, 30); u64(o, 0)   // fee_recipient … creator_fee
        o.write(0); u64(o, 0); u64(o, 0); u64(o, 0); u64(o, 0)                                            // track_volume … last_update_ts
        u32(o, ixName.length); o.write(ixName.toByteArray())
        o.write(0); u64(o, 0); u64(o, 0); u64(o, 0); u64(o, 0)                                            // mayhem, cashback, buyback
        u32(o, holders); repeat(holders) { o.write(ByteArray(32)); o.write(0x10); o.write(0x27) }          // {address, share_bps u16}
        o.write(Base58.base58Decode(quote)); u64(o, quoteAmt); u64(o, vQuote); u64(o, rQuote); u64(o, 0); u64(o, 0)
        return o.toByteArray()
    }

    @Test fun aSolCurveReadsAsBefore() {
        QuoteTruth8952.resetForTest8952()
        val legacy = ChainLaunchFeed8179.decodeTradeEvent8952(event(1_500_000_000L, 52_000_000_000_000L, 41_500_000_000L, 775_000_000_000_000L, 11_500_000_000L, null)) { Double.NaN }!!
        assertEquals(QuoteTruth8952.SOL, legacy.quote8952); assertEquals(1.5, legacy.sol, 1e-9); assertEquals(41.5, legacy.virtualSol, 1e-9)
        assertNull(QuoteTruth8952.tail8952(event(1L, 1L, 1L, 1L, 1L, null)))
        val wsol = ChainLaunchFeed8179.decodeTradeEvent8952(event(1_500_000_000L, 52_000_000_000_000L, 41_500_000_000L, 775_000_000_000_000L,
            11_500_000_000L, ChainLaunchFeed8179.WSOL_8179, 1_500_000_000L, 41_500_000_000L, 11_500_000_000L)) { Double.NaN }!!
        assertEquals(QuoteTruth8952.SOL, wsol.quote8952); assertEquals(1.5, wsol.sol, 1e-9)
        assertEquals(ChainLaunchFeed8179.WSOL_8179, wsol.quoteMint8952)
        assertFalse(QuoteTruth8952.nonSol8952(mint))
    }

    @Test fun aUsdcCurveIsConvertedToSolNeverReadAsLamports() {
        QuoteTruth8952.resetForTest8952()
        // 1.4 USDC for tokens on a curve holding 4,200 USDC virtual / 140 real, SOL at $140
        val b = event(1_400_000L, 52_000_000_000_000L, 4_200_000_000L, 775_000_000_000_000L, 140_000_000L,
            ChainLaunchFeed8179.USDC_8179, 1_400_000L, 4_200_000_000L, 140_000_000L)
        val ev = ChainLaunchFeed8179.decodeTradeEvent8952(b) { 1.0 / 140.0 }!!
        assertEquals(QuoteTruth8952.USDC, ev.quote8952)
        assertEquals(0.01, ev.sol, 1e-12); assertEquals(30.0, ev.virtualSol, 1e-9); assertEquals(1.0, ev.realSol, 1e-9)
        assertTrue("its 30-SOL curve math is refused from now on", QuoteTruth8952.nonSol8952(mint))
        assertNull("an unpriced quote is dropped, never read as SOL", ChainLaunchFeed8179.decodeTradeEvent8952(b) { Double.NaN })
        assertTrue(QuoteTruth8952.statusLine8952().contains("USDC:priced=1"))
        assertTrue(QuoteTruth8952.statusLine8952().contains("USDC:unpriced=1"))
    }

    @Test fun aPumpCoinQuoteAndSharedFeesParse() {
        QuoteTruth8952.resetForTest8952()
        val b = event(0L, 52_000_000_000_000L, 0L, 775_000_000_000_000L, 0L, pumpQuote, 2_000_000_000L, 60_000_000_000L, 0L, holders = 2, ixName = "buy_v3")
        val t = QuoteTruth8952.tail8952(b)!!
        assertEquals(pumpQuote, t.quoteMint); assertEquals(2e9, t.quoteAmount, 0.0); assertEquals(6e10, t.virtualQuote, 0.0)
        val ev = ChainLaunchFeed8179.decodeTradeEvent8952(b) { q -> if (q == pumpQuote) 1e-5 else Double.NaN }!!
        assertEquals(QuoteTruth8952.PUMP, ev.quote8952); assertEquals(0.02, ev.sol, 1e-12); assertEquals(0.6, ev.virtualSol, 1e-12)
        assertEquals(QuoteTruth8952.SOL, QuoteTruth8952.kind8952("11111111111111111111111111111111"))
        assertEquals(QuoteTruth8952.SOL, QuoteTruth8952.kind8952(""))
        assertEquals(QuoteTruth8952.OTHER, QuoteTruth8952.kind8952(user))
        assertEquals(-1, QuoteTruth8952.decimals8952(QuoteTruth8952.OTHER))
        val other = ChainLaunchFeed8179.decodeTradeEvent8952(event(1_000_000_000L, 1_000_000L, 31_000_000_000L, 775_000_000_000_000L, 0L, user, 1L, 1L, 0L)) { 1.0 }
        assertNull("a named SPL quote with unknown units cannot become a SOL trade", other)
        assertTrue(QuoteTruth8952.statusLine8952().contains("OTHER:unpriced=1"))
    }

    @Test fun groktimusSpcxCurveWaitsForItsOwnQuoteAndRecoversOnAFreshPrint() {
        val spcx = "SPCXxcqXj6e5dJDVNovHN8744zkbhM2bYudU45BimGb"
        val authority = com.lifecyclebot.engine.truth.MintSupply8418
        // Confirmed v1 trade, slot 475449091, signature
        // 3NoCQvgVfYwifsLJ82iDkcwSRA6n3KZnWbg7Py3edbZ7HwHrsJqMaubwc2g58EpKNUxt3MWQfu83FgvUu24Kk9c2
        val raw = java.util.Base64.getDecoder().decode(
            "vdt/007mYe6g6ajNhXcJlVQfk+KzsQnekTSzpUheLckN1tHb+nawrwAAAAAAAAAAZBsAHi8AAAAAIF8M3PIjiHYnzKjx2uzf" +
            "8KpnYgSgW4X1P4kwUC8lUvJXZgxrAAAAAAAAAAAAAAAAhJ7tqHVdAQAAAAAAAAAAAIQG21zkXgAAAAAAAAAAAAAAAAAAAAAA" +
            "AAAAAAAAAAAAAAAAAAAAAABfAAAAAAAAAFoBAAAAAAAAqaG0DuYCxrmsRd853tg9BO3K2D5MRM1BJpXtv7YMyC4eAAAAAAAA" +
            "AG4AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAAAAHNlbGwAAAAAAAAAAAAAAAAAAAAAAIgTAAAA" +
            "AAAArQAAAAAAAAAAAAAABoCe3L90JaszWF3JHL7s4XoW/hSwqj214uF5VCHvhYAujgAAAAAAANr4HQQAAAAACY+kAgAAAAAe" +
            "AAAAAAAAAG4AAAAAAAAA468SAAAAAAAAAAAAAAAAAAAAAAAAAAAA")
        try {
            authority.resetForTest8418()
            assertNull(ChainLaunchFeed8179.decodeTradeEvent8952(raw) { 1.5 })
            authority.accept8418(com.lifecyclebot.engine.truth.MintSupply8418.Supply8418(spcx,
                java.math.BigInteger.TEN.pow(14), 6, 100L, 2000L,
                com.lifecyclebot.engine.truth.MintSupply8418.Source8418.MINT_ACCOUNT), false)
            assertNull(ChainLaunchFeed8179.decodeTradeEvent8952(raw) { Double.NaN })
            val trade = ChainLaunchFeed8179.decodeTradeEvent8952(raw) { if (it == spcx) 1.5 else Double.NaN }!!
            assertEquals(spcx, trade.quoteMint8952)
            assertEquals("Bq8t7KDUF6iABDCywSLRWV9JU69TjT79qb5PLqe5pump", trade.mint)
            assertFalse(trade.isBuy)
            assertEquals(202366.786404, trade.tokens, 1e-9)
            // Recorded amounts, with a fixed test FX of 1.5 SOL per SPCX.
            assertEquals(0.036398 * 1.5, trade.sol, 1e-12)
            assertEquals(69.073114 * 1.5, trade.virtualSol, 1e-12)
            assertEquals(44.338953 * 1.5, trade.realSol, 1e-12)
        } finally { authority.resetForTest8418(); QuoteTruth8952.resetForTest8952() }
    }

    @Test fun theCreateEventNamesTheQuoteAtBirth() {
        fun borsh(x: String): ByteArray { val b = x.toByteArray(); val o = ByteArrayOutputStream(); u32(o, b.size); o.write(b); return o.toByteArray() }
        val head = byteArrayOf(27, 114, 169.toByte(), 77, 222.toByte(), 235.toByte(), 99, 118) + borsh("Moon") + borsh("M") + borsh("u") +
            Base58.base58Decode(mint) + ByteArray(32) + Base58.base58Decode(user)
        val full = head + ByteArray(32) + ByteArray(40) + ByteArray(32) + byteArrayOf(0, 0) + Base58.base58Decode(ChainLaunchFeed8179.USDC_8179) + ByteArray(17)
        assertEquals(ChainLaunchFeed8179.USDC_8179, ChainLaunchFeed8179.decodeCreateEvent8840(full)!!.quoteMint8952)
        assertEquals("an older create names none", "", ChainLaunchFeed8179.decodeCreateEvent8840(head + ByteArray(40))!!.quoteMint8952)
    }

    @Test fun theConsumersHonourTheQuote() {
        val cr = src("engine/truth/CurveReserves7951.kt")
        // superseded by V5.0.9106 — a caller that converted the paired reserves to SOL may write them; an unconverted read is still refused
        assertTrue(cr.contains("if (!converted9106 && com.lifecyclebot.network.QuoteTruth8952.nonSol8952(m)) { com.lifecyclebot.network.QuoteTruth8952.noteCurveRefused8952(); return null }"))
        val tape = src("network/HeliusCurveTape8354.kt")
        assertTrue(tape.contains("val vSolIn8952 = if (ev.quote8952 == QuoteTruth8952.SOL) ev.virtualSol"))
        assertTrue(tape.contains("bad8952(\"EXEC_VS_RESERVES_\" + ev.quote8952)"))
        assertTrue(tape.contains("QuoteTruth8952.noteNonSol8952(ev.mint, k, Double.NaN, nowMs)"))
        assertTrue(src("network/PumpFunWS.kt").contains("if (QuoteTruth8952.nonSol8952(mint)) { nonPumpCurveFrame8657(\"NON_SOL_QUOTE_8952\"); return }"))
    }

    @Test fun aPumpSwapPoolPricesOnItsEffectiveQuote() {
        assertEquals(12.0, PoolVirtualQuote8952.effective8952(10.0, 2e9)!!, 1e-12)
        assertEquals(8.0, PoolVirtualQuote8952.effective8952(10.0, -2e9)!!, 1e-12)
        assertNull(PoolVirtualQuote8952.effective8952(1.0, -2e9))
        PoolVirtualQuote8952.resetForTest8952()
        val pool = "Ezf1SaxtMiGpXfZ6QXtFZqpREcngTJLGvxmyAoT2uDBh"
        assertEquals("no event yet: the vault ratio as before", 5.0, PoolVirtualQuote8952.effectiveSol8952(pool, 5.0)!!, 0.0)
        PoolVirtualQuote8952.note8952(pool, 3e9)
        assertEquals(8.0, PoolVirtualQuote8952.effectiveSol8952(pool, 5.0)!!, 1e-12)
        val d = src("engine/truth/OnChainDepth8038.kt")
        // The immutable observation now owns this read's virtual reserves; the economic quote is unchanged.
        assertTrue(d.contains("quoteForRead9527(p, sameResponseVirtual9527, observedAt)"))
        assertTrue(d.contains("effectiveRead9527(sides.first, it, 9)"))
        assertTrue(d.contains("effectiveRead9527(cross9105.second, virtualRead9527, dec)"))
        fun vault(m: String, units: String, decimals: Int) = JSONObject().put("data", JSONObject()
            .put("parsed", JSONObject().put("info", JSONObject().put("mint", m)
                .put("tokenAmount", JSONObject().put("uiAmountString", units).put("decimals", decimals)))))
        fun account(raw: Long): JSONObject {
            val bytes = ByteArray(301)
            intArrayOf(241, 154, 109, 4, 17, 177, 109, 188).forEachIndexed { i, n -> bytes[i] = n.toByte() }
            val encoded = java.math.BigInteger.valueOf(raw).toByteArray()
            for (i in 0 until 16) bytes[245 + i] =
                if (i < encoded.size) encoded[encoded.size - 1 - i] else if (raw < 0L) (-1).toByte() else 0
            return JSONObject().put("data", JSONArray().put(java.util.Base64.getEncoder().encodeToString(bytes)).put("base64"))
        }
        for ((i, case) in listOf(3_000_000_000L to 8.0, 0L to 5.0, -2_000_000_000L to 3.0,
            -6_000_000_000L to null).withIndex()) {
            val coin = "${i + 1}" + mint.drop(1)
            val ownPool = pool.dropLast(1) + "${i + 1}"
            // A newer swap cannot replace the virtual value decoded beside these older vaults.
            PoolVirtualQuote8952.note8952(ownPool, 20e9, 2_000L)
            val result = OnChainDepth8038.accept8418(coin, ownPool, OnChainDepth8038.PUMP_AMM,
                vault(coin, "2", 6), vault(OnChainDepth8038.WSOL, "5", 9), account(case.first), 1_000L)
            val read = OnChainDepth8038.freshRead8198(coin, 5_000L, 2_001L)
            if (case.second == null) {
                assertEquals(OnChainDepth8038.Accept8418.NOT_COIN_SOL, result)
                assertNull(read)
            } else {
                assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT, result)
                assertEquals(case.second!!, read!!.quoteSol, 1e-12)
                assertEquals(2.0, read.baseTokens, 0.0)
                assertEquals(case.second!! / 2.0, read.quoteSol / read.baseTokens, 1e-12)
                assertEquals(1_000L, read.atMs)
            }
            assertEquals(25.0, PoolVirtualQuote8952.effectiveSol8952(ownPool, 5.0)!!, 1e-12)
        }
        val pairedCoin = "5" + mint.drop(1)
        val pairedPool = pool.dropLast(1) + "5"
        val priorRate = OnChainDepth8038.rateFor9105
        try {
            OnChainDepth8038.rateFor9105 = { _, _, _ -> 0.5 }
            PoolVirtualQuote8952.note8952(pairedPool, 3e6, 2_000L) // Three units of the six-decimal paired quote.
            fun accept(at: Long) = OnChainDepth8038.accept8418(pairedCoin, pairedPool, OnChainDepth8038.PUMP_AMM,
                vault(pairedCoin, "2", 6), vault(pumpQuote, "5", 6), null, at)
            assertEquals(OnChainDepth8038.Accept8418.OBSERVATION_UNSYNCED_9527, accept(1_000L))
            assertNull(OnChainDepth8038.freshRead8198(pairedCoin, 5_000L, 2_001L))
            assertEquals(OnChainDepth8038.Accept8418.CONSTANT_PRODUCT, accept(2_001L))
            val paired = OnChainDepth8038.freshRead8198(pairedCoin, 5_000L, 2_002L)!!
            assertEquals(4.0, paired.quoteSol, 1e-12) // (Five vault + three virtual) quote units at 0.5 SOL each.
            assertEquals(2.0, paired.quoteSol / paired.baseTokens, 1e-12)
            assertEquals(2_001L, paired.atMs)
        } finally { OnChainDepth8038.rateFor9105 = priorRate }
        assertTrue(src("network/HeliusWebSocket.kt").contains("virtualQuoteReserves8870(b, buy)?.let { PoolVirtualQuote8952.note8952(pool, it.toDouble()) }"))
    }

    @Test fun theCurveWritesItsOwnCap() {
        val cr = src("engine/truth/CurveReserves7951.kt")
        assertTrue(cr.contains("if (accountObserved) try { capFromCurve8952(m, vSol, vTok, atMs) } catch (_: Throwable) {}"))
        assertTrue(src("engine/truth/CapTruth8951.kt").contains("if (b != \"agree<1.1x\") try { OnChainDepth8038.needCurve8039(mint, nowMs) }"))
    }

    @Test fun onlyDeservingCoinsTakeThePaidStream() {
        val now = 10_000_000L
        assertTrue(PumpFunWS.deservingLive8952(now - 60_000L, now, held = false))
        assertFalse(PumpFunWS.deservingLive8952(now - 16 * 60_000L, now, held = false))
        assertTrue("a held coin never lapses", PumpFunWS.deservingLive8952(now - 16 * 60_000L, now, held = true))
        val set = mapOf("a" to now - 20 * 60_000L, "b" to now - 5_000L, "c" to now - 9_000L, "h" to now - 99_000L)
        assertEquals(listOf("a"), PumpFunWS.deserveEvictions8952(set, "n", now, 4) { it == "h" })
        assertEquals("over the cap the eldest non-held leaves, never the held",
            listOf("a", "c"), PumpFunWS.deserveEvictions8952(set, "n", now, 3) { it == "h" })
        val ws = src("network/PumpFunWS.kt")
        assertTrue(ws.contains("for (m in wanted) try { deserve8952(m, \"HELD\") } catch (_: Throwable) {}"))
        assertTrue(ws.contains("if (try { com.lifecyclebot.engine.RuntimeModeAuthority.isPaper() } catch (_: Throwable) { true }) { deservePaper8952.incrementAndGet(); return false }"))
        assertTrue(ws.contains("if (!held && !launchSubAllowed8192(framesToday8192.get())) { deserveSkippedBudget8952.incrementAndGet(); return false }"))
        assertTrue(src("engine/truth/LaunchSniper8748.kt").contains("PumpFunWS.deserve8952(f.mint, \"LAUNCH_RULE\")"))
        assertTrue(src("engine/truth/EvidenceWait8948.kt").contains("PumpFunWS.deserve8952(mint, \"PROVEN_WAIT\", nowMs)"))
        assertTrue(src("engine/RunTape8293.kt").contains("PumpFunWS.deserve8952(mint, \"RUN_FORMING\", nowMs)"))
        assertTrue(src("engine/RunnerPlay8018.kt").contains("PumpFunWS.deserve8952(mint, \"RUN_FOLLOWED\", nowMs)"))
    }
}
