package com.lifecyclebot.network

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8952 §A_PUMP_CURVE_IS_PRICED_IN_ITS_OWN_QUOTE
 *
 * pump.fun's own upgrades (pump-public-docs, Pump Developer Updates): since 21 May 2026 a coin can be paired with USDC
 * (buy_v2 / sell_v2), and since the depth-1 / depth-2 releases with an earlier pump.fun coin. The BondingCurve fields were
 * renamed virtual_quote_reserves / real_quote_reserves, and the TradeEvent (34 fields, the IDL as Helius parses it) appends
 * quote_mint, quote_amount, virtual_quote_reserves, real_quote_reserves after the variable-length ix_name and shareholders.
 * Every curve consumer in this bot (ChainLaunchFeed8179's decoder, CurveReserves7951's 30-SOL curve, the cap and the stage)
 * read sol_amount and the reserves as lamports: a USDC curve read ~7x cheap, a pump-coin-quoted curve in another coin's units.
 *
 * Now the decoder reads the quote mint ([tail8952]). A SOL curve is unchanged. A USDC curve's amounts are converted with
 * SOL/USD; a pump-coin-quoted curve's with its quote coin's own chain price (its curve, its pool's vaults, or its own
 * converted prints here). The SOL-only curve math (the 30-SOL start, realSol = vSol - 30, the curve account layout) never
 * runs for a non-SOL curve ([nonSol8952]: CurveReserves7951 refuses it); its prints reach the tape at their SOL price.
 * A quote with no price now is not read as SOL: the print is dropped and counted, and the quote coin's curve is asked.
 */
object QuoteTruth8952 {
    const val SOL = "SOL"
    const val USDC = "USDC"
    const val PUMP = "PUMP"
    const val OTHER = "OTHER"
    const val SPL_QUOTE = "SPL_QUOTE"
    private const val ZERO_KEY_8952 = "11111111111111111111111111111111"
    private const val QUOTE_FRESH_MS_8952 = 60_000L
    private const val CAP_8952 = 6_000

    /** The quote-mint tail of a TradeEvent (raw base units). */
    data class Tail8952(val quoteMint: String, val quoteAmount: Double, val virtualQuote: Double, val realQuote: Double)

    private fun u64(b: ByteArray, off: Int): Double {
        var v = 0L
        for (k in 7 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xFF)
        return if (v < 0) v.toDouble() + 18446744073709551616.0 else v.toDouble()
    }

    private fun u32(b: ByteArray, off: Int): Long {
        var v = 0L
        for (k in 3 downTo 0) v = (v shl 8) or (b[off + k].toLong() and 0xFF)
        return v
    }

    /**
     * Pure: the quote tail of a TradeEvent, or null for an event older than the quote upgrade (or one whose variable part
     * does not parse). Fixed fields end at 258 (… current_sol_volume u64, last_update_timestamp i64); then ix_name (borsh
     * string), mayhem_mode u8, cashback_fee_bps / cashback / buyback_fee_bps / buyback_fee u64 x4, shareholders
     * (u32 count x {address 32, share_bps u16}), then quote_mint(32) quote_amount virtual_quote_reserves real_quote_reserves.
     */
    fun tail8952(b: ByteArray): Tail8952? {
        var at = 258
        if (b.size < at + 4) return null
        val nameLen = u32(b, at); at += 4
        if (nameLen > 64 || at + nameLen > b.size) return null
        at += nameLen.toInt()
        at += 1 + 32
        if (b.size < at + 4) return null
        val holders = u32(b, at); at += 4
        if (holders > 64) return null
        at += (holders * 34).toInt()
        if (b.size < at + 32 + 24) return null
        val quote = try { com.lifecyclebot.engine.truth.AddressText9729.at(b, at) } catch (_: Throwable) { return null }
        return Tail8952(quote, u64(b, at + 32), u64(b, at + 40), u64(b, at + 48))
    }

    /** Pure: the quote kind of [quoteMint] (a default key on a legacy coin is SOL). */
    fun kind8952(quoteMint: String): String = when {
        quoteMint.isBlank() || quoteMint == ZERO_KEY_8952 || quoteMint == ChainLaunchFeed8179.WSOL_8179 -> SOL
        quoteMint == ChainLaunchFeed8179.USDC_8179 -> USDC
        quoteMint == ChainLaunchFeed8179.USDT_8179 -> SPL_QUOTE
        PumpCurveKeys7269.isPumpMint8658(quoteMint) -> PUMP
        else -> OTHER
    }

    /** Pure: the decimals of a quote kind (USDC and pump.fun coins: 6), -1 when not known. */
    fun decimals8952(kind: String): Int = when (kind) { SOL -> 9; USDC, PUMP -> 6; else -> -1 }

    /** A named SPL quote must have mint-account units before its raw amounts can be converted. */
    internal fun mintDecimals9101(mint: String): Int? {
        val authority = com.lifecyclebot.engine.truth.MintSupply8418
        authority.of8418(mint)?.let { return it.decimals }
        authority.wholeOrRequest8418(mint)
        return null
    }

