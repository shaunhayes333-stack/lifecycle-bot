#!/usr/bin/env python3
"""Run the real LP request, executor and cleanup with a paused offline account reader."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

SOURCE = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/com/lifecyclebot/engine/truth/PoolLock8895.kt"


def fixture(body):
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
    private fun trim8895(nowMs: Long) { check(lastAsk.size <= 38) }
    private val initialReads = CountDownLatch(4)
    private val release = Semaphore(0)
    private val seen = ConcurrentLinkedQueue<String>()
    private fun read8895(mint: String, pool: String) {
        seen.add("$mint|$pool")
        initialReads.countDown()
        release.acquire()
        if (pool == "p2") error("controlled read failure")
    }

    private fun drained() {
        val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (inFlight.isNotEmpty() && System.nanoTime() < limit) Thread.sleep(1)
        check(inFlight.isEmpty())
    }

    @JvmStatic fun main(args: Array<String>) {
        try {
            repeat(36) { request8895("a", "p$it", 1000L) }
            check(exec.poolSize == 4 && exec.queue.size == 32 && inFlight.size == 36)
            request8895("a", "p0", 1001L)
            request8895("a", "p1", 45000L) // already in flight beyond cooldown
            request8895("a", "a", 1001L)
            unsupportedByPool["other"] = "unrelated"
            request8895("b", "other", 1001L)
            check(constructed == 36 && queueDropped9408.get() == 0L)
            // The queue is full: the pool being judged now is taken, the one that has waited longest leaves.
            repeat(13772) { request8895("b", "now", 1000L + it) }
            println("saturated queue job constructions = " + (constructed - 36))
            check(constructed - 36 == 1) // the 13,771 repeats of a waiting pool allocate nothing
            check(queueDropped9408.get() == 1L && exec.queue.size == 32 && inFlight.size == 36)
            check(inFlight.containsKey("now") && !inFlight.containsKey("p4") && !lastAsk.containsKey("p4"))
            val owners = inFlight.toMap()
            requestRead9408("b", "report", 1001L, reportOnly = true)
            check(queueDropped9408.get() == 2L && exec.queue.size == 32)
            check(inFlight == owners && !lastAsk.containsKey("report"))
            // poolSize includes workers that have not entered read8895 yet. Make the first four
            // observable before releasing one, so index 4 really is the first queued job.
            check(initialReads.await(10, TimeUnit.SECONDS))
            check(seen.sorted() == listOf("a|p0", "a|p1", "a|p2", "a|p3"))
            release.release()
            val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (seen.size < 5 && System.nanoTime() < limit) Thread.sleep(1)
            check(seen.size == 5)
            check(seen.toList()[4] == "b|now") // newest first: read before every pool that was already waiting
            release.release(1_000)
            drained()
            request8895("a", "p2", 15999L) // failed read keeps the cooldown
            request8895(" a ", " p4 ", 16000L) // the displaced pool may ask again at once
            drained()
            val expected = (0..35).map { "a|p$it" } + "b|now"
            check(seen.sorted() == expected.sorted())
            check(lastAsk["p4"] == 16000L && lastAsk["p2"] == 1000L)
            println("LP queue passed. Four readers, 32 waiting, newest first, oldest displaced and free to ask again, no duplicate or retained reservation.")
        } finally {
            release.release(1_000)
            exec.shutdownNow()
            check(exec.awaitTermination(10, TimeUnit.SECONDS))
        }
    }
}
"""
    marker = "val askedAt: Long, var reportOnly: Boolean) : Runnable {"
    if fixture_body.count(marker) != 1:
        raise ValueError("Expected exactly one lock request constructor")
    return fixture_body.replace(marker, marker + "\n        init { constructed++ }")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--deps-dir", required=True, type=Path)
    args = parser.parse_args()
    deps = args.deps_dir.resolve()
    run(deps, SOURCE.read_bytes())


def run(deps, source):
    print("LP queue source SHA256", hashlib.sha256(source).hexdigest(), flush=True)
    with tempfile.TemporaryDirectory(prefix="pool-9644-") as folder:
        kt = Path(folder) / "Queue9644.kt"
        jar = kt.with_suffix(".jar")
        kt.write_text(fixture(source.decode()))
        cp = str(deps / "kotlin-stdlib-1.9.24.jar")
        subprocess.run(["java", "-Xmx512m", "-cp", str(deps / "*"),
                        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                        "-nowarn", "-jvm-target", "17", "-classpath", cp, "-d", str(jar), str(kt),
                        str(SOURCE.parents[2] / "util/IdleThreads9728.kt")], check=True)
        subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp, "Queue9644"], check=True, timeout=60)


if __name__ == "__main__":
    main()
