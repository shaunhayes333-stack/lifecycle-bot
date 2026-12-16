#!/usr/bin/env python3
"""Run actual live-entry reservation/mutation methods with controlled service boundaries.

The candidate helper and receipt are complete production files. Canonical open,
promote, quarantine, idempotency and retirement methods and the mirror through
reservation are extracted unchanged. Android storage, diagnostics, slot policy,
learning side effects and wallet exception types are explicit adapters. No send
or provider is used. The frozen installed-9526 mirror is a negative control.
This proves the lifecycle contract, not APK/ART compatibility or profitability.
"""
from pathlib import Path
import argparse
import hashlib
import json
import os
import subprocess
import tempfile


def between(source, start, end):
    begin = source.index(start)
    return source[begin:source.index(end, begin)]


def digest(text):
    return hashlib.sha256(text.encode()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--deps-dir', type=Path, required=True)
    parser.add_argument('--repo-root', type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument('--output-dir', type=Path)
    args = parser.parse_args()
    root = args.repo_root.resolve()
    out = args.output_dir or Path(tempfile.mkdtemp(prefix='aate-entry-reservation-9527-'))
    out.mkdir(parents=True, exist_ok=True)
    source = root / 'lifecycle_apk/app/src/main/kotlin/com/lifecyclebot'
    files = []
    hashes = {}

    def read(name):
        text = (source / name).read_text()
        hashes[name] = digest(text)
        return text

    def write(name, text):
        path = out / name
        path.write_text(text)
        files.append(path)

    mirror = read('engine/truth/ExecutorCanonicalMirror6442.kt')
    write('Mirror.kt', mirror[:mirror.index('    /** Called when the BUY fill')] + '}\n')
    canonical = read('engine/truth/CanonicalPositionAuthority6441.kt')
    declarations = between(canonical, '    enum class Lifecycle', '    /** An aggregate legacy prefix')
    methods = [between(canonical, '    fun openPosition(', '    /**\n     * V5.0.6442 — promote'),
               between(canonical, '    fun promotePendingToOpen(', '    /**\n     * V5.0.6486 — atomic'),
               between(canonical, '    internal fun entryReservation9527(', '    /** V5.0.6485 — remove'),
               between(canonical, '    fun abortEntry6485(', '    /**\n     * V5.0.9017'),
               between(canonical, '    fun quarantine(positionId:', '    // ─── Read-only accessors')]
    write('Canonical.kt', '''package com.lifecyclebot.engine.truth
import com.lifecyclebot.engine.*
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
object CanonicalPositionAuthority6441 {
''' + declarations + '''
    enum class MutateResult { APPLIED, DUPLICATE, INVARIANT_VIOLATION, UNKNOWN_POSITION, LIFECYCLE_FORBIDDEN }
    private val positions = ConcurrentHashMap<String, Position>()
    private val pendingEntryReservations9527 = ConcurrentHashMap<String, LiveEntryReservation9527>()
    private val mutationKeys = ConcurrentHashMap<String, Long>()
    private val lock = ReentrantLock()
    private val invariantViolations = AtomicLong()
    private val duplicates = AtomicLong()
    private val quarantines = AtomicLong()
    private val muts = AtomicLong()
    private val paperCashSol = AtomicReference(1.0)
    fun getPosition(id:String) = positions[id]
    fun pendingEntryPositions6461() = positions.values.filter { it.lifecycle == Lifecycle.PENDING_ENTRY }
    fun openPositions() = positions.values.filter { it.lifecycle in setOf(Lifecycle.OPEN, Lifecycle.PARTIALLY_CLOSED) }
    fun isCryptoAltTraderOwned8082(p:Position) = false
    private fun paperRefusedWhileLive8216(mode:String) = false
    private fun bindOpenLearning7863(p:Position,v:Long) {}
    private fun noteLineage8144(p:Position,r:String,k:String,promoted:Boolean) {}
    private fun lockEntryMetricsAtOpen6636(p:Position) {}
    private fun lockEntryMetricsAtOpen6636(p:Position,freshExecution6715:Boolean) {}
    internal fun resetForTest() { positions.clear(); pendingEntryReservations9527.clear(); mutationKeys.clear(); paperCashSol.set(1.0) }
''' + '\n'.join(methods) + '\n}\n')
    for name in ['engine/truth/AssetClass.kt', 'engine/truth/LiveEntryReservation9527.kt', 'engine/BuySubmissionReceipt8397.kt']:
        write(Path(name).name, read(name))
    gate = read('engine/ExecutableOpenGate.kt')
    revoke = between(gate, '    private fun revokeAttempt6514(', '    // V5.0.6548')
    release = between(gate, '    fun releaseFailedBuy8475(', '    fun releaseAttemptNonTerminal6514(')
    write('EngineAdapters.kt', '''package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.*
import java.util.concurrent.ConcurrentHashMap
object PipelineHealthCollector { fun labelInc(s:String) {} }
object ForensicLogger { fun lifecycle(s:String,t:String) {} }
object WalletManager { var lastKnownSolPrice = 100.0 }
object SlotHealthGate {
 fun isMemeLane6689(lane:String) = true
 fun canonicalMemeOpenCount6689(mode:String) = CanonicalPositionAuthority6441.openPositions().count { it.mode == mode }
 fun memeTurnoverAbsoluteCap6689() = 40
}
object LiveCanonicalRecovery6686 {
 fun recoveryHoldingCurrent8527(m:String,a:CanonicalTokenAmount,h:WalletHoldingRead8527?) = h != null
}
object ToolkitSignalSheet {
 val terminalized = mutableSetOf<String>()
 fun terminalizeUnexecutedTicket7948(lane:String, attemptId:String, reason:String) {
  check(ExecutableOpenGate.executionTickets[attemptId]?.canonicalLane == lane)
  terminalized.add(attemptId)
 }
}
object ExecutableOpenGate {
 data class ExecutionIntent(val attemptId:String,val candidateKey:String,val candidateVersion:Long,
    val mint:String,val mode:String,val canonicalLane:String,val action:String,val allowed:Boolean,
    val decisionVersion:Long,val resolvedSize:Double,val createdAt:Long,val reason:String)
 val executionTickets=ConcurrentHashMap<String,ExecutionIntent>()
 val allowedAttempts=ConcurrentHashMap<String,Pair<String,Long>>()
 val restorePenalties=ConcurrentHashMap<String,Int>()
 val openRequests=ConcurrentHashMap<String,String>()
 val executableBuyClaim6487=ConcurrentHashMap<String,String>()
 val activeExecutionIntents6519=ConcurrentHashMap<String,ExecutionIntent>()
''' + revoke + release + '\n}\n')
    executor = read('engine/Executor.kt')
    reserve_caller = between(executor, '    private fun reserveLiveEntry9527(', '    private fun liveBuy(')
    write('TokenAdapter.kt', 'package com.lifecyclebot.data\ndata class TokenState(val mint:String,val symbol:String)\n')
    write('ActualReservationCaller.kt', '''package com.lifecyclebot.engine
import com.lifecyclebot.data.TokenState
class ActualReservationCaller {
 val lastLiveBuyStop8252 = java.util.concurrent.ConcurrentHashMap<String,String>()
 val failedAttempts = mutableListOf<String>()
 private fun emitLiveBuyFail(ts:TokenState,sol:Double,reason:String,attemptId8198:String) { failedAttempts.add(attemptId8198) }
''' + reserve_caller.replace('private fun reserveLiveEntry9527(', 'fun reserveLiveEntry9527(', 1)
        .replace('private fun resolveLiveEntryAdmission9527(', 'fun resolveLiveEntryAdmission9527(', 1) + '\n}\n')
    write('TruthAdapters.kt', '''package com.lifecyclebot.engine.truth
class WalletHoldingRead8527
data class CanonicalTokenAmount(val raw:java.math.BigInteger,val scale:Int)
object LearningQuarantineGate6470 { fun releaseProvenBasis8308(p:String) = false }
object LockedEntryMetrics6634 { fun unlock6634(p:String,r:String) {} }
object LaunchSniper8748 { class DispatchRefused9043(val reason:String):IllegalStateException(reason) }
object LaneAttributionLedger6427 { fun recordEntry(p:String,l:String,strategy:String,profile:String) {} }
object PositionStateLedger6427 { fun registerOpen(m:String) {} }
object IdempotencyKeyStore6437 {
 enum class InsertResult { NEW, DUPLICATE }
 private val keys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
 fun checkAndReserve(k:String,m:String,r:String) = if(keys.add(k)) InsertResult.NEW else InsertResult.DUPLICATE
 fun markTerminal(k:String,r:String) {}
}
''')
    write('WalletExceptions.kt', '''package com.lifecyclebot.network
object SignedTxLedger8085 {
 val pending = mutableSetOf<String>()
 fun unresolvedAttempt8198(attemptId:String):String? = attemptId.takeIf(pending::contains)
}
class SolanaWallet {
 class SentButUnconfirmed7733(val signature:String,cause:Throwable):RuntimeException(cause)
 class OnChainFailed8085(val signature:String,reason:String):RuntimeException(reason)
 class TxExpiredProven8085(val signature:String,height:Long):RuntimeException()
 class SubmitRejected8085(reason:String):RuntimeException(reason)
}
''')
    baseline = (Path(__file__).parent / 'fixtures/entry_reservation_9527/Mirror9526.kt.inc').read_text()
    expected = 'eb594064919c02d38b97338ddc455acd8307ecf98d99ec02e21488e24e001f58'
    if digest(baseline) != expected:
        raise RuntimeError('Installed-9526 negative-control source changed')
    write('LegacyMirror9526.kt', baseline.replace('object ExecutorCanonicalMirror6442 {', 'object LegacyMirror9526 {', 1) + '}\n')
    write('Installed9526NegativeControl.kt', '''package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
class Installed9526NegativeControl {
 @Test fun failedQualityReservationIsAdoptedByLaterMoonshotWalletFill() {
  CanonicalPositionAuthority6441.resetForTest()
  val mint="PARK-frozen9526"
  assertTrue(LegacyMirror9526.mirrorBuyAttempt(mint,"PARK","QUALITY",0.05,0.0,false))
  val old=CanonicalPositionAuthority6441.pendingEntryPositions6461().single()
  val ticket=ExecutableOpenGate.ExecutionIntent("old-quality","candidate",7L,mint,"LIVE","QUALITY","BUY",true,1L,0.05,1L,"TEST")
  ExecutableOpenGate.executionTickets[ticket.attemptId]=ticket
  ExecutableOpenGate.activeExecutionIntents6519[mint]=ticket
  ExecutableOpenGate.releaseFailedBuy8475(ticket.attemptId,mint,"ENTRY_CHASE_CONSUMED_8329_QUALITY")
  assertNull(ExecutableOpenGate.executionTickets[ticket.attemptId])
  assertSame(old,CanonicalPositionAuthority6441.getPosition(old.positionId))
  assertFalse(LegacyMirror9526.mirrorBuyAttempt(mint,"PARK","MOONSHOT",0.05,0.0,false))
  assertEquals(CanonicalPositionAuthority6441.MutateResult.APPLIED,
    CanonicalPositionAuthority6441.promotePendingToOpen(old.positionId,BigInteger("5779099364"),0.052486,0.0,6,false,
      actualEntryPriceUsd=0.00052484789,actualEntryPriceSource="WALLET_PROOF_CONTROL"))
  assertEquals("QUALITY",CanonicalPositionAuthority6441.getPosition(old.positionId)?.lane)
  println("FROZEN_9526: failed QUALITY pending survived; later MOONSHOT fill promoted QUALITY (defect reproduced)")
 }
}
''')
    write('ActualReservationCallerTest.kt', '''package com.lifecyclebot.engine
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.truth.*
import org.junit.Assert.*
import org.junit.Test
class ActualReservationCallerTest {
 @Test fun terminalIsNamedWhileExactSealExistsButUnresolvedSignatureIsNotCalledFailed() {
  val mint = "fill-terminal-9563"
  val old = ExecutableOpenGate.ExecutionIntent("old-cashgen-9563","candidate",7L,mint,"LIVE","CASHGEN","BUY",true,1L,0.05,1L,"TEST")
  val pending = old.copy(attemptId="pending-cashgen-9563")
  val next = old.copy(attemptId="new-cashgen-9563", candidateVersion=8L)
  for (ticket in listOf(old,pending,next)) ExecutableOpenGate.executionTickets[ticket.attemptId]=ticket
  com.lifecyclebot.network.SignedTxLedger8085.pending.add(pending.attemptId)
  try {
   ExecutableOpenGate.releaseFailedBuy8475(old.attemptId,mint,"EDGE_CONSUMED")
   ExecutableOpenGate.releaseFailedBuy8475(old.attemptId,mint,"DUPLICATE")
   ExecutableOpenGate.releaseFailedBuy8475(pending.attemptId,mint,"SIGNATURE_PENDING")
   assertTrue(ToolkitSignalSheet.terminalized.contains(old.attemptId))
   assertFalse(ToolkitSignalSheet.terminalized.contains(pending.attemptId))
   assertSame(next,ExecutableOpenGate.executionTickets[next.attemptId])
  } finally {
   com.lifecyclebot.network.SignedTxLedger8085.pending.remove(pending.attemptId)
   ExecutableOpenGate.executionTickets.remove(next.attemptId)
  }
 }

 @Test fun capturedInFlightCannotCancelLaterResumeOfTheSameTicket() {
  CanonicalPositionAuthority6441.resetForTest()
  val mint="interleaved-caller9527"
  val token=TokenState(mint,"TEST")
  val ticket=ExecutableOpenGate.ExecutionIntent("interleaved-attempt","candidate",7L,mint,"LIVE","QUALITY","BUY",true,1L,0.05,1L,"TEST")
  val caller=ActualReservationCaller()
  ExecutableOpenGate.executionTickets[ticket.attemptId]=ticket
  val original=requireNotNull(caller.reserveLiveEntry9527(token,0.05,ticket))
  val duplicate=ExecutorCanonicalMirror6442.reserveLiveAttempt9527(mint,"TEST",ticket)
  assertSame(LiveEntryReservation9527.Admission.InFlight,duplicate)
  assertTrue(ExecutorCanonicalMirror6442.finishLiveAttempt9527(original,"UNSIGNED_DEFERRED"))
  val resumed=requireNotNull(caller.reserveLiveEntry9527(token,0.05,ticket))
  assertNotEquals(original.positionId,resumed.positionId)
  assertNull(caller.resolveLiveEntryAdmission9527(token,0.05,ticket,duplicate))
  assertTrue(caller.failedAttempts.isEmpty())
  assertSame(ticket,ExecutableOpenGate.executionTickets[ticket.attemptId])
  assertNotNull(CanonicalPositionAuthority6441.getPosition(resumed.positionId))
  ExecutorCanonicalMirror6442.finishLiveAttempt9527(resumed,"TEST_FINISHED")
 }
 @Test fun duplicateActiveCallbackDoesNotRevokeOriginalTicketButForeignFailureReleasesItsOwnTicket() {
  CanonicalPositionAuthority6441.resetForTest()
  val mint="actual-caller9527"
  val token=TokenState(mint,"TEST")
  val quality=ExecutableOpenGate.ExecutionIntent("caller-quality","candidate",7L,mint,"LIVE","QUALITY","BUY",true,1L,0.05,1L,"TEST")
  val caller=ActualReservationCaller()
  val first=requireNotNull(caller.reserveLiveEntry9527(token,0.05,quality))
  ExecutableOpenGate.executionTickets[quality.attemptId]=quality
  ExecutableOpenGate.activeExecutionIntents6519[mint]=quality
  assertNull(caller.reserveLiveEntry9527(token,0.05,quality))
  assertTrue(caller.lastLiveBuyStop8252[mint].orEmpty().startsWith("BUY_LEASE_DEFERRED_8496"))
  assertSame(quality,ExecutableOpenGate.executionTickets[quality.attemptId])
  assertTrue(caller.failedAttempts.isEmpty())
  val moonshot=quality.copy(attemptId="caller-moonshot",canonicalLane="MOONSHOT")
  ExecutableOpenGate.executionTickets[moonshot.attemptId]=moonshot
  assertNull(caller.reserveLiveEntry9527(token,0.05,moonshot))
  assertEquals(listOf(moonshot.attemptId),caller.failedAttempts)
  assertNull(ExecutableOpenGate.executionTickets[moonshot.attemptId])
  assertSame(quality,ExecutableOpenGate.executionTickets[quality.attemptId])
  assertEquals("QUALITY",CanonicalPositionAuthority6441.getPosition(first.positionId)?.lane)
  assertTrue(ExecutorCanonicalMirror6442.finishLiveAttempt9527(first,"UNSIGNED_TERMINAL"))
  val next=requireNotNull(caller.reserveLiveEntry9527(token,0.05,moonshot))
  assertNotEquals(first.positionId,next.positionId)
  assertEquals("MOONSHOT",CanonicalPositionAuthority6441.getPosition(next.positionId)?.lane)
  ExecutorCanonicalMirror6442.finishLiveAttempt9527(next,"TEST_FINISHED")
 }
}
''')
    test = root / 'lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate9527LiveEntryReservationTest.kt'
    files.append(test)
    hashes[str(test.relative_to(root))] = digest(test.read_text())
    jars = ['kotlin-compiler-embeddable-1.9.24.jar', 'kotlin-stdlib-1.9.24.jar', 'kotlin-script-runtime-1.9.24.jar',
            'kotlin-reflect-1.6.10.jar', 'kotlin-daemon-embeddable-1.9.24.jar', 'trove4j-1.0.20200330.jar',
            'annotations-13.0.jar', 'junit-4.13.2.jar', 'hamcrest-core-1.3.jar']
    missing = [name for name in jars if not (args.deps_dir / name).is_file()]
    if missing:
        parser.error('Missing compiler dependencies: ' + ', '.join(missing))
    classpath = os.pathsep.join(str(args.deps_dir / name) for name in jars)
    command = ['java', '-Xmx1024m', '-cp', classpath, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
               '-jvm-target', '17', '-no-stdlib', '-no-reflect', '-classpath', classpath,
               '-d', str(out / 'reservation-tests.jar')] + [str(path) for path in files]
    result = subprocess.run(command, text=True, capture_output=True)
    (out / 'compile.log').write_text(result.stdout + result.stderr)
    if result.returncode:
        print(result.stdout + result.stderr)
        return result.returncode
    run = subprocess.run(['java', '-cp', str(out / 'reservation-tests.jar') + os.pathsep + classpath,
                          'org.junit.runner.JUnitCore', 'com.lifecyclebot.engine.Installed9526NegativeControl',
                          'com.lifecyclebot.engine.ActualReservationCallerTest',
                          'com.lifecyclebot.engine.Aate9527LiveEntryReservationTest'], text=True, capture_output=True)
    (out / 'tests.log').write_text(run.stdout + run.stderr)
    (out / 'manifest.json').write_text(json.dumps({'scope': __doc__, 'baseline_commit': '10824997a',
        'baseline_mirror_sha256': expected, 'source_sha256': hashes,
        'canonical_method_sha256': [digest(method) for method in methods],
        'executor_reservation_caller_sha256': digest(reserve_caller), 'exit_code': run.returncode}, indent=2))
    print(run.stdout + run.stderr)
    print('Evidence:', out)
    return run.returncode


if __name__ == '__main__':
    raise SystemExit(main())
