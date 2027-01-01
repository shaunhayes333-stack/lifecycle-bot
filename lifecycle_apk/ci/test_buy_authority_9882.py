#!/usr/bin/env python3
"""Offline guard for production chart authority and actual bounded proof/read classes.

Only the market/tape and clock inputs are adapters: the production Note, priority
read predicate, signing boundary and old comparison are extracted verbatim. Full
Android tests exercise real tape/launch and CandidateAdmission, FDG, ticket code.
"""
import argparse
from pathlib import Path
import re
import subprocess
import tempfile

apk = Path(__file__).resolve().parents[1]
truth = apk / "app/src/main/kotlin/com/lifecyclebot/engine/truth"
tests = apk / "app/src/test/kotlin/com/lifecyclebot/engine"
src = (truth / "ChartDirection9607.kt").read_text()


def block(start, end):
    return src[src.index(start):src.index(end, src.index(start))]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--deps-dir", required=True, type=Path)
    deps = parser.parse_args().deps_dir
    cp = ":".join(str(p) for p in deps.glob("*.jar"))
    constants = []
    for n in ("EARLY_REASON_9751", "REASON_9607", "NO_BUYERS_REASON_9735",
              "RED_REASON_9607", "HIGH_REASON_9607", "TOP_REASON_9735",
              "SELLERS_REASON_9735", "TURN_WAIT_9750", "QUIET_REASON_9771", "THIN_AT_TOP_REASON_9852", "SAME_RUN_REASON_9744", "UNREAD_REASON_10001", "CORE_THIN_YOUNG_TOP_REASON_10008", "SHITCOIN_TOO_YOUNG_REASON_10012", "THIN_TOP_REASON_10015"):
        constants.append(re.search(r"(?m)^\s*(?:internal )?const val " + n + r" = [^\n]+", src).group())
    with tempfile.TemporaryDirectory(prefix="aate-buy-9882-") as td:
        wd = Path(td)
        # Fixture transport has no wallet/RPC; a signed request can only yield the
        # supplied observation, never create a trade. Test actual boundary logic.
        (wd/"Chart.kt").write_text("""
package com.lifecyclebot.engine.truth
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
data class TokenState(val mint: String)
object CoinLife9603 {
  class Position(val share: Double)
  fun position9603(m: String, n: Long) = Position(.98)
}
object TradeTape8100 {
  fun onTape9737(m: String, callback: (String)->Unit) { callback(m) }
}
object ChartDirection9607 {
""" + "\n".join(constants) + """
    var supplied: String? = null
    var seen = false   // V5.0.9884: were the coin's own trades seen in the window
    var reclaim = false   // V5.0.9891 (R930): did the coin's own buyers reclaim in the wave
    var buys = 0   // V5.0.9952 (R954): buys in the coin's read wave
    class WaveStub(val observedSol9878: Boolean, val buys: Int)
    class Wave9735(val buys: Int, val buySol: Double = 1.0)   // V5.0.9971: waveBought9952 reads the SOL bought too
    private val absentTape = Wave9735(0)
    private val failedTape = Wave9735(0)
    private fun waveBought9952(w: WaveStub) = w.buys > 0
    private fun reclaims9816(w: WaveStub) = reclaim
    private val notes = mutableMapOf<String, Note>()
    internal const val SIGN_NOTE_MS_9891 = 60_000L
    private fun waveOf9735(q: String, now: Long, flowMs: Long, share: Double) = WaveStub(seen, buys)
    private const val OLDER_FLOW_MS_9735 = 1L
    private const val LAUNCH_FLOW_MS_9735 = 1L
    private fun noteAtTop9805(w: String?) {}
    var early: String? = null
    private val cleared = mutableMapOf<String, Long>()
    private val partHistory9769 = mutableMapOf<String, Long>()
    private val signedReading9762 = ConcurrentHashMap<String, AtomicLong>()
    var askBuying9769: ((String) -> Boolean)? = null
    var hold = false   // V5.0.10002 (R414): is the unread coin still inside its read grace
    private fun holdUnread10001(m: String, n: Long) = hold
    private fun olderFlow(ts: TokenState, now: Long) = true
    private fun launchHour9744(ts: TokenState, now: Long) = false
    private fun earlyOf9751(ts: TokenState, now: Long) = early
    private fun ownBuyers9826(w: String, mint: String, now: Long) = w
    private fun ownBuyers9826(w: WaveStub, mint: String, now: Long) = w
    private fun signingWait9750(q: String, now: Long, older: Boolean, launch: Boolean,
        share: Double, clearedAgo: Long, completeLaunchHistory: Boolean, ownBuyers: (String)->String): String? {
        ownBuyers(q)
        return supplied
    }
""" + block("    internal fun demandBeforeSigning(", "    // ── V5.0.9744") +
        block("    internal class Note(", "    /** Only a live") +
        block("    internal fun prioritizeFlowRead9874(", "    // V5.0.9762") +
        block("    internal fun executionWait9884(", "    /**\n     * Pure (R930): were the coin's own trades seen") +
        re.search(r"(?m)^    internal fun executionChartWait9882\(.*$", src).group() + "\n}")
        (wd/"Boundary.kt").write_text("""
package com.lifecyclebot.engine.truth
import org.junit.Assert.*
import org.junit.Test
class ChartAuthority9882Test {
 @Test fun formerVetoesCannotBindAtEitherBoundary() {
   val c = ChartDirection9607
   for (r in listOf(null,c.NO_BUYERS_REASON_9735,c.HIGH_REASON_9607,
     c.TOP_REASON_9735,c.SELLERS_REASON_9735,c.TURN_WAIT_9750,c.QUIET_REASON_9771,c.THIN_AT_TOP_REASON_9852)) {
     c.supplied = r
     assertNull(r,ChartDirection9607.Note(1000L,"read",r,.98).wait)
     assertNull(r,c.demandBeforeSigning(TokenState("mint"),1000L))
   }
   // V5.0.9905 (R933): a fall read on the coin's price, its trades unheard, cannot show a reclaim and waits at both doors
   c.supplied = c.RED_REASON_9607
   try {
     assertEquals(c.RED_REASON_9607,ChartDirection9607.Note(1000L,"read",c.RED_REASON_9607,.98).wait)
     assertEquals(c.RED_REASON_9607,c.demandBeforeSigning(TokenState("mint"),1000L))
     c.reclaim = true
     assertNull(c.demandBeforeSigning(TokenState("mint"),1000L))
   } finally { c.reclaim = false; c.supplied = null }
 }
 @Test fun seenTradesBindOnlyAWaveNobodyBoughtNeverTheTop9952() {
   val c = ChartDirection9607
   c.seen = true
   try {
     // V5.0.9952 (R954): 5.0.9793's rule; a read wave with no buy waits (94gHQf, C44Mhq) at both doors
     for (r in listOf(c.NO_BUYERS_REASON_9735,c.QUIET_REASON_9771)) {
       c.supplied = r; c.buys = 0
       assertEquals(r,r,ChartDirection9607.Note(1000L,"read",r,.98,false,true,false).wait)
       assertEquals(r,r,c.demandBeforeSigning(TokenState("mint"),1000L))
       c.buys = 1   // one buyer passes (CM8HcX49)
       assertNull(r,ChartDirection9607.Note(1000L,"read",r,.98,false,true,true).wait)
       assertNull(r,c.demandBeforeSigning(TokenState("mint"),1000L))
     }
     // R311 kept: at its own high, a wave under the coin's own pace waits (SPEED, UMBERFINCH)
     c.supplied = c.THIN_AT_TOP_REASON_9852; c.buys = 4
     assertEquals(c.THIN_AT_TOP_REASON_9852,ChartDirection9607.Note(1000L,"read",c.THIN_AT_TOP_REASON_9852,.98,false,true,true).wait)
     assertEquals(c.THIN_AT_TOP_REASON_9852,c.demandBeforeSigning(TokenState("mint"),1000L))
     assertEquals(c.THIN_AT_TOP_REASON_9852,c.executionChartWait9882(c.THIN_AT_TOP_REASON_9852))
     // at its top, stalled at its high, the fresh turn, the same run: records, never a wait (3fX1NG, FZaB3k, 6Hk8DB)
     for (r in listOf(c.HIGH_REASON_9607,c.TOP_REASON_9735,c.TURN_WAIT_9750,c.SAME_RUN_REASON_9744)) {
       c.supplied = r; c.buys = 0
       assertNull(r,ChartDirection9607.Note(1000L,"read",r,.98,false,true,false).wait)
       assertNull(r,c.demandBeforeSigning(TokenState("mint"),1000L))
     }
     assertEquals(c.RED_REASON_9607,c.executionChartWait9882(c.RED_REASON_9607))   // V5.0.9905 (R933): a held fall reaches the admission
     assertNull(c.executionChartWait9882("CHART_RED_60S_9607"))
     assertNull(c.executionChartWait9882(c.SAME_RUN_REASON_9744))
     assertNull(c.executionChartWait9882(c.TOP_REASON_9735))
     // R933: a fall waits on a seen tape unless the coin's own buyers reclaim; colour alone never waits
     c.supplied = c.RED_REASON_9607
     assertEquals(c.RED_REASON_9607,ChartDirection9607.Note(1000L,"read",c.RED_REASON_9607,.98,false,true).wait)
     assertEquals(c.RED_REASON_9607,c.demandBeforeSigning(TokenState("mint"),1000L))
     c.reclaim = true
     assertNull(ChartDirection9607.Note(1000L,"read",c.RED_REASON_9607,.98,true,true).wait)
     assertNull(c.demandBeforeSigning(TokenState("mint"),1000L))
     // sellers ahead is never a wait (613w3AVZ, a dip)
     c.supplied = c.SELLERS_REASON_9735
     assertNull(ChartDirection9607.Note(1000L,"read",c.SELLERS_REASON_9735,.98,false,true).wait)
   } finally { c.seen = false; c.reclaim = false; c.supplied = null; c.buys = 0 }
 }
 @Test fun anUnreadCoinWaitsOnlyWhileItsTradesAreFetched10002() {
   // V5.0.10002 (R414): unread, a no-buyers read waits inside its read grace at both doors, and is bought after it
   val c = ChartDirection9607
   c.supplied = c.NO_BUYERS_REASON_9735; c.hold = true
   try {
     assertEquals(c.UNREAD_REASON_10001,ChartDirection9607.Note(1000L,"read",c.NO_BUYERS_REASON_9735,.98,false,false,true,true).wait)
     assertEquals(c.UNREAD_REASON_10001,c.demandBeforeSigning(TokenState("mint"),1000L))
     assertEquals(c.UNREAD_REASON_10001,c.executionChartWait9882(c.UNREAD_REASON_10001))
     c.supplied = c.SELLERS_REASON_9735
     assertNull("a record is never held",c.demandBeforeSigning(TokenState("mint"),1000L))
     c.supplied = c.NO_BUYERS_REASON_9735; c.hold = false
     assertNull(c.demandBeforeSigning(TokenState("mint"),1000L))
     assertNull(ChartDirection9607.Note(1000L,"read",c.NO_BUYERS_REASON_9735,.98,false,false,true,false).wait)
   } finally { c.hold = false; c.supplied = null }
 }
 @Test fun launchProbationStillBindsAndClearsAtBothBoundaries() {
   val c = ChartDirection9607
   c.supplied = c.NO_BUYERS_REASON_9735
   c.early = c.EARLY_REASON_9751
   try {
     assertEquals(c.EARLY_REASON_9751,ChartDirection9607.Note(1000L,"early",c.EARLY_REASON_9751).wait)
     assertEquals(c.EARLY_REASON_9751,c.demandBeforeSigning(TokenState("mint"),1000L))
   } finally { c.early = null }
   assertNull(c.demandBeforeSigning(TokenState("mint"),1000L))
 }
}
""")
        jar = wd/"tests.jar"
        subprocess.run(["java", "-cp", cp, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-classpath", cp, "-d", str(jar),
                        str(wd/"Chart.kt"), str(wd/"Boundary.kt"),
                        str(truth/"HolderReadQueue9882.kt"), str(truth/"BuyTradeReads9760.kt"),
                        str(tests/"Aate9882ProofQueueAndFlowTest.kt"),
                        str(tests/"Aate9874QualifiedFlowReadTest.kt")], check=True)
        subprocess.run(["java", "-cp", str(jar)+":"+cp, "org.junit.runner.JUnitCore",
                        "com.lifecyclebot.engine.truth.ChartAuthority9882Test",
                        "com.lifecyclebot.engine.Aate9882ProofQueueAndFlowTest",
                        "com.lifecyclebot.engine.Aate9874QualifiedFlowReadTest"], check=True)


if __name__ == "__main__":
    main()
