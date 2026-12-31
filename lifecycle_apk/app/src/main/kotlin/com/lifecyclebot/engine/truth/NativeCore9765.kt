package com.lifecyclebot.engine.truth

import java.nio.ByteBuffer

/** V5.0.9765 — native/aate_core (Rust, about 6 KB, no libc): the entry points. It makes no Java object: every buffer is the caller's and is reused where it can be. */
object NativeCore9765 {
    const val ABI = 9988   // V5.0.9988: reportCopy (ReportCopy9988); 9987: winnerMatch (WinnerMemory9987), caseNearest and cases.rs removed with the case book; 9968: corpusEncode (CoinCorpus9968); 9959: ringBars (TapeCandles9291); 9958: ringRead (TradeRing9958); 9943: coinRead writes 19 values (the 300 s move); 9926: coinRead (CoinCortex9926); 9909: lifeMark, lifeFold, lifeRead (CoinRecord9909); 9866: addressBatch; 9844: fuelFade, fuelRead, copyVerdict (R305-R307); 9822: flowRead replaces buyerFlow (9814); 9811: caseNearest; 9792: slimRows; was 9765
    external fun abi(): Int
    /** ABI 9866: encode at most 512 public addresses, 4 BE words per address. The output
     * stride is 45 bytes: length 32..44 and ASCII base58. No private keys, price or trading decisions. */
    external fun addressBatch(words: LongArray, wordOffset: Int, count: Int, out: ByteArray): Int
    external fun hunterScore(model: ByteBuffer, work: ByteBuffer, n: Int, thrIdx: Int, lnCap: Double): Double
    /** The key as four little-endian longs: 1 on the ed25519 curve, 0 off it. */
    external fun onCurve(a: Long, b: Long, c: Long, d: Long): Int
    /** [json] (a shared-database answer) as rows; the words written into [out], or a negative code. */
    external fun readRows(json: ByteArray, out: LongArray): Int
    /** V5.0.9792 — the whole lines of [input] up to [len] as slim research rows (HoursSlim9597) into [out]: read << 32 | written, or negative. */
    external fun slimRows(input: ByteArray, len: Int, out: ByteArray): Long
    /** V5.0.9987 (R409) — the winner memory's verdict for [q] (coin [key]) against [n] closed rows of 17 words closed by [now]
     *  (memory.rs): 0 with [out] = verdict (0 buy, 1 rank up, 2 size up, 3 refuse) and the two deciding rows, or negative. */
    external fun winnerMatch(q: DoubleArray, key: Double, rows: DoubleArray, n: Int, now: Double, out: IntArray): Int
    /** V5.0.9822 — BuyerFlow8666's last-minute read over its own store's rows (flow.rs): 1 with [out] filled (view, then the research
     *  evidence when [timed] is 1), 0 for no fresh view, negative on bad input. [table] and [scratch] are the caller's, reused. */
    external fun flowRead(at: LongArray, sol: DoubleArray, wid: IntArray, flags: ByteArray, n: Int, now: Long, minAge: Long, timed: Byte,
                          table: IntArray, scratch: DoubleArray, out: DoubleArray): Int
    /** V5.0.9844 (R305) — the fuel fade (fuel.rs) on [n] (end second, close multiple, buys) triples of the coin's own chart buckets
     *  in [buckets]: the index of the bucket that fires after [entrySec] (the high starting at [entryX], firing only at [arm] x
     *  [entryX] or more), -1 for none, negative on bad input. */
    external fun fuelFade(buckets: DoubleArray, n: Int, entrySec: Double, entryX: Double, arm: Double): Int
    /** V5.0.9844 (R305) — the coin's fuel over the last [windowMs] of its own prints (fuel.rs): [out] = branching ratio (NaN under
     *  8 buys), buys a second in the newer half, in the older half, buys; 1, or negative. [counts] is the caller's (window seconds). */
    external fun fuelRead(at: LongArray, flags: ByteArray, n: Int, now: Long, windowMs: Long, counts: IntArray, out: DoubleArray): Int
    /** V5.0.9844 (R306, R307) — the copy verdict of launch row [me] of [n] four-word rows (copies.rs): 0 none, 1 farm, 2 leader,
     *  3 follower, 4 waiting for its opening cap, 5 waiting for its 15 s buyers; negative on bad input. */
    external fun copyVerdict(rows: LongArray, n: Int, me: Int): Int
    /** V5.0.9863 — same coin-local bump wallet rule as SmartMoney8756. Caller scratch is reused; count in out or negative. */
    /** Raw little-endian fields; 0 invalid event, 1 legacy, 2 real reserves; negative on JNI failure. */
    external fun pumpTradeFields(input: ByteArray, out: LongArray): Int
    external fun walletBumps(wallet: IntArray, sol: DoubleArray, buy: BooleanArray, n: Int,
                             keys: IntArray, counts: IntArray, totals: DoubleArray, out: IntArray): Int
    /** V5.0.9909 — one executed trade (SOL per token, chain time) folded into the coin at [slot] of CoinRecord9909's arrays (life.rs). */
    external fun lifeMark(d: DoubleArray, l: LongArray, slot: Int, px: Double, at: Long): Int
    /** V5.0.9909 — [n] of the coin's own stored trades folded into its life at once (life.rs): the count folded, or negative. */
    external fun lifeFold(prices: DoubleArray, times: LongArray, n: Int, d: DoubleArray, l: LongArray, slot: Int): Int
    /** V5.0.9909 — the coin's life at [now] (life.rs): share, peak age min, birth age min, s since newest trade, peak, newest,
     *  min since first trade, trades; 1 with a corroborated peak, 0 traded without one, -1 untraded, negative on bad input. */
    external fun lifeRead(d: DoubleArray, l: LongArray, slot: Int, now: Long, out: DoubleArray): Int
    /** V5.0.9926 — the Cortex's read of one coin from its own [n] trades, oldest first (coin_read.rs): [out] (18 values, NaN where
     *  unread) and the verdict 0 THIN, 1 BUILDING, 2 NEUTRAL, 3 DISTRIBUTING, 4 FADED; negative on bad input. [buy] 1 for a buy,
     *  [wid] the caller's wallet ids (0 none); [table] (2 x a power of two, Int.MIN_VALUE filled) and [firstBuy] are the caller's. */
    external fun coinRead(at: LongArray, px: DoubleArray, sol: DoubleArray, buy: ByteArray, wid: IntArray, n: Int, now: Long,
                          table: IntArray, firstBuy: ByteArray, out: DoubleArray): Int
    /** Exact V3 coin window. Input rows: clock offset, price bits, SOL bits, side. Caller-owned scratch/output. */
    external fun coinWindow(input: LongArray, n: Int, sizes: DoubleArray, out: DoubleArray): Int
    /** V5.0.9958 (R618) — the Cortex's read of one coin straight from its run in TradeRing9958's [ring] (a direct block): [count]
     *  trades at word [base], those at or after [from] read as [coinRead] reads its rows; the verdict, -1 bad input, -2 not direct. */
    /** V5.0.9959 (R619) — a coin's closed minute bars in [[start], [end]) from its run in TradeRing9958's [ring] (8 longs a bar in
     *  [out]: minute, venue index (0 for a minute on two venues), open, high, low, close, SOL as f64 bits, last trade's key); the
     *  count, -1 bad input, -2 not direct. */
    external fun ringBars(ring: ByteBuffer, base: Int, count: Int, start: Long, end: Long, keys: LongArray, out: LongArray): Int
    /** V5.0.9968 (R627) — one coin's trades (oldest first) as one corpus record in [out] (corpus.rs): [head] birth, first seen,
     *  graduated, flags; [ids] mint, creator, then the wallets, 32 bytes each; [stats] 11 values; bytes written or negative. */
    external fun corpusEncode(head: LongArray, ids: ByteArray, t: LongArray, sol: DoubleArray, tokens: DoubleArray, buy: ByteArray,
                              wid: IntArray, n: Int, seen: ByteArray, out: ByteArray, stats: DoubleArray): Int
    external fun ringRead(ring: ByteBuffer, base: Int, count: Int, from: Long, now: Long, keys: LongArray, table: IntArray,
                          firstBuy: ByteArray, out: DoubleArray): Int
    /** V5.0.9988 (R632) — ReportBudget8176's readable Copy of [raw] made in Rust (report_copy.rs) in [scratch], a direct buffer.
     *  Null unless info[0] is 0: -3 Kotlin must make it, -4 [scratch] needs info[1] bytes, -2 a buffer could not be read. */
    external fun reportCopy(raw: String, scratch: ByteBuffer, info: IntArray): String?
    /** One tree of TreeRanker8737, grown in the caller's buffers; the node count, or -1. */
    external fun growTree(d: ByteBuffer, ix: ByteBuffer, bins: ByteBuffer): Int

