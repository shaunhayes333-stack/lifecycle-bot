#!/usr/bin/env python3
"""Execute the actual FDG producer with controlled external signal reads.

This JVM check is separate from Android ART, startup and upgrade acceptance.
"""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile

ADAPTERS = r'''
package com.lifecyclebot.data
data class Candle(val priceUsd: Double)
data class TokenState(val mint: String = "fixture", val symbol: String = "FIX",
    val name: String = "Fixture", val lastLiquidityUsd: Double = 6000.0,
    val history: List<Candle> = listOf(Candle(1.0), Candle(1.1)))
data class CandidateDecision(val aiConfidence: Double = 80.0)
'''

SIGNALS = r'''
package com.lifecyclebot.engine
import com.lifecyclebot.data.TokenState
object TokenWinMemory {
    var calls = 0
    var failure: Throwable? = null
    fun patternScoreForToken(name: String, symbol: String): Double? {
        calls++; failure?.let { throw it }; return 70.0
    }
}
object OrthogonalSignals {
    data class Assessment(val compositeScore: Double, val agreementRatio: Double,
        val signals: Map<String, Double> = mapOf("one" to 1.0, "two" to 2.0))
    var next = Assessment(21.0, 0.8)
    var calls = 0
    var failure: Throwable? = null
    var pattern: Double? = null
    var narrative: Double? = null
    var liquidity: Double? = null
    var returns: List<Double> = emptyList()
    fun collectSignals(ts: TokenState, momentumScore: Double?, liquidityScore: Double?,
        whaleSignal: Double?, timeScore: Double?, narrativeScore: Double?, patternMatchScore: Double?,
        marketRegimeScore: Double?, topHolderPcts: List<Double>, tokenReturns: List<Double>,
        marketReturns: List<Double>): Assessment {
        calls++; failure?.let { throw it }
        pattern = patternMatchScore; narrative = narrativeScore; liquidity = liquidityScore
        returns = tokenReturns
        return next
    }
}
'''

