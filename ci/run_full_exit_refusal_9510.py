#!/usr/bin/env python3
"""Exercise the production full-fraction routing and immutable refusal receipts.

Compiles the actual current full-exit method, receipt and fraction-1 dispatch
prefix beside the frozen 9509 full-exit method. Only downstream sell authority,
canonical delivery, logging and TokenState/Position data are boundary adapters.
Also run the confirmed wrapper and post-verdict profit escalation tail. No quote,
economic verdict, reason formatting or live settlement is simulated as evidence.
The authority's outcome and canonical slice are invariant; the old method is a
negative control for missing door/lot evidence. This does not execute a trade.
"""
import argparse
import hashlib
import json
import os
import re
from pathlib import Path
import subprocess
import tempfile

REQUEST_CORE_9509_SHA256 = '1d72d194b2478daacc60262b66d3641d8981656e086ec5a9ab4951db8e162509'
FROZEN = {
    'FullExitDoor9509.kt.inc': '5afe728e06e90042e85bc002c7740abc163745db8ba99540d59f6ec42571914f',
    'CanonicalGuard9509.kt.inc': 'de32693483b2635c8449168b53efbc6ec989f583ee5d457a3d2f2f1e19761514',
}


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--deps-dir', required=True, type=Path)
    ap.add_argument('--output-dir', type=Path)
    args = ap.parse_args()
    root = Path(__file__).resolve().parents[1]
    src = root / 'lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine'
    test = root / 'lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine'
    fixtures = root / 'ci/fixtures/full_exit_refusal_9510'
    out = args.output_dir or Path(tempfile.mkdtemp(prefix='aate-full-exit-9510-'))
    out = out.resolve()
    out.mkdir(parents=True, exist_ok=True)
    hashes = {}
    generated = []

    def cut(text, start, end):
        a = text.index(start)
        return text[a:text.index(end, a)]

    def put(name, content):
        path = out / (name + '.kt')
        path.write_text(content)
        generated.append(path)

    def read(name):
        content = (src / name).read_text()
        hashes[name] = hashlib.sha256(content.encode()).hexdigest()
        return content

    frozen = {}
    for name, sha in FROZEN.items():
        frozen[name] = (fixtures / name).read_text()
        assert hashlib.sha256(frozen[name].encode()).hexdigest() == sha, 'Frozen parent changed: ' + name
    executor = read('Executor.kt')
    canonical = cut(executor, '    private fun canonicalSellRefusal9510(', '    /** A quote-refuted stop')
    assert canonical.count(frozen['CanonicalGuard9509.kt.inc']) == 1, 'Canonical authority extraction changed'
    body = cut(executor, '    private fun requestSellCore7948(', '    /** Same canonical inventory authority')
    assert 'canonicalSellRefusal9510(ts, reason, bypass7807)?.let { return it }' in body
    assert len(body.splitlines()) < 443, 'The oversized request owner must shrink'
    authority = body.replace('        canonicalSellRefusal9510(ts, reason, bypass7807)?.let { return it }\n',
                             frozen['CanonicalGuard9509.kt.inc'])
    authority = re.sub(r'FullExitRefusal9510\.result\(ts, (SellResult\.\w+), "[^"]+"\)', r'\1', authority)
    # A13 intentionally narrows the warm proof to the attempt wallet. Pin this
    # exact replacement once; all remaining authority and ordering stay frozen.
    attempt_wallet_proof = 'StopLatencyWiring8153.provenHolding8153(ts.mint, owner = wallet?.publicKeyB58.orEmpty())'
    historical_proof = 'StopLatencyWiring8153.provenHolding8153(ts.mint)'
    assert authority.count(attempt_wallet_proof) == 1, 'Warm proof no longer belongs to the attempt wallet'
    authority = authority.replace(attempt_wallet_proof, historical_proof, 1)
    # 5.0.9580 (R163) intentionally names a held stop by what held it (a refuting read or a wait for one). Pin this exact
    # replacement once; the stop's place in the order and its outcome stay frozen.
    named_hold = ('        // V5.0.9580 — the hold is written down as what it was: refuted by a read, or still waiting for one (R163).\n'
                  '        val venueHold9580 = try { StopMarkConfirm8418.stopVenueHold9580(ts, reason) } catch (_: Throwable) { null }\n'
                  '        if (venueHold9580 != null) {\n'
                  '            try { DecisionReasons8031.hold8031(ts, venueHold9580, reason) } catch (_: Throwable) {}\n')
    historical_hold = ('        if (try { StopMarkConfirm8418.stopRefutedByVenue8489(ts, reason) } catch (_: Throwable) { false }) {\n'
                       '            try { DecisionReasons8031.hold8031(ts, "STOP_REFUTED_BY_VENUE_8489", reason) } catch (_: Throwable) {}\n')
    assert authority.count(named_hold) == 1, 'The named stop hold moved'
    authority = authority.replace(named_hold, historical_hold, 1)
    # 5.0.9727 (R211, P0-04 of the owner's 24 December order): a stop waiting for its pool's read asks again by itself, and a
    # stop or profit lock no longer waits for the whole-wallet scan or the zero recheck. Pin these exact lines once each;
    # everything else in the request authority and its order stays frozen.
    stop_reask = ("            try {   // V5.0.9727 — a stop still waiting for its pool's read asks again by itself, not at the next sweep\n"
                  '                com.lifecyclebot.engine.sell.HeldStopReask9727.arm(ts.position.positionId.ifBlank { ts.mint }, venueHold9580, reason,\n'
                  '                    sameLot = { ts.position.isOpen && com.lifecyclebot.engine.sell.SellLot.matches(expectedLot, ts.position) },\n'
                  '                    ask = { requestSell(ts, reason, wallet ?: WalletManager.getWallet(), walletSol, expectedLot = expectedLot) })\n'
                  '            } catch (_: Throwable) {}\n')
    no_proof_wait = ('            val emergency8094 = com.lifecyclebot.engine.sell.SellProof9727.sellsWithoutProofWait9727(reason)  // V5.0.9727\n')
    historical_wait = ('            val emergency8094 = com.lifecyclebot.engine.sell.ProtectiveExitClass7807.isEmergency(reason)\n')
    no_zero_recheck = ('                if (com.lifecyclebot.engine.sell.SellProof9727.sellsWithoutProofWait9727(reason)) return@run   // V5.0.9727 — nor does any stop or profit lock\n')
    for added, historical in ((stop_reask, ''), (no_proof_wait, historical_wait), (no_zero_recheck, '')):
        assert authority.count(added) == 1, 'A 9727 protective sell line moved'
        authority = authority.replace(added, historical, 1)
    # 5.0.9733 (R221): the sale that took the close lease is written down, so a part sale can make way for a stop. The line
    # decides nothing here. Pinned once in its exact place, right after the lease; everything else and its order stay frozen.
    lease_taken = ('                return FullExitRefusal9510.result(ts, SellResult.FAILED_RETRYABLE, "CLOSE_LEASE_UNAVAILABLE")\n            }\n')
    lease_taken = re.sub(r'FullExitRefusal9510\.result\(ts, (SellResult\.\w+), "[^"]+"\)', r'\1', lease_taken)
    sale_noted = '            com.lifecyclebot.engine.sell.SellExecutionLocks.noteSale9730(ts.mint, lease)\n'
    assert authority.count(sale_noted) == 1 and authority.count(lease_taken + sale_noted) == 1, 'The sale note moved'
    authority = authority.replace(sale_noted, '', 1)
    # The 9773 scheduler stop now shares CoinExit ownership. Verify the exact
    # latch, lot checks and caller before comparing the rest to frozen 9509.
    ownership = cut(read('CoinExit9452.kt'), '    private fun schedulerStop(',
                    '    /** Executor.requestSellCore7948 / doSell: non-null')
    # 9885. The same latch is dispatched by both the foreground and the risk clock.
    # Verify that exact pair and both call sites, then compare every other byte
    # of the lot, price, age, epoch and ownership proof to the original witness.
    scheduler = ('    private fun schedulerStop(reason: String): Boolean =\n'
                 '        reason == "PROTECTIVE_EXIT_STOP_LOSS_6450_RISKCLOCK" || reason == "PROTECTIVE_EXIT_STOP_LOSS_6450"\n')
    original = '    private const val LATCHED_STOP_REASON = "PROTECTIVE_EXIT_STOP_LOSS_6450_RISKCLOCK"\n'
    assert ownership.startswith(scheduler) and ownership.count('!schedulerStop(reason)') == 2, 'Unexpected scheduler stop authority'
    ownership = ownership.replace(scheduler, original, 1).replace('!schedulerStop(reason)', 'reason != LATCHED_STOP_REASON')
    assert hashlib.sha256(ownership.encode()).hexdigest() == (
        '8cafa73ce5d03bab5ced8e9c20e0954509731fa19da282b0417f2ca969e18834'
    ), 'Stop owner or latch proof changed'
    owned = ('        // V5.0.9773 — a stop CoinExit9452 owns (its own, or the latched scheduler stop it hands on) is held by no other exit\'s hold below.\n'
             '        val own9452 = try { CoinExit9452.stopOwned9773(ts, reason) } catch (_: Throwable) { CoinExit9452.ownReason9452(reason) }\n')
    assert authority.count(owned) == 1, 'The scheduler stop handoff changed'
    authority = authority.replace(owned, '        val own9452 = CoinExit9452.ownReason9452(reason)\n', 1)
    # 9868 blocks repeated settlement while the same paper lot awaits recovery.
    # Strip only the exact new entry guard for the historical live-order witness.
    recovery_guard = ('        if (expectedLot.isPaperPosition &&\n'
                      '            com.lifecyclebot.engine.truth.CanonicalPaperTerminalBridge6469.recoveryPending9865(expectedLot.positionId))\n'
                      '            return SellResult.FAILED_RETRYABLE\n')
    first_lot_guard = '        if (!com.lifecyclebot.engine.sell.SellLot.matches(expectedLot, ts.position)) return SellResult.ALREADY_CLOSED\n'
    assert authority.count(recovery_guard) == 1 and authority.count(recovery_guard + first_lot_guard) == 1, 'Paper recovery guard moved'
    authority = authority.replace(recovery_guard, '', 1)
    assert hashlib.sha256(authority.encode()).hexdigest() == REQUEST_CORE_9509_SHA256, 'Request authority/order changed'
    for name in ['FullExitRefusal9510.kt', 'RungRefusal9134.kt']:
        put(name[:-3], read(name))
    for name in ['Aate9510FullExitRefusalTest', 'Aate9134RungRefusalTest']:
        put(name, (test / (name + '.kt')).read_text())
    put('DataBoundary', '''package com.lifecyclebot.data
data class Position(val positionId: String = "", val entryTime: Long = 0L,
    val isPaperPosition: Boolean = false, val qtyToken: Double = 0.0)
data class TokenState(val mint: String, val position: Position)
''')
    put('CanonicalBoundary', '''package com.lifecyclebot.engine.truth
import java.math.BigInteger

object CanonicalPositionAuthority6441 {
    enum class Lifecycle { OPEN, PARTIALLY_CLOSED, CLOSED }
    data class Position(
        val positionId: String, val mode: String, val mint: String, val symbol: String, val lane: String,
        val runId: String, val openedAtMs: Long, val entryCostSol: Double,
        val remainingQtyRaw: BigInteger, val originalQtyRaw: BigInteger, val soldCostBasisSol: Double,
        val realizedPnlSol: Double, val realizedProceedsSol: Double, val feesSol: Double,
        val tokenDecimals: Int, val lifecycle: Lifecycle, val lastMutationMs: Long,
        val quarantineReason: String, val quantityScale: Int = tokenDecimals,
    )
}

class CanonicalPartialReceipt8527(
    val positionId: String = "", val mint: String = "", val mode: String = "live",
    val openedAtMs: Long = 0L, val operationId: String = "", val terminal: Boolean = false,
) {
    class Delivery8527(private val onConfirmed: (CanonicalPartialReceipt8527) -> Boolean) {
        private val delivered = java.util.concurrent.atomic.AtomicBoolean(false)
        fun deliver8527(receipt: CanonicalPartialReceipt8527?): Boolean =
            receipt != null && delivered.compareAndSet(false, true) && onConfirmed(receipt)
    }
    class Capture8527(private val delivery: Delivery8527?) {
        var receipt: CanonicalPartialReceipt8527? = null
        fun recordApplied8527(before: CanonicalPositionAuthority6441.Position,
                              after: CanonicalPositionAuthority6441.Position, operationId: String) {
            if (receipt == null) receipt = fromApplied8527(true, before, after, operationId,
                before.remainingQtyRaw - after.remainingQtyRaw, after.remainingQtyRaw)
        }
        fun publishSettled8527(): Boolean = delivery?.deliver8527(receipt) ?: false
    }
    companion object {
        fun fromApplied8527(applied: Boolean, before: CanonicalPositionAuthority6441.Position?,
                            after: CanonicalPositionAuthority6441.Position?, operationId: String,
                            confirmedConsumedRaw: BigInteger? = null,
                            confirmedRemainingRaw: BigInteger? = null): CanonicalPartialReceipt8527? {
            if (!applied || before == null || after == null || before.positionId != after.positionId ||
                before.mint != after.mint || before.mode != after.mode || before.openedAtMs != after.openedAtMs ||
                before.originalQtyRaw != after.originalQtyRaw || before.remainingQtyRaw <= after.remainingQtyRaw ||
                confirmedConsumedRaw?.let { it != before.remainingQtyRaw - after.remainingQtyRaw } == true ||
                confirmedRemainingRaw?.let { it != after.remainingQtyRaw } == true) return null
            val terminal = after.remainingQtyRaw.signum() == 0
            if (terminal != (after.lifecycle == CanonicalPositionAuthority6441.Lifecycle.CLOSED)) return null
            return CanonicalPartialReceipt8527(before.positionId, before.mint, before.mode, before.openedAtMs,
                operationId, terminal)
        }
    }
}
''')
    # New paper-only guards precede the full-door dispatch. Bind their decisions
    # to explicit boundary inputs, not to unconditional acceptance. The bank
    # classifier and refusal callback themselves are extracted from production.
    bank = read('PaperRunnerBank9864.kt')
    put('PaperBankBoundary', 'package com.lifecyclebot.engine\nimport com.lifecyclebot.data.*\nobject PaperRunnerBank9864 {\n' +
        cut(bank, '    const val PREFIX', '    private const val ARM') +
        cut(bank, '    fun bank(reason:', '    private fun untouched') +
        '''
    var validOffer = false
    fun valid(ts: TokenState, reason: String, fraction: Double) =
        validOffer && ts.position.isPaperPosition && bank(reason) && fraction == 0.25
}
''')
    put('RecoveryBoundary', '''package com.lifecyclebot.engine.truth
object CanonicalPaperTerminalBridge6469 {
    var pendingPosition: String? = null
    fun recoveryPending9865(positionId: String) = positionId == pendingPosition
}
''')
    put('SellBoundary', '''package com.lifecyclebot.engine
import com.lifecyclebot.data.*
class SolanaWallet
object PipelineHealthCollector { fun labelInc(name: String) {} }
object ForensicLogger { fun lifecycle(name: String, detail: String) {} }
object RunnerBank9499 {
    fun bank(reason: String) = false
    fun valid(ts: TokenState, reason: String, fraction: Double) = true
}
data class BoundaryReceipt(val applied: Boolean, val terminal: Boolean, val authority: String,
    val refusal: FullExitRefusal9510.Receipt?, val slice: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527?)
''')
    put('LatencyBoundary', '''package com.lifecyclebot.engine.sell
object ExitDispatchLatency7948 { const val SUPERVISOR_SELL_WAIT_MS_7948 = 10_000L }
''')
    put('SellResult', 'package com.lifecyclebot.engine\n' + cut(executor, '    enum class SellResult {', '    // ═══ V5.0.7362'))
    # Exercise the same receipt boundary after an affirmative escalation verdict.
    put('ProfitReasonBoundary', '''package com.lifecyclebot.engine.sell
object ProfitEscalation8189 { fun reason8189(reason: String) = "escalated:" + reason }
''')
    escalation = cut(executor, '    private fun profitEscalated8189(', '    private fun executeProfitLockSell(')
    tail = escalation[escalation.index('\n', escalation.index('ForensicLogger.lifecycle("PROFIT_SLICE_ESCALATED_FULL_8189"')):]
    post_verdict = '''
    var escalate = false
    private fun afterVerdict(ts: TokenState, reason: String, wallet: SolanaWallet?, walletSol: Double,
        delivery8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Delivery8527?): PartialSellReceipt6566 {
        val pos = ts.position
''' + tail
    receipt = cut(executor, '    data class PartialSellReceipt6566(', '    fun requestPartialSellConfirmed6566(')
    confirmed = cut(executor, '    fun requestPartialSellConfirmed6566(', '    /** V5.0.8337')
    full = cut(executor, '    private fun fullExitFromPartialDoor8769(', '    private fun recordUnpricedPartial(')
    # Execute the production fraction-one branch and all preceding guards. The
    # partial-only remainder is intentionally an observed boundary, not a fake sale.
    prefix = cut(executor, '    private fun requestPartialSellWithDelivery8527(', '        // V5.0.8584')
    prefix += '        if (escalate) { receipt6566?.invoke(afterVerdict(ts, reason, wallet, walletBalance, delivery8527)); return }\n'
    prefix += '        partialReached = true\n    }\n'
    boundary = '''
    var expectedResult = SellResult.FAILED_RETRYABLE
    var expectedDoor = "CLOSE_LEASE_UNAVAILABLE"
    var suppliedSlice: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527? = null
    var worker = false
    var publish = false
    var calls = 0
    var partialReached = false
    var submittedReason = ""
    var submittedLot: Position? = null
    private fun requestSell(ts: TokenState, reason: String, wallet: SolanaWallet?, balance: Double,
        receiptCapture8527: com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527.Capture8527?,
        expectedLot: Position = ts.position): SellResult {
        calls++; submittedReason = reason; submittedLot = expectedLot
        receiptCapture8527?.receipt = suppliedSlice
        if (publish) receiptCapture8527?.publishSettled8527()
        if (worker) FullExitRefusal9510.current()?.workerCompleted9644(expectedResult.name, suppliedSlice)
        return FullExitRefusal9510.result(ts, expectedResult, expectedDoor, expectedLot)
    }
    fun route(ts: TokenState, fraction: Double, reason: String): BoundaryReceipt? {
        var result: BoundaryReceipt? = null
        requestPartialSellWithDelivery8527(ts, fraction, reason, null, 1.0, null) {
            result = BoundaryReceipt(it.applied, it.terminal, it.authorityResult, it.refusal9510, it.canonicalSlice8527)
        }
        return result
    }
'''
    profit = read('ProfitEscalationReceipt8397.kt').split('package com.lifecyclebot.engine', 1)[1]
    for name, method in [('CurrentFullExit9510', full), ('FrozenFullExit9509', frozen['FullExitDoor9509.kt.inc'])]:
        put(name, 'package com.lifecyclebot.engine\nimport com.lifecyclebot.data.*\nclass ' + name + ' {\n' +
            receipt + method + confirmed + prefix + boundary + post_verdict +
            cut(executor, '    private fun rejectPartial9539(', '    /** Paper only. Check the exact lot') +
            profit.replace('Executor.', '') + '\n}\n')
    put('FullDoorRouting9510Test', '''package com.lifecyclebot.engine
import com.lifecyclebot.data.*
import org.junit.Assert.*
import org.junit.Test
class FullDoorRouting9510Test {
    private val reason = "COINEXIT_9452_HARD_STOP_R8_-8PCT"
    private val ts = TokenState("full-mint-9510", Position("LIVE:full-mint-9510:lot", 10L, false))
    private fun exercise(result: SellResult, pid: String = ts.position.positionId, entry: Long = 10L,
        mode: String = "live", op: String = "settled-op", terminal: Boolean = true, publish: Boolean = true,
        absent: Boolean = false, mint: String = ts.mint, paper: Boolean = false, escalate: Boolean = false, worker: Boolean = false): Pair<CurrentFullExit9510.PartialSellReceipt6566,Int> {
        val owner = CurrentFullExit9510()
        owner.expectedResult = result
        owner.escalate = escalate
        owner.worker = worker
        owner.publish = publish
        if (!absent) owner.suppliedSlice = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527(
            pid, mint, mode, entry, op, terminal)
        var delivered = 0
        val input = ts.copy(position = ts.position.copy(isPaperPosition = paper))
        val reply = owner.requestPartialSellConfirmed6566(input, if (escalate) 0.5 else 1.0, reason, null, 1.0) { delivered++; true }
        assertEquals(1, owner.calls)
        assertSame(input.position, owner.submittedLot)
        assertEquals(if (escalate) "ESCALATED_FULL_8189_" + result.name else result.name, reply.authorityResult)
        assertEquals(if (escalate) "escalated:" + reason else reason, owner.submittedReason)
        return reply to delivered
    }
    @Test fun completedPaperWorkerCanAcknowledgeBeforeTheNativeProjection() {
        val (r,n) = exercise(SellResult.PAPER_CONFIRMED, mode = "paper", paper = true, publish = false, worker = true)
        assertTrue(r.applied); assertTrue(r.terminal); assertEquals(1, n)
    }
    @Test fun escalationKeepsItsAuthorityButNeverAppliesAnotherLotsClose() {
        val ok = SellResult.CONFIRMED
        val (valid,n) = exercise(ok, escalate = true)
        assertTrue(valid.applied); assertEquals(1, n)
        val invalid = listOf(exercise(ok, escalate = true, entry = 99L), exercise(ok, escalate = true, pid = "other"),
            exercise(ok, escalate = true, op = ""), exercise(SellResult.ALREADY_CLOSED, escalate = true, publish = false))
        assertEquals(0, invalid.count { it.first.applied })
        assertEquals(0, invalid.sumOf { it.second })
        assertTrue(invalid.all { it.first.refusal9510 != null })
    }
    @Test fun missingSliceKeepsTheOriginalAttemptEvenOnAnIdempotentClose() {
        for (result in listOf(SellResult.ALREADY_CLOSED, SellResult.CONFIRMED)) {
            val (r, n) = exercise(result, absent = true)
            assertFalse(r.applied); assertEquals(0, n)
            assertEquals(ts.position.positionId, requireNotNull(r.refusal9510).positionId)
        }
    }
    @Test fun closedIsNotANewReceiptAndARecordedMutationIsNotAccounting() {
        for ((r, n) in listOf(exercise(SellResult.ALREADY_CLOSED, publish = false),
            exercise(SellResult.CONFIRMED, publish = false))) {
            assertFalse(r.applied); assertEquals(0, n); assertNotNull(r.refusal9510)
        }
    }
    @Test fun foreignAndSyntheticSlicesCannotSpendTheNativeDelivery() {
        val ok = SellResult.CONFIRMED
        val cases = listOf(exercise(ok, pid = "other"), exercise(ok, mint = "other"),
            exercise(ok, entry = 11L), exercise(ok, mode = "paper"), exercise(ok, op = ""),
            exercise(ok, op = "canonical-slice8527:old"))
        assertEquals("bad applications", 0, cases.count { it.first.applied })
        assertEquals("bad callbacks", 0, cases.sumOf { it.second })
        assertTrue(cases.all { it.first.refusal9510 != null })
    }
    @Test fun exactLivePaperAndBookedRemaindersStillProjectOnce() {
        for ((r,n) in listOf(exercise(SellResult.CONFIRMED),
            exercise(SellResult.PAPER_CONFIRMED, mode = "paper", paper = true))) {
            assertTrue(r.applied); assertTrue(r.terminal); assertEquals(1, n); assertNull(r.refusal9510)
        }
        val (partial,n) = exercise(SellResult.FAILED_RETRYABLE, terminal = false)
        assertFalse(partial.applied); assertFalse(partial.terminal); assertEquals(1, n)
    }
    @Test fun fractionOneKeepsTheOriginalAuthorityAndAddsTheMissingExactDoor() {
        val before = FrozenFullExit9509(); val after = CurrentFullExit9510()
        val old = requireNotNull(before.route(ts, 1.0, reason))
        val now = requireNotNull(after.route(ts, 1.0, reason))
        assertEquals(old.applied, now.applied); assertEquals(old.terminal, now.terminal); assertEquals(old.authority, now.authority)
        assertNull("the accepted parent lost this evidence", old.refusal)
        val refusal = requireNotNull(now.refusal)
        assertEquals("CLOSE_LEASE_UNAVAILABLE", refusal.door)
        assertEquals(ts.mint, refusal.mint); assertEquals(ts.position.positionId, refusal.positionId)
        assertSame(ts.position, after.submittedLot); assertEquals(reason, after.submittedReason)
        assertEquals(1, after.calls); assertFalse(after.partialReached)
    }
    @Test fun paperBankCannotEscalateOrReachPartialWithoutValidOffer() {
        val paper = ts.copy(position = ts.position.copy(isPaperPosition = true))
        val bank = PaperRunnerBank9864.PREFIX + "123_10"
        try {
            PaperRunnerBank9864.validOffer = false
            val bad = CurrentFullExit9510()
            assertEquals("PAPER_RUNNER_BANK_INVALID_9864", requireNotNull(bad.route(paper, 0.25, bank)).authority)
            assertFalse(bad.partialReached); assertEquals(0, bad.calls)
            PaperRunnerBank9864.validOffer = true
            val wrongFraction = CurrentFullExit9510()
            assertEquals("PAPER_RUNNER_BANK_INVALID_9864", requireNotNull(wrongFraction.route(paper, 1.0, bank)).authority)
            assertEquals(0, wrongFraction.calls)
            val live = CurrentFullExit9510()
            assertEquals("PAPER_RUNNER_BANK_INVALID_9864", requireNotNull(live.route(ts, 0.25, bank)).authority)
            assertFalse(live.partialReached)
            val valid = CurrentFullExit9510()
            assertNull(valid.route(paper, 0.25, bank))
            assertTrue(valid.partialReached); assertEquals(0, valid.calls)
        } finally { PaperRunnerBank9864.validOffer = false }
    }
    @Test fun unresolvedPaperSaleStopsBothDoorsButNotOtherLots() {
        val paper = ts.copy(position = ts.position.copy(isPaperPosition = true))
        val recovery = com.lifecyclebot.engine.truth.CanonicalPaperTerminalBridge6469
        try {
            recovery.pendingPosition = paper.position.positionId
            for (fraction in listOf(0.25, 1.0)) {
                val blocked = CurrentFullExit9510()
                assertEquals("SALE_RECOVERY_PENDING_9865", requireNotNull(blocked.route(paper, fraction, reason)).authority)
                assertEquals(0, blocked.calls); assertFalse(blocked.partialReached)
            }
            val live = CurrentFullExit9510()
            assertNotNull(live.route(ts, 1.0, reason)); assertEquals(1, live.calls)
            val other = paper.copy(position = paper.position.copy(positionId = "other-lot"))
            val unaffected = CurrentFullExit9510()
            assertNull(unaffected.route(other, 0.25, reason)); assertTrue(unaffected.partialReached)
        } finally { recovery.pendingPosition = null }
    }
    @Test fun partialFractionsNeverReachTheFullDoor() {
        for (fraction in listOf(0.0, 0.25, 0.999999)) {
            val after = CurrentFullExit9510()
            assertNull(after.route(ts, fraction, reason))
            assertEquals(0, after.calls); assertTrue(after.partialReached)
        }
    }
    @Test fun everyAuthorityResultAndCanonicalReceiptIsPreserved() {
        for (result in SellResult.values()) {
            val before = FrozenFullExit9509(); val after = CurrentFullExit9510()
            val slice = com.lifecyclebot.engine.truth.CanonicalPartialReceipt8527()
            before.expectedResult = result; after.expectedResult = result
            before.suppliedSlice = slice; after.suppliedSlice = slice
            val old = requireNotNull(before.route(ts, 1.0, reason))
            val now = requireNotNull(after.route(ts, 1.0, reason))
            assertEquals(old.applied, now.applied); assertEquals(old.terminal, now.terminal); assertEquals(old.authority, now.authority)
            assertSame(slice, now.slice)
            if (now.applied) assertNull(now.refusal) else assertNotNull(now.refusal)
        }
    }
}
''')
    jars = list(args.deps_dir.glob('*.jar'))
    compiler = os.pathsep.join(str(p) for p in jars)
    runtime = os.pathsep.join(str(args.deps_dir / p) for p in [
        'kotlin-stdlib-1.9.24.jar', 'annotations-13.0.jar', 'junit-4.13.2.jar', 'hamcrest-core-1.3.jar'])
    jar = out / 'full-exit-refusal-9510.jar'
    command = ['java', '-cp', compiler, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
               '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', runtime, '-d', str(jar)]
    compile_run = subprocess.run(command + list(map(str, generated)), text=True, capture_output=True)
    (out / 'compile.log').write_text(compile_run.stdout + compile_run.stderr)
    evidence = {'scope': __doc__, 'parent_commit': 'ba6a3c9c465f0e5d62819aa067b30e08d228eced',
                'source_sha256': hashes, 'canonical_guard_unchanged': True, 'remaining_request_order_unchanged': True,
                'reviewed_stop_handoff': '9773 exact latch and canonical lot predicate',
                'request_core_lines_before': 443, 'request_core_lines_after': len(body.splitlines()),
                'compile_exit': compile_run.returncode}
    if compile_run.returncode:
        print(compile_run.stdout + compile_run.stderr)
    else:
        run = subprocess.run(['java', '-cp', str(jar) + os.pathsep + runtime, 'org.junit.runner.JUnitCore',
                              'com.lifecyclebot.engine.Aate9510FullExitRefusalTest',
                              'com.lifecyclebot.engine.Aate9134RungRefusalTest',
                              'com.lifecyclebot.engine.FullDoorRouting9510Test'],
                             cwd=root / 'lifecycle_apk/app', text=True, capture_output=True)
        evidence.update(test_exit=run.returncode, test_result=run.stdout + run.stderr)
        (out / 'result.log').write_text(run.stdout + run.stderr)
        print(run.stdout + run.stderr)
    (out / 'source-witness.json').write_text(json.dumps(evidence, indent=2))
    return compile_run.returncode or evidence.get('test_exit', 1)


if __name__ == '__main__':
    raise SystemExit(main())
