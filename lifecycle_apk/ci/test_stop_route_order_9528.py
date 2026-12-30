#!/usr/bin/env python3
"""Compile the actual pre-ladder route, policy, send/adoption and serial-fallback methods.

Provider I/O, wallet transport, journal logging, ancillary profit classifiers and token/config DTOs are adapted.
The wallet adapter enforces a controlled unresolved-signature fence; it does not
establish the real ledger's correctness or chain timing. The production route
policy, race selection, typed result and Executor method bodies are unchanged.
No network, signing keys, real orders or profitable-outcome claim. --ref applies
the same tests to a frozen Git tree; --expect-regression requires four exact
policy/order failures and every preservation control to pass.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import subprocess
import tempfile

APK = Path(__file__).resolve().parent.parent
REPO = APK.parent
BASE = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/"
METHODS = ["raceOrResend8308", "trySellRace8083", "jupiterFirstFor8189",
           "sendRaydiumBuilt8083", "sellSend8085", "adoptSellUnknown8085",
           "raydiumSerialSell8083", "raydiumSerialSendOnce8189"]


def method(source: str, name: str) -> str:
    start = source.index("    private fun " + name + "(")
    brace = source.index("{", start)
    depth = 0
    for i in range(brace, len(source)):
        depth += (source[i] == "{") - (source[i] == "}")
        if depth == 0:
            return source[start:i + 1]
    raise ValueError("Unclosed method " + name)


ENGINE = r'''package com.lifecyclebot.engine
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.network.JupiterApi
import com.lifecyclebot.network.SolanaWallet
import com.lifecyclebot.network.SwapTxResult
import com.lifecyclebot.engine.sell.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
object PipelineHealthCollector { fun labelInc(key: String) {} }
object ForensicLogger { fun lifecycle(key: String, detail: String) {} }
object RuntimeRegressionState { fun bumpLiveSellAboveSlippageCap() {} }
object SellLanding8368 {
    enum class Reason8368 { NOT_SENT, PENDING, LANDED }
    fun classify8368(state: String, detail: String, sent: Boolean): Reason8368 =
        error("Unexercised aggregate route demotion in this witness")
}
object LiveTradeLogStore {
    enum class Phase { TX_CHAIN_CONFIRMED, TX_SUBMIT_OUTCOME_UNKNOWN, SELL_TX_BUILT }
    fun log(key: String, mint: String, symbol: String?, side: String, phase: Phase, text: String,
            sig: String = "", slippageBps: Int = 0, traderTag: String = "") {}
}
object ProfitExitTruth8163 {
    var accepts = true
    fun acceptProceeds8168(ts: TokenState, reason: String, qty: Long, out: Long, cap: Int) = accepts
    fun acceptQuote(ts: TokenState, reason: String, q: JupiterApi.Quote, cap: Int) = accepts
}
object ProcessorAmountPlanner { data class SellPlan(val rawAmount: Long) }
class UnreadFuture9528 : CompletableFuture<com.lifecyclebot.network.RaydiumSellRoute7311.Built?>() {
    var reads = 0
    override fun get(timeout: Long, unit: TimeUnit): com.lifecyclebot.network.RaydiumSellRoute7311.Built? {
        reads++; return null
    }
}
class RouteOwner9528 {
    private val security = object { fun sanitiseForLog(s: String) = s }
    private enum class SellRoutePriority6099 { PUMP_FIRST, JUPITER_FIRST }
    private fun sellRoutePriorityFromBuyRoute6099(ts: TokenState) =
        if (ts.pumpFirst) SellRoutePriority6099.PUMP_FIRST else SellRoutePriority6099.JUPITER_FIRST
    private fun effectiveSenderTipLamports(c: com.lifecyclebot.data.BotConfig, urgent: Boolean) = 1L
    private fun effectiveJitoTipLamports(c: com.lifecyclebot.data.BotConfig, urgent: Boolean) = 1L
    private fun emergencyAttempt7807(ts: TokenState) = 1
    private fun recalcSellPlanForProcessor(ts: TokenState, wallet: SolanaWallet, processor: String,
        requestedUiQty: Double, exitReason: String, sellTradeKey: String, traderTag: String) = ProcessorAmountPlanner.SellPlan(1_000L)
    private fun getQuoteWithSlippageGuard(input: String, output: String, amount: Long, slip: Int,
        isBuy: Boolean, sellTaker: String) = JupiterApi.Quote(500L)
    private fun buildTxWithRetry(q: JupiterApi.Quote, taker: String, dynamicSlippageMaxBps: Int,
        senderTipLamports: Long) = SwapTxResult("JUPITER")
    private fun logSentSell8087(sent: TxResult8087, key: String, ts: TokenState, slip: Int,
        attempt: Int, okText: String, pendingText: String) {}
    fun early(ts: TokenState, race: SellRouteRace8083.Race?, reason: String, jupiterOut: Long?) =
        raceOrResend8308(ts, SolanaWallet(), com.lifecyclebot.data.BotConfig(), race, reason, jupiterOut, true, "lot", 1.0)
    fun jupiter(ts: TokenState) = sellSend8085(SolanaWallet(), ts.mint, SwapTxResult("JUPITER"), false,
        1L, null, com.lifecyclebot.data.BotConfig(), "lot")
    fun serial(ts: TokenState, race: SellRouteRace8083.Race?, reason: String) =
        raydiumSerialSell8083(ts, SolanaWallet(), com.lifecyclebot.data.BotConfig(), race,
            ProcessorAmountPlanner.SellPlan(1_000L), 500, true, "lot", reason)
    fun jupiterFirst(ts: TokenState, reason: String) = jupiterFirstFor8189(ts, reason)
'''

NETWORK = r'''package com.lifecyclebot.network
import com.lifecyclebot.engine.sell.SellRouteEndpoint8144
object JupiterLatency { var isSlow = false; fun slow() = isSlow }
object JupiterApi {
    const val SOL_MINT = "SOL"
    data class Quote(val outAmount: Long, val isUltra: Boolean = false)
}
data class SwapTxResult(val txBase64: String, val requestId: String? = null,
    val isRfqRoute: Boolean = false, val senderCompatible: Boolean = true)
object HeliusSenderEnvelope7250 {
    data class Env(val txBase64: String)
    fun build(tx: String, wallet: String, tip: Long) = Env(tx)
}
object PumpLocalProof9117 { const val ROUTE_9206 = "PUMP_LOCAL"; fun enabled9117() = false }
object PumpCurveKeys7269 { fun isPumpMint8658(mint: String) = false }
object SignedTxLedger8085 {
    enum class State { BUILT, SIGNED, SUBMIT_ATTEMPTED, ACCEPTED, OUTCOME_UNKNOWN,
        CONFIRMED, FAILED_ON_CHAIN, EXPIRED_PROVEN, SUBMIT_REJECTED }
    data class PartialCall(val mint: String, val positionId: String, val opened: Long, val call: Long,
        val symbol: String, val reason: String)
    data class Intent(val mint: String, val side: String, val rawQty: Long = 0L,
        val positionId: String = "", val intentId: String = "", val route: String = "") {
        var partialCall: PartialCall? = null
    }
    data class Row(val signature: String, val mint: String, val side: String, val route: String,
        var state: State, val createdAtMs: Long = System.currentTimeMillis(), var updatedAtMs: Long = createdAtMs) {
        val unresolved get() = state in setOf(State.SIGNED, State.SUBMIT_ATTEMPTED, State.ACCEPTED, State.OUTCOME_UNKNOWN)
        val detail = ""
        val submittedAtMs8087 = createdAtMs
    }
    val rows = linkedMapOf<String, Row>()
    var intent = Intent("", "")
    fun intend(value: Intent) { intent = value }
    fun get(signature: String) = rows[signature]
    fun allRows8144() = rows.values.toList()
    fun unresolvedFor(mint: String, side: String) = rows.values.firstOrNull {
        it.mint == mint && it.side == side && it.state in setOf(State.SIGNED,
            State.SUBMIT_ATTEMPTED, State.ACCEPTED, State.OUTCOME_UNKNOWN)
    }
    fun reset() { rows.clear(); intent = Intent("", "") }
}
object Transport9528 {
    enum class Outcome { CONFIRMED, UNKNOWN, EXPIRED, REJECTED_BEFORE_SEND }
    val signed = arrayListOf<String>()
    var ray = Outcome.CONFIRMED
    var jupiter = Outcome.CONFIRMED
    fun submit(): String {
        val i = SignedTxLedger8085.intent
        SignedTxLedger8085.unresolvedFor(i.mint, i.side)?.let {
            throw SolanaWallet.DuplicateOrderPrevented8085(it.signature)
        }
        val mode = if (i.route == "RAYDIUM") ray else jupiter
        if (mode == Outcome.REJECTED_BEFORE_SEND) throw SolanaWallet.SubmitRejected8085()
        val signature = i.route + "_" + signed.size
        signed.add(i.route)
        val state = when (mode) {
            Outcome.CONFIRMED -> SignedTxLedger8085.State.CONFIRMED
            Outcome.UNKNOWN -> SignedTxLedger8085.State.OUTCOME_UNKNOWN
            Outcome.EXPIRED -> SignedTxLedger8085.State.EXPIRED_PROVEN
            else -> error("unexpected")
        }
        SignedTxLedger8085.rows[signature] = SignedTxLedger8085.Row(signature, i.mint, i.side, i.route, state)
        if (mode == Outcome.UNKNOWN) throw SolanaWallet.SentButUnconfirmed7733(signature)
        if (mode == Outcome.EXPIRED) throw SolanaWallet.TxExpiredProven8085()
        return signature
    }
    fun reset() { signed.clear(); ray = Outcome.CONFIRMED; jupiter = Outcome.CONFIRMED; SignedTxLedger8085.reset() }
}
class SolanaWallet {
    val publicKeyB58 = "WALLET_ADAPTER_NO_KEYS"
    class SentButUnconfirmed7733(val signature: String) : RuntimeException()
    class DuplicateOrderPrevented8085(val existingSignature: String) : RuntimeException()
    class SubmitRejected8085 : RuntimeException()
    class OnChainFailed8085 : RuntimeException()
    class TxExpiredProven8085 : RuntimeException()
    fun signAndSend(tx: String, useJito: Boolean, jitoTipLamports: Long, senderCompatible: Boolean,
        awaitFinality: Boolean): String = Transport9528.submit()
    fun signSendAndConfirm(tx: String, useJito: Boolean, tip: Long, request: String?, key: String,
        rfq: Boolean, sender: Boolean): String = Transport9528.submit()
}
class SellSourceUnavailable : java.io.IOException()
object RaydiumSellRoute7311 {
    var failure: Exception? = null
    data class Built(val transactions: List<String>, val outLamports: Long, val quoteAtMs: Long)
    var builds = 0
    fun buildSell(w: SolanaWallet, mint: String, raw: Long, slip: Int): Built {
        builds++; failure?.let { throw it }; return Built(listOf("RAYDIUM"), 1_000L, System.currentTimeMillis())
    }
}
'''

SELL = r'''package com.lifecyclebot.engine.sell
object SellRouteVenueProbe8144 {
    var venue = SellRouteEndpoint8144.Venue8144.RAYDIUM
    fun cached8144(mint: String, at: Long) = venue
}
object SellRouteSpine8144 {
    data class Timer(val triggerAtMs: Long, val broadcastAtMs: Long, val emergency: Boolean)
    fun timer8144(mint: String): Timer? = null
}
object StopSlip8327 {
    fun noteConfirmedRoute8327(mint: String, route: String) {}
    fun statusLine8327() = "adapted"
}
object MemeVenueRouter { var invalid = false; fun isPumpRouteInvalid(mint: String) = invalid }
object ExitHotPath7809 { val normalExitDispatcher = kotlinx.coroutines.Dispatchers.Default }
'''

TESTS = r'''package com.lifecyclebot.engine
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.network.*
import com.lifecyclebot.engine.sell.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CompletableFuture

class StopRouteWitness9528Test {
    private val ts = TokenState("9528_ROUTE_FIXTURE")
    private val owner = RouteOwner9528()
    private val hard = "RAPID_CATASTROPHE_STOP"
    private fun race(out: Long = 1_000L) = SellRouteRace8083.Race(CompletableFuture.completedFuture(
        RaydiumSellRoute7311.Built(listOf("RAYDIUM"), out, System.currentTimeMillis())),
        System.currentTimeMillis(), 1_000L, 500)
    private fun blockedJupiter() = SellRouteEndpoint8144.record8144(ts.mint,
        SellRouteEndpoint8144.Route8144.JUPITER, SellRouteEndpoint8144.Failure8144.HARD_UNSUPPORTED_MINT,
        System.currentTimeMillis())
    @Before fun reset() {
        Transport9528.reset(); JupiterLatency.isSlow = false; MemeVenueRouter.invalid = false
        SellRouteEndpoint8144.resetForTest8144(); StopRoute8189.resetForTest8189()
        EmergencySellRoute8308.resetForTest8308(); ProfitExitTruth8163.accepts = true
        SellRouteVenueProbe8144.venue = SellRouteEndpoint8144.Venue8144.RAYDIUM
        RaydiumSellRoute7311.builds = 0
        RaydiumSellRoute7311.failure = null
    }
    @Test fun catastropheHonoursTheAlreadySelectedJupiterRoute() {
        val r = race(10L)
        assertTrue(owner.jupiterFirst(ts, hard))
        assertNull(owner.early(ts, r, hard, 500L))
        assertFalse(r.sent); assertTrue(Transport9528.signed.isEmpty())
        assertEquals("JUPITER_0", owner.jupiter(ts).signature)
        assertEquals(listOf("JUPITER"), Transport9528.signed)
    }
    @Test fun higherRayQuoteCannotOverrideAHardStopRoute() {
        val r = race(1_000L)
        assertTrue(owner.jupiterFirst(ts, "HARD_STOP"))
        assertNull(owner.early(ts, r, "HARD_STOP", 500L))
        assertFalse(r.sent); assertTrue(Transport9528.signed.isEmpty())
    }
    @Test fun profitProtectionHonoursTheSameExistingRoutePolicy() {
        assertTrue(owner.jupiterFirst(ts, "TRAILING_STOP"))
        assertNull(owner.early(ts, race(), "TRAILING_STOP", 500L))
        assertTrue(Transport9528.signed.isEmpty())
    }
    @Test fun selectedJupiterDoesNotWaitForAnUnsignedPrebuild() {
        val future = UnreadFuture9528()
        val r = SellRouteRace8083.Race(future, System.currentTimeMillis(), 1_000L, 500)
        assertNull(owner.early(ts, r, hard, 500L))
        assertEquals(0, future.reads)
    }
    @Test fun absentQuoteKeepsTheReadyDirectRoute() {
        val r = race()
        assertEquals("RAYDIUM_0", owner.early(ts, r, hard, null))
        assertTrue(r.sent); assertEquals(listOf("RAYDIUM"), Transport9528.signed)
    }
    @Test fun blockedAggregatorKeepsTheDirectRouteEvenIfAnOldQuoteExists() {
        blockedJupiter()
        assertFalse(owner.jupiterFirst(ts, hard))
        assertEquals("RAYDIUM_0", owner.early(ts, race(), hard, 500L))
    }
    @Test fun slowAggregatorStillYieldsToAnEligiblePumpVenue() {
        JupiterLatency.isSlow = true
        val pump = ts.copy(pumpFirst = true)
        assertFalse(owner.jupiterFirst(pump, hard))
        assertEquals("RAYDIUM_0", owner.early(pump, race(), hard, 500L))
    }
    @Test fun nonProtectiveManualRouteSelectionIsUnchanged() {
        assertFalse(owner.jupiterFirst(ts, "MANUAL"))
        assertEquals("RAYDIUM_0", owner.early(ts, race(), "MANUAL", 500L))
    }
    @Test fun pendingRaceIdentityIsReturnedAndDoesNotBecomeASecondSend() {
        blockedJupiter(); Transport9528.ray = Transport9528.Outcome.UNKNOWN
        val r = race()
        val signature = owner.early(ts, r, hard, 500L)
        assertEquals("RAYDIUM_0", signature)
        assertEquals(SellRouteRace8083.TxOutcome8085.OUTCOME_UNKNOWN, r.outcome8085)
        assertEquals(signature, owner.jupiter(ts).signature)
        assertEquals(listOf("RAYDIUM"), Transport9528.signed)
    }
    @Test fun preExistingUnresolvedSignatureIsAdoptedByTheJupiterSender() {
        SignedTxLedger8085.rows["EXISTING_RAY"] = SignedTxLedger8085.Row("EXISTING_RAY", ts.mint,
            "SELL", "RAYDIUM", SignedTxLedger8085.State.OUTCOME_UNKNOWN)
        assertNull(owner.early(ts, null, hard, 500L))
        val adopted = owner.jupiter(ts)
        assertEquals("EXISTING_RAY", adopted.signature); assertFalse(adopted.confirmed)
        assertTrue(Transport9528.signed.isEmpty())
    }
    @Test fun jupiterUnknownRetainsItsIdentityAndCannotFreeTheQuantity() {
        Transport9528.jupiter = Transport9528.Outcome.UNKNOWN
        val result = owner.jupiter(ts)
        assertEquals("JUPITER_0", result.signature); assertTrue(result.pendingFinality)
        assertEquals(result.signature, owner.serial(ts, race(), hard)!!.signature)
        assertEquals(listOf("JUPITER"), Transport9528.signed)
    }
    @Test fun quoteAbsentExpiredPumpResendsOnlyAfterTheSignatureIsResolved() {
        SignedTxLedger8085.rows["OLD_PUMP"] = SignedTxLedger8085.Row("OLD_PUMP", ts.mint,
            "SELL", "PUMPPORTAL", SignedTxLedger8085.State.EXPIRED_PROVEN)
        assertEquals("JUPITER_0", owner.early(ts, null, hard, null))
        reset()
        SignedTxLedger8085.rows["OLD_PUMP"] = SignedTxLedger8085.Row("OLD_PUMP", ts.mint,
            "SELL", "PUMPPORTAL", SignedTxLedger8085.State.EXPIRED_PROVEN)
        SignedTxLedger8085.rows["UNRESOLVED"] = SignedTxLedger8085.Row("UNRESOLVED", ts.mint,
            "SELL", "PUMPPORTAL", SignedTxLedger8085.State.ACCEPTED)
        assertNull(owner.early(ts, null, hard, null)); assertTrue(Transport9528.signed.isEmpty())
    }
    @Test fun rejectedJupiterStillHasTheUnsentPrebuildAsASerialFallback() {
        // Exercise the actual post-ladder method directly: quote/build failure signed nothing.
        val r = race()
        Transport9528.jupiter = Transport9528.Outcome.REJECTED_BEFORE_SEND
        try { owner.jupiter(ts); fail("Expected the controlled provider rejection") }
        catch (_: SolanaWallet.SubmitRejected8085) {}
        assertEquals("RAYDIUM_0", owner.serial(ts, r, hard)!!.signature)
        assertEquals(0, RaydiumSellRoute7311.builds); assertEquals(listOf("RAYDIUM"), Transport9528.signed)
    }
    @Test fun profitProceedsRefusalStillPreventsAConvertedSerialSend() {
        ProfitExitTruth8163.accepts = false
        assertNull(owner.serial(ts, race(), "TRAILING_STOP"))
        assertTrue(Transport9528.signed.isEmpty())
    }
    @Test fun provenRayExpiryDoesNotMasqueradeAsAnUnknownAdoptedSignature() {
        blockedJupiter(); Transport9528.ray = Transport9528.Outcome.EXPIRED
        val r = race()
        assertNull(owner.early(ts, r, hard, 500L))
        assertEquals(SellRouteRace8083.TxOutcome8085.EXPIRED_PROVEN, r.outcome8085)
        assertTrue(r.sent); assertNull(SignedTxLedger8085.unresolvedFor(ts.mint, "SELL"))
        assertEquals("JUPITER_1", owner.jupiter(ts).signature)
        assertEquals(listOf("RAYDIUM", "JUPITER"), Transport9528.signed)
    }
    @Test fun sentRaceIsNeverSignedAgainByThePreLadderHelper() {
        blockedJupiter()
        val r = race().also { it.sent = true; it.outcome8085 = SellRouteRace8083.TxOutcome8085.LANDED }
        assertNull(owner.early(ts, r, hard, 500L)); assertTrue(Transport9528.signed.isEmpty())
    }
}
'''


# V5.0.9736 - only where the production method takes the quote-in-hand fact, so --ref still judges older trees unchanged.
OWNER_9736 = r'''    fun jupiterFirstWithQuote(ts: TokenState, reason: String) = jupiterFirstFor8189(ts, reason, true)
'''
TESTS_9736 = r'''    @Test fun aQuoteInHandIsSentThoughTheAggregatorIsSlow() {
        // MANYU (6YnRUC), 25 Dec: quote in hand at +2.7 s, sent through PumpPortal at +3.1 s, expired unlanded at +37 s
        JupiterLatency.isSlow = true
        val pump = ts.copy(pumpFirst = true)
        assertFalse(owner.jupiterFirst(pump, hard))
        assertTrue(owner.jupiterFirstWithQuote(pump, hard))
        assertTrue(owner.jupiterFirstWithQuote(pump, "TRAILING_STOP"))
    }
    @Test fun aQuoteInHandOpensNoBlockedRouteAndNoManualSale() {
        JupiterLatency.isSlow = true
        val pump = ts.copy(pumpFirst = true)
        assertFalse(owner.jupiterFirstWithQuote(pump, "MANUAL"))
        blockedJupiter()
        assertFalse(owner.jupiterFirstWithQuote(pump, hard))
    }
}
'''


SOURCE_PROOF = r'''
    @Test fun transientSourceMissDoesNotDisableTheOnlyUsableVenue() {
        blockedJupiter()
        RaydiumSellRoute7311.failure = SellSourceUnavailable()
        assertNull(owner.serial(ts, null, "PROFIT_LOCK_GREEN_FLOOR"))
        assertTrue(Transport9528.signed.isEmpty())
        assertFalse(StopRoute8189.skipRaydium8189(ts.mint, hard))
        RaydiumSellRoute7311.failure = null
        assertNotNull(owner.serial(ts, null, hard))
        assertEquals(listOf("RAYDIUM"), Transport9528.signed)
    }
    @Test fun actualVenueFailureStillCoolsDown() {
        RaydiumSellRoute7311.failure = IllegalStateException("route failed")
        try { owner.serial(ts, null, hard); fail("missing venue failure") } catch (_: IllegalStateException) {}
        assertTrue(Transport9528.signed.isEmpty())
        assertTrue(StopRoute8189.skipRaydium8189(ts.mint, hard))
    }
}
'''


def run(args, out: Path) -> None:
    source_hashes = {}
    def read(name: str) -> str:
        path = BASE + name
        body = subprocess.check_output(["git", "show", args.ref + ":" + path], cwd=REPO, text=True) if args.ref else (REPO / path).read_text()
        source_hashes[path] = hashlib.sha256(body.encode()).hexdigest()
        return body
    paths = []
    def write(name: str, body: str):
        p = out / name
        p.write_text(body)
        paths.append(p)
    source = read("engine/Executor.kt")
    functions = {name: method(source, name) for name in METHODS}
    drain = source[source.index("    private fun drainExit8083("):].split("\n\n    /**", 1)[0]
    functions["drainExit8083"] = drain
    told9736 = "quoteInHand9736" in functions["jupiterFirstFor8189"]
    engine = ENGINE
    has_rotation = "fun mayReplaceQuote9885(" in read("engine/sell/SellRouteRace8083.kt")
    if has_rotation:
        # Use the actual profit/protection classification for the two reasons below.
        # No auxiliary lock, arbiter override or recovered lot in these fixtures.
        profit = read("engine/ProfitExitTruth8163.kt")
        classifier = profit[profit.index("    fun profitTaking("):profit.index("    fun sliceCost(")]
        engine = engine.replace("object ProfitExitTruth8163 {", """