    private val nonSol = ConcurrentHashMap<String, String>()            // base mint -> quote kind
    private val convertedPx = ConcurrentHashMap<String, Pair<Double, Long>>() // non-SOL base mint -> (SOL per token, at)
    private val byKind = ConcurrentHashMap<String, AtomicLong>()
    private val legacyLayout = AtomicLong(0L)
    private val quoteLayout = AtomicLong(0L)
    private val curveWritesRefused = AtomicLong(0L)

    fun noteLayout8952(legacy: Boolean) { (if (legacy) legacyLayout else quoteLayout).incrementAndGet() }

    fun noteQuote8952(kind: String, priced: Boolean) {
        byKind.computeIfAbsent("$kind:${if (priced) "priced" else "unpriced"}") { AtomicLong(0L) }.incrementAndGet()
    }

    /** A decoded event of [mint] named a non-SOL [kind] quote; its converted price [pxSol] (SOL per token) is kept. */
    fun noteNonSol8952(mint: String, kind: String, pxSol: Double, nowMs: Long = System.currentTimeMillis()) {
        if (mint.isBlank() || kind == SOL) return
        if (nonSol.size > CAP_8952) nonSol.keys.take(CAP_8952 / 10).forEach { nonSol.remove(it) }
        nonSol[mint] = kind
        if (pxSol.isFinite() && pxSol > 0.0) {
            if (convertedPx.size > CAP_8952) convertedPx.entries.sortedBy { it.value.second }.take(CAP_8952 / 10).forEach { convertedPx.remove(it.key) }
            convertedPx[mint] = pxSol to nowMs
        }
    }

    private const val NON_SOL_UNNAMED_9865 = "!NON_SOL_WITHOUT_MINT"
    /**
     * One denomination decision: read the restore-complete bit BEFORE the pair
     * snapshot, so a concurrent disk restore cannot turn a formerly unread
     * absence into default SOL. A known non-SOL kind without its mint remains
     * non-SOL and unpriceable. Null means unknown, never a guessed SOL quote.
     */
    private fun quoteBasis9865(mint: String): String? {
        val restored = loaded9107
        if (!restored) loadSoon9107()
        val m = mint.trim()
        quoteOf9105[m]?.let { return it }
        if (nonSol.containsKey(m)) return NON_SOL_UNNAMED_9865
        return if (restored) ChainLaunchFeed8179.WSOL_8179 else null
    }

    /** Curve readers derive SOL-only math from this one exact identity decision. */
    fun solCurveKnown9865(mint: String): Boolean = quoteBasis9865(mint) == ChainLaunchFeed8179.WSOL_8179

    /** Preserve the distinction: unknown is not evidence of a non-SOL curve. */
    fun nonSol8952(mint: String): Boolean {
        val basis = quoteBasis9865(mint) ?: return false
        return basis != ChainLaunchFeed8179.WSOL_8179
    }

    // ── V5.0.9107 — the pairs outlive a restart: a held paired coin's curve account must never be read as lamports while
    //    the tape has not yet repeated its quote asset. Saved at most every two minutes, read once off the caller's thread. ──
    private const val FILE_9107 = "paired_quotes_9107.txt"
    private const val SAVE_EVERY_MS_9107 = 2L * 60_000L
    @Volatile private var loaded9107 = false
    private val loading9107 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val saving9107 = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var savedAt9107 = 0L
    @Volatile private var dirty9107 = false
    private val pairIo9320 = Any()
    @Volatile private var restoreSkipped9896 = 0
    @Volatile private var loadAttempt9320 = 0L
    @Volatile private var saveAttempt9320 = 0L
    @Volatile private var pairFailure9320: String? = null