HARNESS = r'''
    private class FailOnceList<T> : ArrayList<T>() {
        private var failNext = true
        override fun add(element: T): Boolean {
            if (failNext) { failNext = false; throw IllegalStateException("receipt failed") }
            return super.add(element)
        }
    }
    fun test() {
        var cases = 0
        fun run(blocked: Boolean = false, tags: MutableList<String> = mutableListOf(),
            checks: MutableList<GateCheck> = mutableListOf()): OrthogonalResult9505 =
            collectOrthogonal9505(TokenState(), CandidateDecision(), 90.0, 5, blocked, tags, checks)
        fun reset() {
            OrthogonalSignals.calls = 0; OrthogonalSignals.failure = null
            OrthogonalSignals.next = OrthogonalSignals.Assessment(21.0, 0.8)
            TokenWinMemory.calls = 0; TokenWinMemory.failure = null
        }
        reset()
        val skippedTags = mutableListOf<String>(); val skippedChecks = mutableListOf<GateCheck>()
        check(run(true, skippedTags, skippedChecks) == OrthogonalResult9505(0, null, null))
        check(OrthogonalSignals.calls == 0 && TokenWinMemory.calls == 0)
        check(skippedTags.isEmpty() && skippedChecks.isEmpty()); cases++
        for ((score, agreement, bonus) in listOf(Triple(21.0, 0.8, 5), Triple(-21.0, 0.8, -5),
            Triple(20.0, 0.8, 0), Triple(-20.0, 0.8, 0), Triple(21.0, 0.79, 0),
            Triple(20.0, 0.49, -2), Triple(20.0, 0.5, 0))) {
            reset(); OrthogonalSignals.next = OrthogonalSignals.Assessment(score, agreement)
            val tags = mutableListOf<String>(); val checks = mutableListOf<GateCheck>()
            check(run(tags = tags, checks = checks) == OrthogonalResult9505(bonus, agreement, score))
            check(checks.size == 1 && checks.single().name == "orthogonal" && checks.single().passed)
            check(tags == buildList {
                if (bonus != 0) add("orthogonal:$bonus")
                if (agreement >= 0.8) add("signal_consensus")
            })
            check(OrthogonalSignals.calls == 1 && TokenWinMemory.calls == 1)
            check(OrthogonalSignals.narrative == 100.0 && OrthogonalSignals.liquidity == 70.0)
            check(OrthogonalSignals.returns.size == 1 && kotlin.math.abs(OrthogonalSignals.returns.single()-10.0) < 1e-9)
            cases++
        }
        reset(); OrthogonalSignals.failure = IllegalArgumentException("source failed")
        val sourceFailure = mutableListOf<GateCheck>()
        check(run(checks = sourceFailure) == OrthogonalResult9505(0, null, null))
        check(sourceFailure.single().reason == "skipped (error: source failed)"); cases++
        reset(); val failedCheck = FailOnceList<GateCheck>(); val afterCheckTags = mutableListOf<String>()
        check(run(tags = afterCheckTags, checks = failedCheck) == OrthogonalResult9505(5, 0.8, 21.0))
        check(failedCheck.single().reason == "skipped (error: receipt failed)")
        check(afterCheckTags.isEmpty()); cases++
        reset(); val failedTag = FailOnceList<String>(); val afterTagChecks = mutableListOf<GateCheck>()
        check(run(tags = failedTag, checks = afterTagChecks) == OrthogonalResult9505(5, 0.8, 21.0))
        check(afterTagChecks.size == 2 && afterTagChecks.last().reason == "skipped (error: receipt failed)")
        check(failedTag.isEmpty()); cases++
        reset(); TokenWinMemory.failure = AssertionError("pattern unavailable")
        check(run() == OrthogonalResult9505(5, 0.8, 21.0))
        check(OrthogonalSignals.pattern == null); cases++
        reset(); OrthogonalSignals.failure = AssertionError("fatal source")
        var propagated = false
        try { run() } catch (e: AssertionError) { propagated = e.message == "fatal source" }
        check(propagated); cases++
        println("FDG orthogonal producer: $cases controlled cases passed (actual production body)")
    }
}
fun main() = ProducerFixture9505.test()
'''

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", default=os.environ.get(
        "CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24"))
    deps = Path(parser.parse_args().deps_dir)
    for name in ("kotlin-compiler-embeddable-1.9.24.jar", "kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar"):
        if not (deps / name).is_file():
            raise SystemExit(f"Missing {name}; run cortex-jvm dependency setup or pass --deps-dir")
    source = (Path(__file__).resolve().parents[1] /
              "app/src/main/kotlin/com/lifecyclebot/engine/FinalDecisionGate.kt").read_text()
    begin = source.index("    private data class OrthogonalResult9505(")
    end = source.index("    /**\n     * 9505: Keep the existing evidence sizing sequence", begin)
    fixture = ("package com.lifecyclebot.engine\nimport com.lifecyclebot.data.*\n"
               "object ProducerFixture9505 {\n"
               "    data class GateCheck(val name: String, val passed: Boolean, val reason: String?)\n" +
               source[begin:end] + HARNESS)
    with tempfile.TemporaryDirectory(prefix="aate-fdg-9505-") as tmp:
        work = Path(tmp)
        for name, content in (("Models.kt", ADAPTERS), ("Signals.kt", SIGNALS), ("Producer.kt", fixture)):
            (work / name).write_text(content)
        cp = os.pathsep.join(str(deps / n) for n in ("kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar"))
        jar = work / "producer.jar"
        subprocess.run(["java", "-Xmx768m", "-cp", str(deps / "*"),
                        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-jvm-target", "17", "-no-stdlib",
                        "-no-reflect", "-nowarn", "-classpath", cp, "-d", str(jar),
                        *(str(work / n) for n in ("Models.kt", "Signals.kt", "Producer.kt"))], check=True)
        subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp,
                        "com.lifecyclebot.engine.ProducerKt"], check=True)

if __name__ == "__main__":
    main()
