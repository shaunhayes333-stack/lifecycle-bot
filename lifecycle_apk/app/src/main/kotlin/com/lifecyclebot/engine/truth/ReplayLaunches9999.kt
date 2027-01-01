package com.lifecyclebot.engine.truth

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9999 (R635) — each stored launch's first hour is read from the tape once and kept outside the heap for the next replay.
 *
 * 1 Jan 06:14 report (5.0.9986, 784 s up): the launch replay's one run took 121 s and its own thread made 739 MB of objects
 * (jobCost8813 launchReplay own=739MB; process 5,974 MB while it ran), in a heap already at CRITICAL pressure: two collections
 * in its window took 25.7 s, and GC blocking rose to 24 % of the session (9973: 5 %). Every 30 minutes it re-read the first hour
 * of every launch of the last 48 h (2,001 launches with three prints or more) row by row into boxed lists, one Long, three
 * Doubles, an Integer and a wallet String for every print, and then dropped them.
 *
 * Now a launch whose first-hour rows are unchanged since the last run (the same row count and the same newest row id) is taken
 * from this store, and only new or changed launches are read from SQLite. The launch handed to the replay is the same: the same
 * prints in the same order, the same live flags, sizes and wallet ids (numbered in the order the run first meets each wallet,
 * as the read numbers them). A launch the run no longer visits leaves the store with the run.
 */
internal object ReplayLaunches9999 {
    internal class Entry(val at: Long, val len: Int, val count: Int, val maxRow: Long, val n: Int)   // V5.0.10003 — internal: Run (internal) carries it

    private var arena: NativeBytes9729? = null
    private var index = HashMap<String, Entry>()
    private var schema = ""
    private val hits = AtomicLong(); private val reads = AtomicLong(); private val runs = AtomicLong()
    init { NativeMemory9729.holder("replayLaunches9999") { arena?.bytes() ?: 0L } }

    /** One replay's visit of the stored launches. The replay runs one at a time; [begin] and [end] bracket it. */
    internal class Run internal constructor(private val old: NativeBytes9729?, private val oldIndex: HashMap<String, Entry>) {
        internal val next = NativeBytes9729()
        internal val nextIndex = HashMap<String, Entry>()
        private var buf = ByteArray(1 shl 16)

        /** The kept launch [mint] born [born] when its rows still number [count] with newest row id [maxRow], else null. */
        fun kept(mint: String, born: Long, count: Int, maxRow: Long, ids: HashMap<String, Int>, names: MutableList<String>,
                 cross: RunnerClock9494.Receipt?, rates: RunnerClock9494.Rates?): LaunchHour8628.Launch8756? {
            val e = oldIndex[key(mint, born)] ?: return null
            if (e.count != count || e.maxRow != maxRow || old == null) return null
            if (buf.size < e.len) buf = ByteArray(maxOf(e.len, buf.size * 2))
            old.copy(e.at, buf, 0, e.len)
            nextIndex[key(mint, born)] = Entry(next.length, e.len, count, maxRow, e.n)
            next.append(buf, 0, e.len)
            hits.incrementAndGet()
            return decode9999(ByteBuffer.wrap(buf, 0, e.len).order(ByteOrder.LITTLE_ENDIAN), mint, born, ids, names, cross, rates)
        }

        /** Keep a launch just read: [n] prints, [count] rows with newest row id [maxRow]. */
        fun keep(mint: String, born: Long, count: Int, maxRow: Long, n: Int, t: LongArray, p: DoubleArray, flags: ByteArray,
                 v: DoubleArray, wallet: IntArray, names: List<String>) {
            val bytes = encode9999(n, t, p, flags, v, wallet, names)
            nextIndex[key(mint, born)] = Entry(next.length, bytes.size, count, maxRow, n)
            next.append(bytes, 0, bytes.size)
            reads.incrementAndGet()
        }
    }

    private fun key(mint: String, born: Long) = "$mint|$born"

    /** Start a run over a tape read with [schemaKey] (columns and live lag): a different schema starts from nothing. */
    @Synchronized fun begin(schemaKey: String): Run {
        if (schemaKey != schema) { arena = null; index = HashMap(); schema = schemaKey }
        return Run(arena, index)
    }

    /** The run's launches become the store; everything it did not visit is dropped. */
    @Synchronized fun end(run: Run) { arena = run.next; index = run.nextIndex; runs.incrementAndGet() }

    fun line9999(): String = "replayLaunches9999{runs=${runs.get()} kept=${hits.get()} read=${reads.get()} held=${index.size} " +
        "heldKB=${(arena?.bytes() ?: 0L) / 1024}}"

    /**
     * Pure: one launch as bytes. [wallet] holds, per print, an index into [names] (the wallets of this launch, first seen first)
     * or -1; [flags] bit 0 a buy, bit 1 a live print.
     */
    internal fun encode9999(n: Int, t: LongArray, p: DoubleArray, flags: ByteArray, v: DoubleArray, wallet: IntArray,
                            names: List<String>): ByteArray {
        val utf = names.map { it.toByteArray(Charsets.UTF_8) }
        val size = 4 + n * (8 + 8 + 1 + 8 + 4) + 4 + utf.sumOf { 4 + it.size }
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(n)
        for (i in 0 until n) { b.putLong(t[i]); b.putDouble(p[i]); b.put(flags[i]); b.putDouble(v[i]); b.putInt(wallet[i]) }
        b.putInt(utf.size)
        for (u in utf) { b.putInt(u.size); b.put(u) }
        return b.array()
    }

    /** Pure: what [encode9999] wrote, as the launch the replay reads; wallet ids are this run's, numbered as the read does. */
    internal fun decode9999(b: ByteBuffer, mint: String, born: Long, ids: HashMap<String, Int>, runNames: MutableList<String>,
                            cross: RunnerClock9494.Receipt?, rates: RunnerClock9494.Rates?): LaunchHour8628.Launch8756 {
        val n = b.getInt()
        val t = LongArray(n); val p = DoubleArray(n); val buy = BooleanArray(n); val live = BooleanArray(n)
        val v = DoubleArray(n); val local = IntArray(n)
        for (i in 0 until n) {
            t[i] = b.getLong(); p[i] = b.getDouble(); val f = b.get().toInt()
            buy[i] = f and 1 != 0; live[i] = f and 2 != 0; v[i] = b.getDouble(); local[i] = b.getInt()
        }
        val k = b.getInt()
        val names = arrayOfNulls<String>(k)
        for (j in 0 until k) { val len = b.getInt(); val u = ByteArray(len); b.get(u); names[j] = String(u, Charsets.UTF_8) }
        val run = IntArray(k) { -2 }
        val w = IntArray(n)
        for (i in 0 until n) {
            val l = local[i]
            w[i] = if (l < 0) -1 else {
                if (run[l] == -2) { val name = names[l]!!; run[l] = ids.getOrPut(name) { runNames.add(name); runNames.size - 1 } }
                run[l]
            }
        }
        return LaunchHour8628.Launch8756(mint, born, t, p, buy, live, v, w, cross, rates)
    }

    internal fun resetForTest9999() = synchronized(this) { arena = null; index = HashMap(); schema = "" }
}