    private fun file9107(): java.io.File? =
        try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE_9107) } } catch (_: Throwable) { null }

    /** Pure: one saved line ("base quote") into the two maps; a SOL quote or a malformed line is skipped. */
    internal fun loadLine9107(line: String) {
        val p = line.trim().split(' ')
        if (p.size != 2 || p[0].length !in 32..44 || p[1].length !in 32..44) return
        val kind = kind8952(p[1])
        if (kind == SOL) return
        quoteOf9105.putIfAbsent(p[0], p[1])
    }

    /** An unread persisted quote registry cannot certify the default SOL denomination. Explicit observed pairs can. */
    fun quoteIdentityReady9320(mint: String): Boolean {
        return quoteBasis9865(mint) != null
    }

    internal fun restorePairs9320(file: java.io.File?): Boolean = synchronized(pairIo9320) {
        if (loaded9107) return@synchronized true
        val source = file ?: return@synchronized false
        try {
            val pairs = LinkedHashMap<String, String>()
            // V5.0.9896 (R950) — one bad or repeated line is skipped and counted, never a failed book: a file that parsed loads.
            var skipped = 0
            if (source.exists()) source.forEachLine { line ->
                if (line.isNotBlank()) {
                    val p = line.trim().split(' ')
                    if (p.size == 2 && p[0].length in 32..44 && p[1].length in 32..44 && kind8952(p[1]) != SOL &&
                        pairs.size < CAP_8952 * 8 && pairs.put(p[0], p[1]) == null) Unit else skipped++
                }
            }
            // Live create/pool observations received during restore own their mapping; old disk cannot overwrite them.
            skipped += quoteOf9105.restoreAbsent9865(pairs)
            restoreSkipped9896 = skipped
            loaded9107 = true; pairFailure9320 = null
            true
        } catch (_: Throwable) { pairFailure9320 = "LOAD_FAILED"; false }
    }

    private fun loadSoon9107() {
        val now = System.currentTimeMillis()
        if (now - loadAttempt9320 in 0L until 1_000L) return
        if (!loading9107.compareAndSet(false, true)) return
        loadAttempt9320 = now
        try {
            Thread({
                try {
                    if (restorePairs9320(file9107()) && dirty9107) saveSoon9107(System.currentTimeMillis())
                } finally { loading9107.set(false) }
            }, "AATE-paired-quotes-9107").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        } catch (_: Throwable) { pairFailure9320 = "LOAD_START_FAILED"; loading9107.set(false) }
    }

    internal fun savePairs9320(file: java.io.File?, nowMs: Long,
                              replace: (java.io.File, java.io.File) -> Boolean = { tmp, target -> tmp.renameTo(target) }): Boolean = synchronized(pairIo9320) {
        if (!loaded9107) return@synchronized false
        val target = file ?: return@synchronized false
        dirty9107 = false
        val tmp = java.io.File(target.parentFile, target.name + ".tmp")
        try {
            java.io.FileOutputStream(tmp).use { stream ->
                val out = stream.bufferedWriter()
                quoteOf9105.forEachSnapshot9865 { mint, quote ->
                    out.write(mint); out.write(" "); out.write(quote); out.newLine()
                }
                out.flush(); stream.fd.sync()
            }
            if (!replace(tmp, target)) throw java.io.IOException("PAIR_CHECKPOINT_REPLACE_FAILED")
            savedAt9107 = nowMs; pairFailure9320 = null
            true
        } catch (_: Throwable) {
            dirty9107 = true; pairFailure9320 = "SAVE_FAILED"
            try { tmp.delete() } catch (_: Throwable) {}
            false
        }
    }

    private fun saveSoon9107(nowMs: Long) {
        dirty9107 = true
        if (!loaded9107 || nowMs - maxOf(savedAt9107, saveAttempt9320) < SAVE_EVERY_MS_9107 || !saving9107.compareAndSet(false, true)) return
        saveAttempt9320 = nowMs
        try {
            Thread({
                try { if (dirty9107) savePairs9320(file9107(), nowMs) } finally { saving9107.set(false) }
            }, "AATE-paired-quotes-save-9107").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
        } catch (_: Throwable) { saving9107.set(false) }
    }

    /** CurveReserves7951: a SOL-curve write for a non-SOL curve was refused. */
    fun noteCurveRefused8952() { curveWritesRefused.incrementAndGet() }

    /** SOL per whole unit of [quoteMint] now, or NaN (never guessed). An unpriced pump.fun quote's curve is asked. */
    fun quoteSolLive8952(quoteMint: String, nowMs: Long = System.currentTimeMillis()): Double {
        return when (kind8952(quoteMint)) {
            USDC -> {
                val solUsd = try { com.lifecyclebot.engine.WalletManager.lastKnownSolPrice } catch (_: Throwable) { 0.0 }
                if (solUsd > 0.0) com.lifecyclebot.engine.truth.EconomicUnitInvariant7061.usdToSol(1.0, solUsd) else Double.NaN   // one USDC = 1 USD
            }
            PUMP -> {
                val curve = try { com.lifecyclebot.engine.truth.CurveReserves7951.priceSolFor7951(quoteMint, nowMs, QUOTE_FRESH_MS_8952) } catch (_: Throwable) { 0.0 }
                if (curve.isFinite() && curve > 0.0) return curve
                convertedPx[quoteMint]?.takeIf { nowMs - it.second in 0L..QUOTE_FRESH_MS_8952 }?.first?.let { return it }
                val pool = try { com.lifecyclebot.engine.truth.OnChainDepth8038.freshRead8198(quoteMint, QUOTE_FRESH_MS_8952, nowMs) } catch (_: Throwable) { null }
                if (pool != null) return pool.quoteSol / pool.baseTokens
                try { com.lifecyclebot.engine.truth.OnChainDepth8038.needCurve8039(quoteMint, nowMs) } catch (_: Throwable) {}
                Double.NaN
            }
            else -> Double.NaN
        }
    }

    // ── V5.0.9105 — every quote asset by its own mint (a Custom Pair coin is quoted in a tokenized stock, a wrapped major,
    //    a metal or another pump.fun coin: ~150 assets on pump.fun's Supported Pair Assets list, 30 Nov 2026) ──
    private class Quote9105 {
        val coins: MutableSet<String> = ConcurrentHashMap.newKeySet()
        val priced = AtomicLong(0L); val unpriced = AtomicLong(0L); val noDecimals = AtomicLong(0L)
        @Volatile var rate = Double.NaN
        @Volatile var rateAt = 0L
    }
    private val byQuote9105 = ConcurrentHashMap<String, Quote9105>()
    private val quoteOf9105 = PairBook9729()   // base mint -> its quote mint

    /**
     * 9862's intake was observed waiting in get(). Each published book is a frontier
     * into an append-only native arena. A writer fully initialises a row before it
     * publishes its bucket head, then publishes the frontier. Readers never take
     * the writer lock: heads newer than their captured frontier lead back through
     * immutable older links. Neither checkpoint encoding nor pruning blocks reads.
     */
    internal class PairBook9729 {
        private companion object {
            const val MAX = 48_000 // validated checkpoint capacity (8 * CAP_8952)
            const val BLOCK = 512
            const val STRIDE = 56  // 32 key, quote id, bucket link, writer-only age, replaced row id, padding
            const val BUCKETS = 4096
            const val MAX_SLOTS = MAX + MAX / 4 + 4096
        }
        private class Extra(val q: String,var age: Long)
        private class Arena {
            // NativeMemory9729 owns shared/mapped lifetime; an old snapshot keeps
            // its arena reachable and no code explicitly unmaps it during a read.
            private val pages=arrayOfNulls<java.nio.ByteBuffer>((MAX_SLOTS+BLOCK-1)/BLOCK)
            private val heads=java.util.concurrent.atomic.AtomicIntegerArray(BUCKETS)
            private val quoteIds=HashMap<String,Int>()
            @Volatile private var texts=arrayOfNulls<String>(16)
            @Volatile private var pageBytes=0L
            fun bytes()=pageBytes
            private fun base(i:Int)=(i% BLOCK)*STRIDE
            private fun page(i:Int)=pages[i/BLOCK]!!
            private fun bucket(k:LongArray):Int {
                var h=(k[0] xor (k[1]*31) xor (k[2]*961) xor (k[3]*29791))*-0x61c8864680b583ebL
                h=h xor (h ushr 32)
                return h.toInt() and (BUCKETS-1)
            }
            fun find(k:LongArray,end:Int):Int {
                var i=heads.get(bucket(k))-1
                while(i>=0) {
                    val p=page(i); val o=base(i)
                    if(i<end && p.getLong(o)==k[0] && p.getLong(o+8)==k[1] &&
                        p.getLong(o+16)==k[2] && p.getLong(o+24)==k[3]) return i
                    i=p.getInt(o+36)
                }
                return -1
            }
            fun getQuote(i:Int):String = texts[page(i).getInt(base(i)+32)]!!
            fun age(i:Int)=page(i).getLong(base(i)+40)
            fun touch(i:Int,v:Long) { page(i).putLong(base(i)+40,v) }
            fun replaced(i:Int)=page(i).getInt(base(i)+48)
            fun key(i:Int,k:LongArray,to:Int=0) {
                val p=page(i); val o=base(i)
                for(j in 0..3)k[to+j]=p.getLong(o+8*j)
            }
            fun append(i:Int,k:LongArray,q:String,stamp:Long,prior:Int) {
                require(i in 0 until MAX_SLOTS)
                val b=bucket(k);val o=base(i)
                val p=pages[i/BLOCK] ?: com.lifecyclebot.engine.truth.NativeMemory9729.block(BLOCK*STRIDE).also{
                    pages[i/BLOCK]=it;pageBytes+=it.capacity().toLong()
                }
                var id=quoteIds[q]
                if(id==null){
                    id=quoteIds.size
                    if(id==texts.size) texts=texts.copyOf(id*2)
                    texts[id]=q;quoteIds[q]=id
                }
                for(j in 0..3)p.putLong(o+8*j,k[j])
                p.putInt(o+32,id);p.putInt(o+36,heads.get(b)-1)
                p.putLong(o+40,stamp);p.putInt(o+48,prior)
                heads.set(b,i+1)
            }
        }
        private class Snapshot(val a:Arena,val end:Int,val valid:Int,val extra:Map<String,Extra>) {
            val size:Int get()=valid+extra.size
            // Derive liveness from immutable replacement links as of THIS frontier;
            // no reader sees later replacement/deletion, even if its callback stalls.
            inline fun validRows(f:(Int)->Unit) {
                val replaced=if(valid<end) BooleanArray(end) else null
                for(i in end-1 downTo 0){
                    val prev=a.replaced(i)
                    if(prev>=0) replaced!![prev]=true
                    if(replaced==null || !replaced[i])f(i)
                }
            }
        }
        private val scratch=object:ThreadLocal<LongArray>(){ override fun initialValue()=LongArray(12) }
        @Volatile private var snap=Snapshot(Arena(),0,0,emptyMap())
        private var order=0L
        val size:Int get()=snap.size
        fun bytes():Long=snap.a.bytes()
        operator fun get(base:String):String? {
            val s=snap; val k=scratch.get()!!
            if(!com.lifecyclebot.engine.truth.AddressMap9729.decode(base,k))return s.extra[base]?.q
            val i=s.a.find(k,s.end);return if(i<0)null else s.a.getQuote(i)
        }
        fun containsKey(base:String)=get(base)!=null
        @Synchronized fun put(base:String,quote:String)=store(base,quote,true)
        @Synchronized fun putIfAbsent(base:String,quote:String)=store(base,quote,false)
        private fun store(base:String,q:String,replace:Boolean):String? {
            var s=snap;val k=scratch.get()!!
            if(!com.lifecyclebot.engine.truth.AddressMap9729.decode(base,k)){
                val old=s.extra[base]
                if(old!=null && (!replace || old.q==q)){if(replace) old.age=++order;return old.q}
                if(old==null && s.size>=MAX){dropOldest(CAP_8952/2);s=snap}
                val m=HashMap(s.extra);m[base]=Extra(q,++order)
                snap=Snapshot(s.a,s.end,s.valid,m);return old?.q
            }
            var prev=s.a.find(k,s.end)
            val prior=if(prev<0)null else s.a.getQuote(prev)
            if(prev>=0 && (!replace || prior==q)){if(replace)s.a.touch(prev,++order);return prior}
            if(prev<0 && s.size>=MAX){dropOldest(CAP_8952/2);s=snap;prev=-1}
            if(s.end >= s.valid + maxOf(BLOCK*2,s.valid/4)){
                s=copyKept(s,Long.MIN_VALUE);snap=s;prev=s.a.find(k,s.end)
            }
            s.a.append(s.end,k,q,++order,prev)
            snap=Snapshot(s.a,s.end+1,s.valid+(if(prev<0)1 else 0),s.extra)
            return prior
        }
        private fun copyKept(s:Snapshot,threshold:Long):Snapshot {
            val a=Arena();val k=LongArray(4);var end=0
            s.validRows { i->
                val stamp=s.a.age(i)
                if(stamp>=threshold){s.a.key(i,k);a.append(end++,k,s.a.getQuote(i),stamp,-1)}
            }
            return Snapshot(a,end,end,s.extra.filterValues{it.age>=threshold})
        }
        /** Build a new native arena once, not a copy per disk row. Existing live mappings always win.
         * V5.0.9896 (R950) — a full book keeps what fits and returns how many disk rows did not: 9866 threw once live
         * pairs plus disk pairs reached [MAX], the restore never finished (LOAD_FAILED, retried every second) and every mint
         * not yet seen live had no quote basis, so PumpPortal curve frames, curve reserves and depth reads for them dropped. */
        @Synchronized fun restoreAbsent9865(rows:Map<String,String>):Int{
            if(rows.isEmpty())return 0
            val merged=copyKept(snap,Long.MIN_VALUE)
            val a=merged.a;var end=merged.end;val extra=HashMap(merged.extra)
            val k=LongArray(12);var stamp=order;var left=0
            for((base,q) in rows){
                if(end+extra.size>=MAX){left++;continue}
                if(com.lifecyclebot.engine.truth.AddressMap9729.decode(base,k)){
                    if(a.find(k,end)>=0)continue
                    a.append(end++,k,q,++stamp,-1)
                }else if(base !in extra){
                    extra[base]=Extra(q,++stamp)
                }
            }
            order=stamp;snap=Snapshot(a,end,end,extra)
            return left
        }
        @Synchronized fun dropOldest(n:Int){
            val s=snap;if(n<=0||s.size==0)return
            if(n>=s.size){clear();return}
            val ages=LongArray(s.size);var at=0
            s.validRows{ages[at++]=s.a.age(it)}
            for(v in s.extra.values)ages[at++]=v.age
            ages.sort();snap=copyKept(s,ages[n])
        }
        fun forEachSnapshot9865(each:(String,String)->Unit){
            val s=snap
            val native=com.lifecyclebot.engine.truth.NativeCore9765
            if(s.valid<16 || !native.loaded()){
                val k=LongArray(4)
                s.validRows { i->s.a.key(i,k);each(com.lifecyclebot.engine.truth.AddressMap9729.encode(k,0),s.a.getQuote(i)) }
            }else{
                // Stack of bounded staging buffers is private to this checkpoint, never a shared JNI scratch.
                val block=128
                val words=LongArray(block*4);val ids=IntArray(block);val encoded=ByteArray(block*45);var n=0
                fun flush(){
                    if(n==0)return
                    val ok=native.addressBatch(words,0,n,encoded)==n
                    for(j in 0 until n){
                        val key=if(ok)String(encoded,45*j+1,encoded[45*j].toInt(),Charsets.US_ASCII)
                            else com.lifecyclebot.engine.truth.AddressMap9729.encode(words,j*4)
                        each(key,s.a.getQuote(ids[j]))
                    }
                    n=0
                }
                s.validRows { i->s.a.key(i,words,n*4);ids[n++]=i;if(n==block)flush() };flush()
            }
            for((b,v) in s.extra)each(b,v.q)
        }
        fun rows():List<Pair<String,String>> = ArrayList<Pair<String,String>>(size).also{out->forEachSnapshot9865{b,q->out.add(b to q)}}
        @Synchronized fun clear(){snap=Snapshot(Arena(),0,0,emptyMap());order=0L}
    }
    init { com.lifecyclebot.engine.truth.NativeMemory9729.holder("quotePairs") { quoteOf9105.bytes() } }

    /**
     * One decoded curve trade or pool swap of [baseMint] quoted in [quoteMint]: converted at [rateSol] SOL per whole quote
     * unit, or counted as unpriced (no fresh rate / an old event) or as waiting for the quote mint's decimals.
     */
    fun noteQuoteMint9105(quoteMint: String, baseMint: String, rateSol: Double, decimalsKnown: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (quoteMint.isBlank() || baseMint.isBlank() || kind8952(quoteMint) == SOL) return
        if (quoteOf9105.size > CAP_8952 * 4) quoteOf9105.dropOldest(CAP_8952 / 2)
        if (quoteOf9105.put(baseMint.trim(), quoteMint) != quoteMint) saveSoon9107(nowMs)
        if (byQuote9105.size >= 400 && !byQuote9105.containsKey(quoteMint)) return
        val q = byQuote9105.computeIfAbsent(quoteMint) { Quote9105() }
        if (q.coins.size < 2_000) q.coins.add(baseMint)
        when {
            !decimalsKnown -> q.noDecimals.incrementAndGet()
            !(rateSol.isFinite() && rateSol > 0.0) -> q.unpriced.incrementAndGet()
            else -> { q.priced.incrementAndGet(); q.rate = rateSol; q.rateAt = nowMs }
        }
    }

    /** V5.0.9106 — chain named [baseMint]'s quote asset (its CreateEvent, or the pool its migration created). */
    fun notePair9106(baseMint: String, quoteMint: String) {
        if (baseMint.isBlank() || quoteMint.isBlank() || kind8952(quoteMint) == SOL) return
        if (quoteOf9105.size > CAP_8952 * 4) quoteOf9105.dropOldest(CAP_8952 / 2)
        if (quoteOf9105.put(baseMint.trim(), quoteMint) != quoteMint) saveSoon9107(System.currentTimeMillis())
    }

    private val lamportReadsConverted9106 = AtomicLong(0L)
    private val lamportReadsUnpriced9106 = AtomicLong(0L)
    private val unpricedWhy9738 = ConcurrentHashMap<String, AtomicLong>()

    /** Pure: what a quote amount read as lamports (raw / 1e9) is multiplied by to be SOL: 10^(9 - decimals) x SOL per whole unit. */
    fun lamportFactorOf9106(decimals: Int, rateSol: Double): Double? =
        if (decimals !in 0..18 || !(rateSol.isFinite() && rateSol > 0.0)) null else Math.pow(10.0, (9 - decimals).toDouble()) * rateSol

    /**
     * V5.0.9106 — a pump.fun curve ACCOUNT holds its reserves in raw units of its own quote asset; every account reader
     * decoded them as lamports. The factor that turns such a lamport read of [mint]'s curve into SOL: 1.0 for a SOL curve,
     * the quote asset's decimals and chain rate for a paired one, null when that asset has no rate now (the read is not used).
     */
    fun lamportFactor9106(mint: String, nowMs: Long = System.currentTimeMillis()): Double? {
        val basis = quoteBasis9865(mint) ?: return null
        if (basis == ChainLaunchFeed8179.WSOL_8179) return 1.0
        val q = basis.takeUnless { it == NON_SOL_UNNAMED_9865 }
        val stable = q == ChainLaunchFeed8179.USDC_8179 || q == ChainLaunchFeed8179.USDT_8179
        val dec = if (q == null) null else if (stable) 6 else mintDecimals9101(q)
        // Start both independent requests on the first observation. Neither missing input is a price.
        val rate = if (q == null) Double.NaN else try { PumpSwapTape8307.quoteRate9100(q, "", nowMs) } catch (_: Throwable) { Double.NaN }
        val f = if (dec == null) null else lamportFactorOf9106(dec, rate)
        (if (f == null) lamportReadsUnpriced9106 else lamportReadsConverted9106).incrementAndGet()
        // V5.0.9738 — which input was missing, by the quote's kind (26 Dec: 4,204 of 7,816 reads unpriced, cause not shown)
        if (f == null) unpricedWhy9738.computeIfAbsent(when {
            q == null -> "NO_QUOTE_MINT"
            dec == null -> "NO_DECIMALS:" + kind8952(q)
            else -> "NO_RATE:" + kind8952(q)
        }) { AtomicLong(0L) }.incrementAndGet()
        return f
    }

    /** The quote mint a trade or swap of [baseMint] named (null: none heard, or SOL). */
    internal fun verifiedPairQuote9290(mint: String): Boolean = byQuote9105[mint]?.let { it.priced.get() > 0 && it.coins.isNotEmpty() } == true
    internal fun pairRate9290(mint: String, nowMs: Long): Double = byQuote9105[mint]
        ?.takeIf { nowMs - it.rateAt in 0L..QUOTE_FRESH_MS_8952 }?.rate?.takeIf { it.isFinite() && it > 0 } ?: Double.NaN

    fun quoteMintOf9105(baseMint: String): String? = quoteOf9105[baseMint.trim()]

    /** Report: each quote asset by mint — its coins, its converted and unconverted events, its last SOL rate and that rate's age. */
    fun pairedLine9105(nowMs: Long = System.currentTimeMillis()): String {
        val rows = byQuote9105.entries.sortedByDescending { it.value.priced.get() + it.value.unpriced.get() + it.value.noDecimals.get() }
        return "pairedQuotes9105[assets=${rows.size} coins=${quoteOf9105.size} " + rows.take(12).joinToString(" ") { (m, q) ->
            val age = if (q.rateAt > 0L) "${(nowMs - q.rateAt) / 1000}s" else "-"
            "${m.take(6)}..${m.takeLast(4)}{${kind8952(m)} coins=${q.coins.size} priced=${q.priced.get()} unpriced=${q.unpriced.get()} " +
                "noDecimals=${q.noDecimals.get()} rate=${if (q.rate.isFinite()) "%.6g".format(java.util.Locale.US, q.rate) else "-"}SOL age=$age}"
        }.ifBlank { "-" } + " " + fullMints9515(rows.take(12).map { it.key to it.value.coins }) + " " +
            (try { PumpSwapTape8307.pairedLine9515() } catch (_: Throwable) { "quoteRateBy9515{-}" }) +
            " rule=a paired coin's trades are converted at its quote asset's own chain price (its SOL pool, else its " +
            "USDC / USDT pool x SOL/USD); unpriced = no rate under 60 s old or an event over 15 s old]"
    }

    /**
     * V5.0.9515 — pure: each listed quote asset by its full mint with its coins' full mints (the first [FULL_BASES_9515]),
     * so a paired coin can be read coin by coin from the report.
     */
    private const val FULL_BASES_9515 = 4
    internal fun fullMints9515(rows: List<Pair<String, Collection<String>>>): String =
        "pairedMints9515{" + rows.joinToString(" ; ") { (quote, coins) ->
            "$quote=[${coins.take(FULL_BASES_9515).joinToString(",")}${if (coins.size > FULL_BASES_9515) ",+${coins.size - FULL_BASES_9515}" else ""}]"
        }.ifBlank { "-" } + "}"

    // ── V5.0.9890 (R700) §EVERY_QUOTE_PUMP_FUN_ALLOWS_IS_KNOWN_FROM_ITS_OWN_ACCOUNT — owner, 28 Dec: "still no new paired tokens
    //    on pump tuned to crypto and stocks". pump.fun lists the assets a coin may be quoted in on chain, in its QuoteControl
    //    account (pump PDA ["quote-control"]; pump.json QuoteControl {admin, reserves_admin, _reserved[32], mints:
    //    Vec<QuoteControlMint {mint, initial_virtual_quote_reserves u64}>}). AATE read none of it: a stock or major was priced only
    //    after one of its trades had already missed a rate, so a launch on a quiet asset was born unpriced and dropped (29 Dec
    //    04:46: notSolQuoted=18 of 66 paired launches; unpricedWhy9738 NO_RATE:OTHER=2046). The list is read at start and every
    //    30 min, and PumpSwapTape8307.warmQuotes9726 keeps every listed asset's rate and decimals warm from then on. ──
    internal const val QUOTE_CONTROL_9890 = "6z6GDdfb2AjR9ZhJmAUQ5cipJCVxQvLJhB2H8mCwTFBP"
    private val QUOTE_CONTROL_DISC_9890 = byteArrayOf(56, 244.toByte(), 35, 238.toByte(), 193.toByte(), 213.toByte(), 162.toByte(), 201.toByte())
    private const val QUOTE_CONTROL_EVERY_MS_9890 = 30L * 60_000L
    private const val QUOTE_CONTROL_RETRY_MS_9890 = 60_000L
    @Volatile private var listed9890: List<String> = emptyList()
    @Volatile private var listedReadAt9890 = 0L
    @Volatile private var listedAskedAt9890 = 0L
    private val listedReading9890 = java.util.concurrent.atomic.AtomicBoolean(false)
    private val listedReads9890 = AtomicLong(0L)
    private val listedFails9890 = AtomicLong(0L)

    /** Pure: the quote mints a QuoteControl account's [data] lists, in its own order; null when [data] is not one. */
    internal fun quoteControlMints9890(data: ByteArray?): List<String>? {
        if (data == null || data.size < 108) return null
        for (i in 0 until 8) if (data[i] != QUOTE_CONTROL_DISC_9890[i]) return null
        val n = (data[104].toLong() and 0xFF) or ((data[105].toLong() and 0xFF) shl 8) or
            ((data[106].toLong() and 0xFF) shl 16) or ((data[107].toLong() and 0xFF) shl 24)
        if (n < 0L || n > 4_096L || 108L + n * 40L > data.size) return null
        return (0 until n.toInt()).mapNotNull { k ->
            try { com.lifecyclebot.engine.truth.AddressText9729.at(data, 108 + k * 40) } catch (_: Throwable) { null }
        }.filter { it.isNotBlank() && it != ZERO_KEY_8952 }
    }

    /** Every quote asset pump.fun lists, as last read (empty until the first read lands). */
    fun listedQuotes9890(): List<String> = listed9890

    private val controlHttp9890: okhttp3.OkHttpClient by lazy {
        SharedHttpClient.builder().connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS).callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    /** PumpSwapTape8307.warmQuotes9726: reads the list off the caller's thread when it is due (start, then every 30 min). */
    internal fun readQuoteControlIfDue9890(nowMs: Long) {
        val due = if (listedReadAt9890 == 0L) nowMs - listedAskedAt9890 !in 0L until QUOTE_CONTROL_RETRY_MS_9890
            else nowMs - listedReadAt9890 !in 0L until QUOTE_CONTROL_EVERY_MS_9890
        if (!due || !listedReading9890.compareAndSet(false, true)) return
        listedAskedAt9890 = nowMs
        try {
            Thread({
                try {
                    val res = KeylessRpc8359.post8359(controlHttp9890, "getAccountInfo",
                        org.json.JSONArray().put(QUOTE_CONTROL_9890).put(org.json.JSONObject().put("encoding", "base64").put("commitment", "confirmed")),
                        "9890", maxRungs = 3)
                    val mints = quoteControlMints9890(com.lifecyclebot.engine.truth.OnChainDepth8038.accountData8418(res?.optJSONObject("value")))
                    if (mints == null) listedFails9890.incrementAndGet()
                    else { listed9890 = mints; listedReadAt9890 = System.currentTimeMillis(); listedReads9890.incrementAndGet() }
                } catch (_: Throwable) { listedFails9890.incrementAndGet() } finally { listedReading9890.set(false) }
            }, "quote-control-9890").apply { isDaemon = true }.start()
        } catch (_: Throwable) { listedReading9890.set(false) }
    }

    internal fun setListedForTest9890(mints: List<String>) { listed9890 = mints; listedReadAt9890 = System.currentTimeMillis() }

    fun statusLine8952(): String =
        "quoteTruth8952[events{quoteLayout=${quoteLayout.get()} legacyLayout=${legacyLayout.get()}} nonSol{" +
            byKind.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" } +
            "} nonSolMints=${nonSol.size} listedQuotes9890{assets=${listed9890.size},reads=${listedReads9890.get()},fails=${listedFails9890.get()}} pairRestore=${if (loaded9107) "LOADED" else "UNAVAILABLE"}:${pairFailure9320 ?: "OK"}:skipped9896=${restoreSkipped9896} solCurveWritesRefused=${curveWritesRefused.get()} accountReads9106{converted=${lamportReadsConverted9106.get()},unpriced=${lamportReadsUnpriced9106.get()}} unpricedWhy9738{${unpricedWhy9738.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} rule=a pump.fun curve is read in its own " +
            "quote: USDC via SOL/USD, a pump.fun quote coin via its own chain price; the 30-SOL curve math never runs on a non-SOL " +
            "curve; an unpriced quote is dropped, never read as SOL]"

    internal fun resetForTest8952() {
        nonSol.clear(); convertedPx.clear(); byKind.clear(); legacyLayout.set(0L); quoteLayout.set(0L); curveWritesRefused.set(0L)
        byQuote9105.clear(); quoteOf9105.clear(); lamportReadsConverted9106.set(0L); lamportReadsUnpriced9106.set(0L); unpricedWhy9738.clear()
        loaded9107 = true; loading9107.set(true); savedAt9107 = Long.MAX_VALUE / 2
        dirty9107 = false; saveAttempt9320 = 0L; loadAttempt9320 = 0L; pairFailure9320 = null; restoreSkipped9896 = 0
    }
}