    @Volatile private var state = 0   // 0 not tried, 1 loaded, 2 absent
    @Volatile internal var why = "-"

    fun loaded(): Boolean {
        if (state == 0) synchronized(this) { if (state == 0) load(::open9822) }
        return state == 1
    }

    /** V5.0.9822 — the phone loads its packaged library. A JVM (unit tests, the CI harnesses) loads the same x86_64 build, which
     *  needs no libc, from the source tree: the readers that live only in Rust (BuyerFlow8666's read) run there too. */
    private fun open9822() {
        try { System.loadLibrary("aate_core"); return } catch (t: Throwable) {
            if (System.getProperty("java.vm.name").orEmpty().contains("Dalvik", ignoreCase = true)) throw t
            val rel = "src/main/jniLibs/x86_64/libaate_core.so"
            val named = System.getProperty("aate.native.lib")?.let { java.io.File(it) }
            var dir: java.io.File? = java.io.File("").absoluteFile
            val found = generateSequence { dir?.also { dir = it.parentFile } }.take(8).flatMap {
                sequenceOf(java.io.File(it, rel), java.io.File(it, "app/$rel"), java.io.File(it, "lifecycle_apk/app/$rel"))
            }.firstOrNull { it.isFile }
            System.load((named?.takeIf { it.isFile } ?: found ?: throw t).absolutePath)
        }
    }

    internal fun loadFileForTest(path: String): Boolean = synchronized(this) { load { System.load(path) }; state == 1 }

    private fun load(open: () -> Unit) {
        state = try { open(); if (abi() == ABI) 1 else { why = "ABI"; 2 } } catch (t: Throwable) { why = t.javaClass.simpleName; 2 }
    }
}
