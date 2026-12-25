#!/usr/bin/env python3
"""Controlled held-read regression: actual PoolBatch and selected production owner methods.

Compiles the complete production PoolBatch, queue/order helpers, and verbatim
requestHeld/reserve-miss/acceptance methods. Android registry, pool discovery,
provider I/O, and unrelated publication sinks are adapted. Virtual-reserve and
concentrated-price stores are compiled whole with their actual behavioral tests.
Their unused Base58 decode boundary refuses calls. No network, wallet,
orders, phone timing, or profitable-trade claim. --ref runs the same witness
against a Git parent; --expect-regression requires the four known failures.
The historical 8952 effective-quote method is compiled verbatim with captured
source files for its wiring assertions, so it remains part of the host preflight.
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
SOURCE = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/truth/"


def function(text: str, name: str) -> str:
    start = text.index("fun " + name + "(")
    start = text.rfind("\n", 0, start) + 1
    brace = text.index("{", start)
    depth = 0
    for i in range(brace, len(text)):
        depth += (text[i] == "{") - (text[i] == "}")
        if depth == 0:
            return text[start:i + 1]
    raise ValueError("Unclosed production method: " + name)


OKHTTP = '''package okhttp3
import java.util.concurrent.TimeUnit
class OkHttpClient {
    class Builder {
        fun connectTimeout(n: Long, u: TimeUnit) = this
        fun readTimeout(n: Long, u: TimeUnit) = this
        fun callTimeout(n: Long, u: TimeUnit) = this
        fun build() = OkHttpClient()
    }
}
'''
ENGINE = '''package com.lifecyclebot.engine
import com.lifecyclebot.data.TokenState
import java.util.concurrent.ConcurrentHashMap
object PipelineHealthCollector { fun labelInc(key: String) {} }
object BotService { val status = Status(); class Status { val tokens = ConcurrentHashMap<String, TokenState>() } }
object HydrationReeval8343 { fun onDepthRead8343(mint: String, depth: Double, at: Long) {} }
'''
NETWORK = '''package com.lifecyclebot.network
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import com.lifecyclebot.engine.truth.Witness9527
object SharedHttpClient { fun builder() = OkHttpClient.Builder() }
object KeylessRpc8359 {
    fun post8359(http: OkHttpClient, method: String, params: JSONArray, tag: String, maxRungs: Int): JSONObject {
        check(method == "getMultipleAccounts")
        val keys = params.getJSONArray(0)
        val pool = keys.getString(0).substringBefore('|')
        Witness9527.rpc(pool)
        return JSONObject().put("value", JSONArray().apply {
            for (i in 0 until keys.length()) {
                val key = keys.getString(i)
                val mint = if (key.endsWith("|coin")) Witness9527.poolMint[key.substringBefore('|')]!!
                    else com.lifecyclebot.engine.truth.OnChainDepth8038.WSOL
                put(Witness9527.vault(mint, if (key.endsWith("|coin")) "500000" else "60"))
            }
        })
    }
}
object GradTicks8018 {
    fun vaultRatioPrices8419(owner: String) = true
    fun unchangedSince9729(mint: String, pool: String, readAtMs: Long) = 0L
}
'''
TRUTH = '''package com.lifecyclebot.engine.truth
import org.json.JSONObject
object CandidateAdmission8136 {
    fun evidenceArrived8252(mint: String, features: Set<String>, at: Long) { Witness9527.accepted(mint) }
}
object RugChainEvidence8957 { fun record(mint: String, pool: String, price: Double, depth: Double, at: Long) {} }
object ChainConfirm8950 { fun marketObserved8959(mint: String, at: Long) {} }
object ChainPrice8963 {
    const val STATE_SOURCE_8986 = "state"
    const val VAULT_SOURCE_8963 = "vault"
    fun publish8963(mint: String, price: Double, source: String, at: Long, pool: String) = true
}
object CurveReserves7951 {
    data class Curve(val virtualSol: Double, val virtualTokens: Double, val realSol: Double, val observedAtMs: Long)
    fun activeExitObservation(mint: String, now: Long, age: Long): Curve? = null
}
'''
DEPTH_PREFIX = '''package com.lifecyclebot.engine.truth
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
object OnChainDepth8038 {
    const val WSOL = "So11111111111111111111111111111111111111112"
    const val PUMP_AMM = "pAMMBay6oceH9fJKBRHGP5D4bD4sWpmSwMn52FMfXEA"
    const val RAYDIUM_CPMM = "CPMMoo8L3F4NbTegBCKVNunggL7H1ZpdTHKxQB5qKP1C"
    data class Read(val pool: String, val quoteSol: Double, val baseTokens: Double, val atMs: Long, val vaultSol: Double = quoteSol) {
        val depthSol9628: Double get() = if (vaultSol.isFinite() && vaultSol > 0.0) minOf(vaultSol, quoteSol) else quoteSol
    }
    private val reads = ConcurrentHashMap<String, Read>()
    private val depthOnlyReads8418 = ConcurrentHashMap<String, Read>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val unsupported = ConcurrentHashMap<String, Long>()
    private val unsupportedByVenue8418 = ConcurrentHashMap<String, AtomicLong>()
    private val crossReads9105 = AtomicLong()
    private val crossUnpriced9105 = AtomicLong()
    private val poolAccountVirtual8986 = AtomicLong()
    private val statePricePublished8986 = AtomicLong()
    private val fetched = AtomicLong()
    private val pool = java.util.concurrent.Executor { error("Unexpected capacity fallback in witness") }
    internal enum class Accept8418 { CONSTANT_PRODUCT, CONCENTRATED, NOT_COIN_SOL, QUOTE_UNPRICED_9105, OBSERVATION_UNSYNCED_9527 }
    private fun pools(ts: TokenState) = listOf(ts.pool)
    private fun poolsForMint8540(mint: String) = listOf(Witness9527.mintPool[mint]!!)
    private fun fetch(mint: String, pools: List<String>): Read? = error("Unexpected fallback")
    fun request8038(ts: TokenState, maxAgeMs: Long) {
        if (inFlight.add(ts.mint)) check(PoolBatch8418.enqueue8418(ts.mint, pools(ts)))
    }
    fun claimBackground(mint: String) { request8038(com.lifecyclebot.engine.BotService.status.tokens[mint]!!, 0L) }
    fun isInFlight(mint: String) = mint in inFlight
    fun knownPool8418(pool: String): Pair<Pair<String, String>, String> =
        ("$pool|coin" to "$pool|sol") to RAYDIUM_CPMM
    fun unsupportedNow8418(pool: String, now: Long) = false
    fun noPoolAccount8418(pool: String) {}
    fun adoptPool8418(pool: String, owner: String, data: ByteArray?) {}
    fun readKeys8418(v: Pair<String, String>, p: String, owner: String) = listOf(v.first, v.second)
    fun batchFailed8418(mint: String) { error("Unexpected provider failure") }
    @Volatile internal var rateFor9105: (String, String, Long) -> Double = { _, _, _ -> Double.NaN }
    private fun concentrated8418(owner: String) = false
    private fun priceInState8418(owner: String) = false
    private fun recordStatePrice8418(m: String, p: String, o: String, a: JSONObject?, b: JSONObject?, c: JSONObject?, at: Long) {}
    private fun venueName8418(owner: String) = owner
    private fun heldCurveRead9730(mint: String, maxAgeMs: Long) {}   // V5.0.9733 — these coins trade in pools; the curve read has its own test
    private fun solUsd() = 100.0
    private fun priceConversion9067() = 100.0
    private fun depthUsd8038(sol: Double, usd: Double) = 2 * sol * usd
    private fun priceUsd8038(sol: Double, coin: Double, usd: Double) = sol / coin * usd
'''
HOT_PREFIX = '''package com.lifecyclebot.engine.truth
import com.lifecyclebot.engine.PipelineHealthCollector
import java.util.concurrent.atomic.AtomicLong
object HeldHotMarkAuthority7419 {
    data class SellEstimate(val priceUsd: Double, val proceedsSol: Double, val observedAtMs: Long,
                            val source: String, val reservePool9499: String = "")
    private const val RESERVE_TOPUP_MS_8486 = 8_000L
    private const val HELD_RESERVE_TOPUP_MS_9512 = 1_500L
    private const val RESERVE_MARK_FEE_8198 = 0.0125
    private const val RESERVE_MARK_MAX_AGE_MS_8198 = 20_000L
    private val reserveFirst8486 = AtomicLong()
    private val heldTopUps9512 = AtomicLong()
    private val staleForFloor = AtomicLong()
    private val reserveMarks8198 = AtomicLong()
    private val reserveMisses8198 = AtomicLong()
    private fun topUpDue9512(now: Long, at: Long) = now - at >= HELD_RESERVE_TOPUP_MS_9512
    fun reserveAt(mint: String, now: Long, live: Boolean): SellEstimate? = reserveFirst8486(
        mint, java.math.BigInteger("1000000"), 6, 100.0, now, heldLive9512 = live)
    fun exactReserveMiss(mint: String): SellEstimate? = reserveFirst8486(mint, java.math.BigInteger("1000000"),
        6, 100.0, System.currentTimeMillis(), heldLive9512 = true)
}
'''
WITNESS = '''package com.lifecyclebot.engine.truth
import com.lifecyclebot.data.TokenState
import com.lifecyclebot.engine.BotService
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object Witness9527 {
    val poolMint = ConcurrentHashMap<String, String>()
    val mintPool = ConcurrentHashMap<String, String>()
    val arrivals = ConcurrentHashMap<String, CountDownLatch>()
    val calls = ConcurrentHashMap<String, AtomicInteger>()
    @Volatile var blockedPool = ""
    @Volatile var entered = CountDownLatch(1)
    @Volatile var release = CountDownLatch(1)
    fun register(mint: String): CountDownLatch {
        val pool = "pool-$mint"
        poolMint[pool] = mint; mintPool[mint] = pool
        BotService.status.tokens[mint] = TokenState(mint, pool)
        return CountDownLatch(1).also { arrivals[mint] = it }
    }
    fun rpc(pool: String) {
        calls.computeIfAbsent(pool) { AtomicInteger() }.incrementAndGet()
        if (pool == blockedPool) {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS)) { "Controlled RPC latch expired" }
        }
    }
    fun accepted(mint: String) { arrivals[mint]?.countDown() }
    fun vault(mint: String, value: String) = JSONObject().put("data", JSONObject().put("parsed", JSONObject()
        .put("info", JSONObject().put("mint", mint).put("tokenAmount", JSONObject()
            .put("uiAmountString", value).put("decimals", 6)))))
    fun block(mint: String) {
        register(mint); blockedPool = mintPool[mint]!!
        entered = CountDownLatch(1); release = CountDownLatch(1)
        OnChainDepth8038.claimBackground(mint)
        check(entered.await(4, TimeUnit.SECONDS)) { "Analytics RPC did not start" }
    }
    fun unblock(mint: String) {
        release.countDown()
        check(arrivals[mint]!!.await(2, TimeUnit.SECONDS))
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (OnChainDepth8038.isInFlight(mint) && System.nanoTime() < until) Thread.sleep(1)
        check(!OnChainDepth8038.isInFlight(mint)) { "Completion ownership was stranded" }
        blockedPool = ""
    }
}

fun main() {
    val failures = ArrayList<String>()
    fun result(name: String, ok: Boolean, detail: String = "") {
        println("$name=${if (ok) "PASS" else "FAIL"} $detail")
        if (!ok) failures.add(name)
    }
    println("scope=actual PoolBatch; verbatim held request/reserve-miss/acceptance methods; adapted RPC/registry; no network")

    Witness9527.block("analytics-blocker")
    val held = Witness9527.register("held-independent")
    val start = System.nanoTime()
    try {
        OnChainDepth8038.requestHeld9512("held-independent", 1_500L)
        val ready = held.await(1_000, TimeUnit.MILLISECONDS)
        result("blocked_background", ready, "heldMs=${(System.nanoTime() - start) / 1_000_000L} flushMs=${PoolBatch8418.HELD_FLUSH_MS_9512}")
    } finally { Witness9527.unblock("analytics-blocker") }
    check(held.await(3, TimeUnit.SECONDS))

    val promoted = Witness9527.register("queued-to-held")
    OnChainDepth8038.claimBackground("queued-to-held")
    OnChainDepth8038.requestHeld9512("queued-to-held", 1_500L)
    result("queued_promotion", promoted.await(1_000, TimeUnit.MILLISECONDS))
    check(promoted.await(3, TimeUnit.SECONDS))

    Witness9527.block("already-active")
    try {
        OnChainDepth8038.requestHeld9512("already-active", 1_500L)
        val duplicateFinished = Witness9527.arrivals["already-active"]!!.await(600, TimeUnit.MILLISECONDS)
        result("active_read_single_owner", Witness9527.calls[Witness9527.mintPool["already-active"]]!!.get() == 1 &&
            !duplicateFinished)
    } finally { Witness9527.unblock("already-active") }

    val miss = Witness9527.register("exact-held-cache-miss")
    check(HeldHotMarkAuthority7419.exactReserveMiss("exact-held-cache-miss") == null)
    result("cache_miss_priority", miss.await(1_000, TimeUnit.MILLISECONDS))
    check(miss.await(3, TimeUnit.SECONDS))

    val mint = "same-full-mint-freshness"
    fun accept(at: Long, sol: String) = OnChainDepth8038.accept8418(mint, "same-pool", OnChainDepth8038.RAYDIUM_CPMM,
        Witness9527.vault(mint, "500000"), Witness9527.vault(OnChainDepth8038.WSOL, sol), null, at)
    accept(2_000L, "60"); accept(1_000L, "1")
    val current = OnChainDepth8038.freshRead8198(mint, 5_000L, 2_001L)!!
    result("older_response_cannot_overwrite", current.atMs == 2_000L && current.quoteSol == 60.0,
        "reserveAt=${current.atMs} quoteSol=${current.quoteSol}")
    println("failures=${failures.joinToString(",")}")
    check(failures.isEmpty()) { "Production held-read regression: $failures" }
}
'''


def run(args, out: Path) -> None:
    def read(name: str) -> str:
        path = SOURCE + name
        if name in {"HeldProtectionEvidence.kt", "ProfitFloorBook9499.kt", "ExitAudit9497.kt"}:
            path = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/" + name
        if name in {"PoolVirtualQuote8952.kt", "HeliusWebSocket.kt"}:
            path = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/network/" + name
        if args.ref:
            return subprocess.run(["git", "show", args.ref + ":" + path], cwd=REPO,
                                  text=True, capture_output=True, check=True).stdout
        return (REPO / path).read_text()
    bodies = {name: read(name) for name in ["PoolBatch8418.kt", "OnChainDepth8038.kt", "HeldHotMarkAuthority7419.kt",
                                          "PoolVirtualQuote8952.kt", "ConcentratedPrice8418.kt", "CurveCustody8881.kt"]}
    if "PoolReadQueue9527" in bodies["PoolBatch8418.kt"]:
        bodies.update({name: read(name) for name in ["PoolReadQueue9527.kt", "PoolReadOrder9527.kt"]})
    paths = []
    def write(name: str, body: str):
        path = out / name
        path.write_text(body)
        paths.append(path)
    write("PoolBatch8418.kt", bodies["PoolBatch8418.kt"])
    write("PoolVirtualQuote8952.kt", bodies["PoolVirtualQuote8952.kt"])
    if "AddressText9729" in bodies["OnChainDepth8038.kt"]:
        write("AddressText9729.kt", read("AddressText9729.kt"))
    write("ConcentratedPrice8418.kt", bodies["ConcentratedPrice8418.kt"])
    custody_constants = [next(line for line in bodies["CurveCustody8881.kt"].splitlines() if "val " + name + " =" in line)
                         for name in ["DBC_DISC_8881", "DBC_SIZE_8881", "DBC_SIZE_9130"]]
    write("CurveCustodyConstants.kt", "package com.lifecyclebot.engine.truth\nobject CurveCustody8881 {\n" +
          "\n".join(custody_constants) + "\n}\n")
    for name in ["PoolReadQueue9527.kt", "PoolReadOrder9527.kt"]:
        if name in bodies:
            write(name, bodies[name])
    depth_methods = ["requestHeld9512", "batchDone8418", "accept8418", "sides8038", "crossSides9105", "parsedSide", "parsedRaw9105",
                     "accountData8418", "pumpVirtualQuote8986"]
    depth = DEPTH_PREFIX
    for name in ["RAYDIUM_CLMM_8418", "ORCA_WHIRLPOOL_8418", "METEORA_DLMM_8418", "METEORA_DAMM_V2_8418", "METEORA_DBC_9130"]:
        depth += next(line for line in bodies["OnChainDepth8038.kt"].splitlines() if "const val " + name + " =" in line) + "\n"
    for name in ["PUMP_POOL_DISC_8986", "VIRTUAL_QUOTE_OFFSET_8986"]:
        depth += next(line for line in bodies["OnChainDepth8038.kt"].splitlines() if "val " + name + " =" in line) + "\n"
    freshness_start = bodies["OnChainDepth8038.kt"].index("    fun freshRead8198(")
    freshness_end = bodies["OnChainDepth8038.kt"].index("    /** V5.0.8418 — a concentrated-venue", freshness_start)
    depth += bodies["OnChainDepth8038.kt"][freshness_start:freshness_end]
    decimals_start = bodies["OnChainDepth8038.kt"].index("    private fun parsedDecimals8418(")
    decimals_end = bodies["OnChainDepth8038.kt"].index("    private fun fetch(", decimals_start)
    depth += bodies["OnChainDepth8038.kt"][decimals_start:decimals_end]
    if "acceptCurrent9527" in bodies["OnChainDepth8038.kt"]:
        depth += "    private val readOrder9527 = PoolReadOrder9527()\n"
        depth_methods.append("acceptCurrent9527")
    depth += "\n\n".join(function(bodies["OnChainDepth8038.kt"], name) for name in depth_methods) + "\n}\n"
    write("OnChainDepth8038.kt", depth)
    hot_methods = ["reserveFirst8486", "venueReserveSellEstimate", "cpSellOutSol8198"]
    hot_body = bodies["HeldHotMarkAuthority7419.kt"]
    witness = WITNESS
    # A deleted production branch must still fail the working-tree regression.
    # Only historical --ref checkouts may predate the exact LIVE freshness rule.
    if not args.ref or "HeldProtectionEvidence.reserveSufficient" in hot_body:
        for name in ["HeldProtectionEvidence.kt", "ProfitFloorBook9499.kt", "ExitAudit9497.kt"]:
            bodies[name] = read(name)
            write(name, bodies[name])
        # Preserve the old checkout's negative controls. The current exact LIVE
        # path must hand off an expired floor estimate to the bounded fallback.
        anchor = '    println("failures='
        if witness.count(anchor) != 1:
            raise RuntimeError("Missing or ambiguous held-profit witness insertion point")
        witness = witness.replace(anchor, '''    result("exact_live_profit_refresh",
        HeldHotMarkAuthority7419.reserveAt(mint, 7_000L, true)?.observedAtMs == 2_000L &&
        HeldHotMarkAuthority7419.reserveAt(mint, 7_001L, true) == null &&
        HeldHotMarkAuthority7419.reserveAt(mint, 7_001L, false)?.observedAtMs == 2_000L)
''' + anchor)
    hot = HOT_PREFIX.rsplit("}", 1)[0]
    # Current sources share the exact raw-quantity scaler with the executable quote path.
    # Old frozen refs predate it. Compile the real production helper when present, not a stub.
    if "fun scaledHeldQuantity9567(" in hot_body:
        start = hot_body.index("    private val heldQuantityScales9567 = ")
        stop = hot_body.index("    /** Pure: USD per token from a sell quote", start)
        hot += hot_body[start:stop]
    hot += "\n\n".join(function(hot_body, name) for name in hot_methods) + "\n}\n"
    write("HeldHotMarkAuthority7419.kt", hot)
    for name, body in {"OkHttpBoundary.kt": OKHTTP, "EngineBoundary.kt": ENGINE,
                       "NetworkBoundary.kt": NETWORK, "TruthBoundary.kt": TRUTH,
                       "Base58Boundary.kt": "package io.github.novacrypto.base58\nobject Base58 { fun base58Encode(bytes: ByteArray): String = error(\"Decode is outside this publication test\") }\n",
                       "TokenStateBoundary.kt": "package com.lifecyclebot.data\ndata class TokenState(val mint: String, val pool: String)\n",
                       "Witness.kt": witness}.items():
        write(name, body)
    test_names = ["Aate9527ObservationSinksTest", "Aate9527PoolFreshnessIntegrationTest"]
    tests = {}
    for name in test_names:
        body = (APK / "app/src/test/kotlin/com/lifecyclebot/engine" / (name + ".kt")).read_text()
        tests[name] = body
        write(name + ".kt", body)
    historical_path = "lifecycle_apk/app/src/test/kotlin/com/lifecyclebot/engine/Aate8952QuoteTruthTest.kt"
    historical = subprocess.run(["git", "show", args.ref + ":" + historical_path], cwd=REPO,
                                text=True, capture_output=True, check=True).stdout if args.ref else (REPO / historical_path).read_text()
    historical_method = function(historical, "aPumpSwapPoolPricesOnItsEffectiveQuote")
    historical_fields = [next(line for line in historical.splitlines() if line.startswith(prefix))
                         for prefix in ["    private fun src(", "    private val mint =", "    private val pumpQuote ="]]
    historical_name = "Aate8952EffectiveQuoteHostTest"
    write(historical_name + ".kt", """package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.OnChainDepth8038
