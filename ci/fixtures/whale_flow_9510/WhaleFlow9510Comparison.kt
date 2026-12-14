package com.lifecyclebot.engine

import java.lang.management.ManagementFactory
import java.util.ArrayDeque
import java.util.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*

/** Executes both complete production owners. Only the prior object's name differs. */
object WhaleFlow9510Comparison {
    private data class Print(val at: Long, val wallet: String, val sol: Double, val buy: Boolean)
    private val now = 1_000_000L
    private val candidateTape = WhaleDetector.javaClass.getDeclaredField("launchTrades7401").apply { isAccessible = true }
    private val priorTape = FrozenWhaleDetector9509.javaClass.getDeclaredField("launchTrades7401").apply { isAccessible = true }
    @Volatile private var sink: Any? = null

    @Suppress("UNCHECKED_CAST")
    private fun install(mint: String, rows: List<Print>) {
        (candidateTape.get(WhaleDetector) as MutableMap<String, ArrayDeque<WhaleDetector.LaunchTrade>>)[mint] =
            ArrayDeque(rows.map { WhaleDetector.LaunchTrade(it.at, it.wallet, it.sol, it.buy) })
        (priorTape.get(FrozenWhaleDetector9509) as MutableMap<String, ArrayDeque<FrozenWhaleDetector9509.LaunchTrade>>)[mint] =
            ArrayDeque(rows.map { FrozenWhaleDetector9509.LaunchTrade(it.at, it.wallet, it.sol, it.buy) })
    }

    private fun compare(mint: String, dev: String?, at: Long) {
        val before = FrozenWhaleDetector9509.launchFlow7401(mint, dev, at)
        val after = WhaleDetector.launchFlow7401(mint, dev, at)
        // Includes every count, both booleans, all floating fields, and the private source clock.
        assertEquals(before.toString(), after.toString())
        // Compare exact IEEE bits (including signed zero), canonicalizing only NaN
        // payload/sign: deliberately injected invalid rows can produce arithmetic NaNs.
        assertArrayEquals(doubleArrayOf(before.buySol60s, before.sellSol60s, before.buySharePct,
            before.largestBuyerSharePct60s, before.top3BuyerSharePct60s).map { it.toBits() }.toLongArray(),
            doubleArrayOf(after.buySol60s, after.sellSol60s, after.buySharePct,
                after.largestBuyerSharePct60s, after.top3BuyerSharePct60s).map { it.toBits() }.toLongArray())
        for (clock in listOf(at - 1L, at, at + 1L, at + 60_000L, at + 60_001L))
            assertEquals(before.countsObserved9047(clock), after.countsObserved9047(clock))
    }

    private fun parity(): Int {
        val random = Random(9510)
        val ages = longArrayOf(-1, 0, 1, 14_999, 15_000, 15_001, 29_999, 30_000, 30_001,
            59_999, 60_000, 60_001, 89_999, 90_000, 90_001, now, now + 1)
        val values = doubleArrayOf(0.0, -0.0, 0.01, 0.5, 1.0, 10.0, Double.MIN_VALUE,
            1.0e-200, 1.0e100, 1.0e308, -0.01, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN)
        val wallets = listOf("", " ", "\t", "creator", "a", "b", "c", "d", "Aa", "BB", "user-1", "user-2")
        var comparisons = 0
        for (case in 0 until 3_000) {
            val n = when (case % 9) { 0 -> 0; 1 -> 1; 2 -> 2; 3 -> 3; 4 -> 4; 5 -> 16; 6 -> 64; 7 -> 512; else -> random.nextInt(513) }
            val rows = List(n) { index -> Print(now - ages[random.nextInt(ages.size)],
                if (case % 7 == 0) "unique-$index" else wallets[random.nextInt(wallets.size)],
                values[random.nextInt(values.size)], random.nextBoolean()) }
            val mint = "parity-$case"
            install(mint, rows)
            val dev = when (case % 4) { 0 -> null; 1 -> ""; 2 -> "creator"; else -> "other" }
            for (at in longArrayOf(now, now + 1L, now + 15_000L, now - 1L)) {
                compare(mint, dev, at)
                comparisons++
            }
            WhaleDetector.clearToken(mint)
            FrozenWhaleDetector9509.clearToken(mint)
        }
        // Ingestion itself still rejects missing/invalid SOL and retains the same 512 newest prints.
        val mint = "public-ingestion"
        val publicValues = doubleArrayOf(-1.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY, .001, .5, 2.0)
        repeat(1_200) { index ->
            val value = publicValues[index % publicValues.size]
            val wallet = wallets[index % wallets.size]
            val at = now - 1_200L + index
            WhaleDetector.recordLaunchOnly8190(mint, wallet, value, index % 3 != 0, at)
            FrozenWhaleDetector9509.recordLaunchOnly8190(mint, wallet, value, index % 3 != 0, at)
            if (index % 13 == 0) { compare(mint, "creator", now); comparisons++ }
        }
        compare(mint, "creator", now + 90_001L)
        comparisons++
        WhaleDetector.clearToken(mint)
        FrozenWhaleDetector9509.clearToken(mint)
        return comparisons
    }

