#!/usr/bin/env python3
"""Run the real LP request, executor and cleanup with a paused offline account reader."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/com/lifecyclebot/engine/truth/PoolLock8895.kt"


def fixture(body, reference=False):
    def section(start, end):
        i = body.index(start)
        return body[i:body.index(end, i)]

    fixture_body = """import java.util.concurrent.*
import java.util.concurrent.atomic.*
object Queue9644 {
    private var constructed = 0
""" + section("    private const val REREAD_MS_8895", "    private const val OTHER_RETRY_MS_8895") + next(
        line for line in body.splitlines(True) if "private const val OTHER_RETRY_MS_8895 =" in line
    ) + section("    private val otherVenue =", "    fun unsupportedProgram9290(") + section(
        "    private fun askable(", "    private fun read8895("
    ) + section("    private val exec: java.util.concurrent.ThreadPoolExecutor", "    private val http: OkHttpClient") + """
    // No cache approaches its eviction threshold in the fixture.
    private fun trim8895(nowMs: Long) { check(lastAsk.size <= 35) }
    private val release = CountDownLatch(1)
    private val seen = ConcurrentLinkedQueue<String>()
    private fun read8895(mint: String, pool: String) {
        seen.add("$mint|$pool")
        release.await()
        if (pool == "p2") error("controlled read failure")
    }

    private fun drained() {
        val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (inFlight.isNotEmpty() && System.nanoTime() < limit) Thread.sleep(1)
        check(inFlight.isEmpty())
    }

    @JvmStatic fun main(args: Array<String>) {
        try {
            repeat(34) { request8895("a", "p$it", 1000L) }
            check(exec.poolSize == 2 && exec.queue.size == 32 && inFlight.size == 34)
            request8895("a", "p0", 1001L)
            request8895("a", "p1", 45000L) // already in flight beyond cooldown
            request8895("a", "a", 1001L)
            unsupportedByPool["other"] = "unrelated"
            request8895("b", "other", 1001L)
            repeat(13772) { request8895("b", "rejected", 1000L + it) }
            check(queueDropped9408.get() == 13772L)
            // This fixture has a single producer. Exactly 34 jobs belong to accepted requests.
            println("saturated queue job constructions = " + (constructed - 34))
            check(constructed - 34 == __EXPECTED_JOBS__)
            check(inFlight.size == 34 && lastAsk.size == 34)
            check("rejected" !in inFlight && !lastAsk.containsKey("rejected"))
            release.countDown()
            drained()
            request8895("a", "p2", 16000L) // failed read keeps the cooldown
            request8895(" b ", " rejected ", 16000L) // rejected read does not
            drained()
            val expected = (0..33).map { "a|p$it" } + "b|rejected"
            check(seen.sorted() == expected.sorted())
            check(lastAsk["rejected"] == 16000L && lastAsk["p2"] == 1000L)
            check(queueDropped9408.get() == 13772L)
            println("LP queue 9644 passed. Two workers, 32 waiting, 13772 drops, one retry, no duplicate or retained reservation.")
        } finally {
            release.countDown()
            exec.shutdownNow()
            check(exec.awaitTermination(10, TimeUnit.SECONDS))
        }
    }
}
"""
    marker = "val askedAt: Long) : Runnable {"
    if fixture_body.count(marker) != 1:
        raise ValueError("Expected exactly one lock request constructor")
    return fixture_body.replace(marker, marker + "\n        init { constructed++ }").replace(
        "__EXPECTED_JOBS__", "13772" if reference else "0"
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--deps-dir", required=True, type=Path)
    parser.add_argument("--compare-9644", action="store_true")
    args = parser.parse_args()
    deps = args.deps_dir.resolve()
    if args.compare_9644:
        repo = Path(__file__).resolve().parents[2]
        prior = subprocess.check_output(["git", "show", f"0bf026832:{SOURCE.relative_to(repo)}"], cwd=repo)
        run(deps, prior, reference=True)
    run(deps, SOURCE.read_bytes(), reference=False)


def run(deps, source, reference):
    print("Reference 0bf026832" if reference else "Candidate", flush=True)
    print("LP queue source SHA256", hashlib.sha256(source).hexdigest(), flush=True)
    with tempfile.TemporaryDirectory(prefix="pool-9644-") as folder:
        kt = Path(folder) / "Queue9644.kt"
        jar = kt.with_suffix(".jar")
        kt.write_text(fixture(source.decode(), reference))
        cp = str(deps / "kotlin-stdlib-1.9.24.jar")
        subprocess.run(["java", "-Xmx512m", "-cp", str(deps / "*"),
                        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                        "-nowarn", "-jvm-target", "17", "-classpath", cp, "-d", str(jar), str(kt)], check=True)
        subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp, "Queue9644"], check=True, timeout=60)


if __name__ == "__main__":
    main()