object ExitTruthArbiter8144 { fun protective8144(reason: String) = false }
object ProfitLock8363 { fun profitLock8363(reason: String) = false }
object RecoveredHoldGuard { fun isProfitTakingExit7931(reason: String) = false }
object ProfitExitTruth8163 {
""" + classifier)
    write("Owner.kt", engine + (OWNER_9736 if told9736 else "") + "\n".join(functions.values()) + "\n}\n")
    write("Network.kt", NETWORK)
    write("SellAdapters.kt", SELL)
    write("Data.kt", '''package com.lifecyclebot.data
data class TokenState(val mint: String, val symbol: String = "Fixture", val pumpFirst: Boolean = false)
data class BotConfig(val jitoEnabled: Boolean = false, val jupiterApiKey: String = "")
''')
    write("Truth.kt", '''package com.lifecyclebot.engine.truth
object RuntimeBasisSync8308 { fun statusLine8308() = "adapted" }
''')
    for name in ["StopRoute8189", "EmergencySellRoute8308", "ProtectiveExitClass7807", "SellRouteRace8083",
                 "SellRouteEndpoint8144", "SellSafetyPolicy", "SellReasonClassifier", "TxResult8087"]:
        write(name + ".kt", read("engine/sell/" + name + ".kt"))
    intent = read("engine/sell/SellIntent.kt")
    reason = "enum class ExitReason {" + intent.split("enum class ExitReason {", 1)[1].split("\n}", 1)[0] + "\n}"
    write("ExitReason.kt", "package com.lifecyclebot.engine.sell\n" + reason)
    witness = (TESTS.rstrip()[:-1] + TESTS_9736).rstrip()[:-1] + SOURCE_PROOF if told9736 else TESTS
    if has_rotation:
        witness = witness.rstrip()[:-1] + """
    @Test fun quoteRotationHonoursProceedsQuantityAndUnresolvedSignature() {
        val r = race()
        assertFalse(r.mayReplaceQuote9885(1000L, ts.mint, "RUNNER_BANK_TAKE_PROFIT"))
        assertFalse(r.mayReplaceQuote9885(999L, ts.mint, hard))
        assertTrue(r.mayReplaceQuote9885(1000L, ts.mint, hard))
        r.outcome8085 = SellRouteRace8083.TxOutcome8085.OUTCOME_UNKNOWN
        assertFalse(r.mayReplaceQuote9885(1000L, ts.mint, hard))
        assertTrue(Transport9528.signed.isEmpty())
    }
}
"""
    write("WitnessTest.kt", witness)
    # Verify the actual live caller still adopts an existing route before this helper,
    # skips its Jupiter ladder when a signature exists, and preserves post-Jupiter Raydium.
    early = source.index("if (sig == null) sig = raceOrResend8308(ts, wallet, c, race8083,")
    adoption = source.index("sig = if (!exitPumpFirst6099) localSigOrSkipNote9206(ts)")
    ladder = source.index("for (currentSlip in if (sig != null || jupiterQuoteUnavailable) emptyList<Int>() else broadcastSlipLadder)")
    serial = source.index("if (rayPlan7311 != null && rayPlan7311.rawAmount > 0L && race8083?.sent != true)")
    assert adoption < early < ladder < serial
    assert "val sent8087 = raydiumSerialSell8083(ts, wallet, c, race8083," in source[serial:serial + 1_000]
    deps = args.deps_dir.resolve()
    cp = os.pathsep.join(str(deps / name) for name in ["kotlin-stdlib-1.9.24.jar", "kotlinx-coroutines-core-jvm-1.8.1.jar",
        "junit-4.13.2.jar", "hamcrest-core-1.3.jar"])
    jar = out / "witness.jar"
    subprocess.run(["java", "-Xmx768m", "-cp", str(deps / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-jvm-target", "17", "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", cp, "-d", str(jar), *map(str, paths)],
        check=True, timeout=90)
    result = subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp, "org.junit.runner.JUnitCore",
        "com.lifecyclebot.engine.StopRouteWitness9528Test"], text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
    (out / "result.log").write_text(result.stdout)
    manifest = {"source_ref": args.ref or "working-tree", "scope": __doc__, "production_sha256": source_hashes,
        "verbatim_methods_sha256": {name: hashlib.sha256(body.encode()).hexdigest() for name, body in functions.items()},
        "witness_sha256": hashlib.sha256(witness.encode()).hexdigest(), "exit_code": result.returncode,
        "caller_order_preserved": True, "tests": (20 if told9736 else 16) + int(has_rotation)}
    (out / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(result.stdout)
    if args.expect_regression:
        required = ["catastropheHonoursTheAlreadySelectedJupiterRoute", "higherRayQuoteCannotOverrideAHardStopRoute",
                    "profitProtectionHonoursTheSameExistingRoutePolicy", "selectedJupiterDoesNotWaitForAnUnsignedPrebuild"]
        if result.returncode == 0 or "Tests run: 16,  Failures: 4" not in result.stdout or not all(name in result.stdout for name in required):
            raise RuntimeError("Expected exactly the four frozen-parent route-order failures")
    elif result.returncode:
        raise RuntimeError("Stop route-order witness failed")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get("CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--ref")
    parser.add_argument("--expect-regression", action="store_true")
    parser.add_argument("--output-dir", type=Path)
    args = parser.parse_args()
    if args.output_dir:
        args.output_dir.mkdir(parents=True, exist_ok=True)
        run(args, args.output_dir.resolve())
    else:
        with tempfile.TemporaryDirectory(prefix="aate-stop-route-9528-") as temporary:
            run(args, Path(temporary))


if __name__ == "__main__":
    main()