    private data class Measurement(val bytes: Long, val cpu: Long, val wall: Long)
    private fun measured(n: Int, read: () -> Any): Measurement {
        val thread = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        check(thread.isThreadAllocatedMemorySupported)
        thread.isThreadAllocatedMemoryEnabled = true
        thread.isThreadCpuTimeEnabled = true
        val id = Thread.currentThread().id
        val bytes = thread.getThreadAllocatedBytes(id)
        val cpu = thread.currentThreadCpuTime
        val wall = System.nanoTime()
        repeat(n) { sink = read() }
        return Measurement((thread.getThreadAllocatedBytes(id) - bytes) / n,
            (thread.currentThreadCpuTime - cpu) / n, (System.nanoTime() - wall) / n)
    }

    private fun benchmark(): JSONArray {
        val output = JSONArray()
        val scenarios = listOf("64_REPEATED", "512_REPEATED", "512_UNIQUE", "512_WALLETLESS", "512_AGED_MIX")
        for (name in scenarios) {
            val n = if (name.startsWith("64_")) 64 else 512
            val rows = List(n) { i -> Print(now - when (name) {
                "512_AGED_MIX" -> (i * 199L) % 90_001L
                else -> i * 17L
            }, when (name) {
                "512_UNIQUE" -> "wallet-$i"
                "512_WALLETLESS" -> if (i % 2 == 0) "" else " "
                else -> "wallet-${i % 16}"
            }, .01 + i % 37 * .001, i % 5 != 0) }
            install(name, rows)
            repeat(3_000) {
                sink = FrozenWhaleDetector9509.launchFlow7401(name, "creator", now)
                sink = WhaleDetector.launchFlow7401(name, "creator", now)
            }
            compare(name, "creator", now)
            val before = ArrayList<Measurement>()
            val after = ArrayList<Measurement>()
            repeat(7) { round ->
                if (round % 2 == 0) {
                    before += measured(1_000) { FrozenWhaleDetector9509.launchFlow7401(name, "creator", now) }
                    after += measured(1_000) { WhaleDetector.launchFlow7401(name, "creator", now) }
                } else {
                    after += measured(1_000) { WhaleDetector.launchFlow7401(name, "creator", now) }
                    before += measured(1_000) { FrozenWhaleDetector9509.launchFlow7401(name, "creator", now) }
                }
            }
            fun median(xs: List<Measurement>, f: (Measurement) -> Long) = xs.map(f).sorted()[xs.size / 2]
            val oldBytes = median(before) { it.bytes }
            val newBytes = median(after) { it.bytes }
            check(newBytes < oldBytes) { "Allocation did not improve for $name: $oldBytes -> $newBytes" }
            output.put(JSONObject().put("scenario", name).put("rows", n)
                .put("parent_bytes_per_read", oldBytes).put("candidate_bytes_per_read", newBytes)
                .put("parent_cpu_ns_per_read", median(before) { it.cpu })
                .put("candidate_cpu_ns_per_read", median(after) { it.cpu })
                .put("parent_wall_ns_per_read", median(before) { it.wall })
                .put("candidate_wall_ns_per_read", median(after) { it.wall }))
            WhaleDetector.clearToken(name)
            FrozenWhaleDetector9509.clearToken(name)
        }
        return output
    }

    @JvmStatic fun main(args: Array<String>) {
        val comparisons = parity()
        println(JSONObject().put("parent_commit", "ba6a3c9c465f0e5d62819aa067b30e08d228eced")
            .put("full_owner_parity_comparisons", comparisons).put("measurements", benchmark()).toString(2))
    }
}