import com.lifecyclebot.network.PoolVirtualQuote8952
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Aate8952EffectiveQuoteHostTest {
""" + "\n".join(historical_fields) + "\n" + historical_method + "\n}\n")
    tests["Aate8952QuoteTruthTest"] = historical
    test_names.append(historical_name)
    wiring_sources = {"engine/truth/OnChainDepth8038.kt": bodies["OnChainDepth8038.kt"],
                      "network/HeliusWebSocket.kt": read("HeliusWebSocket.kt")}
    wiring_root = out / "historical-source"
    for name, body in wiring_sources.items():
        target = wiring_root / "src/main/kotlin/com/lifecyclebot" / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(body)
    deps = args.deps_dir.resolve()
    cp = os.pathsep.join(str(deps / name) for name in ["kotlin-stdlib-1.9.24.jar", "json-20250517.jar",
                                                   "junit-4.13.2.jar", "hamcrest-core-1.3.jar"])
    jar = out / "witness.jar"
    subprocess.run(["java", "-Xmx768m", "-cp", str(deps / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                    "-jvm-target", "17", "-no-stdlib", "-no-reflect", "-nowarn", "-classpath", cp,
                    "-d", str(jar), *map(str, paths)], check=True, timeout=90)
    result = subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp,
                             "com.lifecyclebot.engine.truth.WitnessKt"], text=True,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
    (out / "result.log").write_text(result.stdout)
    sink_tests = subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp, "org.junit.runner.JUnitCore",
                                 *("com.lifecyclebot.engine." + name for name in test_names)], text=True,
                                cwd=wiring_root, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30)
    (out / "sink-tests.log").write_text(sink_tests.stdout)
    manifest = {"source_ref": args.ref or "working-tree", "production_sha256": {
        name: hashlib.sha256(body.encode()).hexdigest() for name, body in bodies.items()},
        "verbatim_methods": {"OnChainDepth8038": depth_methods + ["freshRead8198", "usableRead", "parsedDecimals8418"],
                             "HeldHotMarkAuthority7419": hot_methods},
        "test_sha256": {name: hashlib.sha256(body.encode()).hexdigest() for name, body in tests.items()},
        "historical_method_sha256": hashlib.sha256(historical_method.encode()).hexdigest(),
        "wiring_source_sha256": {name: hashlib.sha256(body.encode()).hexdigest() for name, body in wiring_sources.items()},
        "exit_code": result.returncode, "sink_tests_exit_code": sink_tests.returncode, "scope": __doc__}
    (out / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
    print(result.stdout, flush=True)
    print(sink_tests.stdout, flush=True)
    if args.expect_regression:
        required = {"blocked_background", "queued_promotion", "cache_miss_priority", "older_response_cannot_overwrite"}
        actual = {line.split("=", 1)[0] for line in result.stdout.splitlines() if "=FAIL" in line}
        if result.returncode == 0 or actual != required:
            raise RuntimeError("Expected exactly the four installed-parent failures; got " + repr(actual))
        if sink_tests.returncode == 0 or "Tests run: 10,  Failures: 6" not in sink_tests.stdout:
            raise RuntimeError("Expected the six installed-parent freshness/sink test failures")
    elif result.returncode or sink_tests.returncode:
        raise RuntimeError("Held-read production witness failed")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get("CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--output-dir", type=Path)
    parser.add_argument("--ref", help="Read exact production sources from this Git revision")
    parser.add_argument("--expect-regression", action="store_true")
    args = parser.parse_args()
    if args.output_dir:
        args.output_dir.mkdir(parents=True, exist_ok=True)
        run(args, args.output_dir.resolve())
    else:
        with tempfile.TemporaryDirectory(prefix="aate-held-priority-9527-") as temporary:
            run(args, Path(temporary))


if __name__ == "__main__":
    main()
