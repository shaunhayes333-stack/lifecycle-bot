package com.lifecyclebot.engine.truth

import org.json.JSONObject

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.8877 §EVERY_DECISION_IS_READ_AT_THE_HOUR (plan W8, first step) — owner, 20 Nov: "its just aate doesn't trade past 5
 * minutes for some reason" / "there are 60,000% profit opportunities out there".
 *
 * Every learner of the meme stack is taught at the lane's 5- or 15-minute target: the edge dataset holds that one horizon,
 * so no export could say which decisions became runners over the following hour, or whether a learner graded at the hour
 * would rank them differently. ForwardReturnLabeler7731 already reads every eligible decision at 60 minutes (the "240"
 * slot) and tracks its peak and the highest level held 20 s; those reads reached only the lane / stage tallies.
 *
 * Now each 60-minute read is also written as one research row — the decision's own facts (lane, admitted, stage, setup,
 * forecast, V3 score, cap, pool, cost, the refusal it met) beside the hour's net and gross, its peak, the highest level held
 * and the deepest dip — to its own file, exported beside the edge dataset. Its own file and its own line budget: the edge
 * dataset's 60,000-line window, which every learner trains on, is not spent on it. The base, agreement and lane research
 * pockets now read it through the shared evidence-quality contract; it is not the Edge/MIND training dataset. A decision whose
 * mark never moved (a lost mark) writes nothing here, as it books nothing; since 8983 ResearchFollow8884 reads it at the
 * hour instead and writes its row (priced, or NO_PRICE).
 */
object ResearchRows8877 {
    const val FILE_8877 = "edge_research_8877.jsonl"
    // V5.0.8991 — about a week (was 60,000 / 45,000, set when a decision wrote one row; with its 4 h and 24 h rows the
    // file spanned 2.3 days: the 24 Nov export held 64,519 lines for decisions 22 Nov 04:38 - 24 Nov). ~28,000 lines a day.
    private const val MAX_LINES_8877 = 210_000
    private const val KEEP_LINES_8877 = 180_000
    private const val CHECK_EVERY_8877 = 5_000L
    private val written = AtomicLong(0L)
    private val failed = AtomicLong(0L)
    private val quarantined9043 = AtomicLong(0L)
    @Volatile private var lastAtMs = 0L
    private val io = com.lifecyclebot.util.AppDispatchers.lowPriorityPersistence

    internal data class FollowRow9320(val receipt: String, val line: String, val observedAtMs: Long = 0L)
    internal data class FiledFollow9320(val line: String, val observedAtMs: Long, val appended: Boolean)
    private const val FOLLOW_RECEIPT_9320 = "followReceipt9320"
    private const val FOLLOW_FILED_AT_9320 = "followFiledAt9320"
    private const val FOLLOW_PREPARED_AT_9320 = "followPreparedAt9320"

    /** A bounded negative lookup accelerator, never proof that a row exists. Positive matches are checked against the
     * retained research file. It uses 1 MiB of bits, rather than retaining another copy of every row or receipt String. */
    internal class FollowIndex9320 {
        private val bits = java.util.BitSet(1 shl 23)
        private var path = ""
        private var length = -1L
        private var modified = -1L
        private fun offsets(receipt: String): IntArray = IntArray(4) { receipt.substring(it * 8, it * 8 + 8).toLong(16).toInt() and ((1 shl 23) - 1) }
        fun add(receipt: String) { offsets(receipt).forEach { bits.set(it) } }
        fun maybe(receipt: String): Boolean = offsets(receipt).all { bits[it] }
        fun invalidate() { path = ""; length = -1L; modified = -1L; bits.clear() }
        fun ensure(file: File) {
            if (path == file.absolutePath && length == file.length() && modified == file.lastModified()) return
            invalidate()
            if (file.exists()) file.forEachLine { receiptOf9320(it)?.let(::add) }
            remember(file)
        }
        fun remember(file: File) { path = file.absolutePath; length = file.length(); modified = file.lastModified() }
        fun ordinaryAppend(file: File, line: String, beforeLength: Long, beforeModified: Long, writtenBytes: Int) {
            // Only our exact append can extend a known index. An external append/replacement since ensure must
            // cause a rebuild; adopting its new length without reading its receipts would create false negatives.
            if (path != file.absolutePath || length != beforeLength || modified != beforeModified ||
                writtenBytes < 0 || file.length() != beforeLength + writtenBytes.toLong()) {
                invalidate(); return
            }
            receiptOf9320(line)?.let(::add); remember(file)
        }
    }
    private val followIndex9320 = FollowIndex9320() // only the existing research writer owns it

    internal fun receiptOf9320(line: String): String? {
        val prefix = "\"$FOLLOW_RECEIPT_9320\":\""
        val at = line.indexOf(prefix).takeIf { it >= 0 }?.plus(prefix.length) ?: return null
        if (at + 64 >= line.length || line[at + 64] != '"') return null
        return line.substring(at, at + 64).takeIf { id -> id.all { it in '0'..'9' || it in 'a'..'f' } }
    }

    private fun prepareFollow9320(line: String): String {
        val safe = ResearchEvidence9043.annotate9043(line)
        if (safe.contains("\"quality9043\":\"QUARANTINED\"")) quarantined9043.incrementAndGet()
        return try { LaneGrade9077.stamp9077(stamp9075(safe)) } catch (_: Exception) { stamp9075(safe) }
    }

    /** The research file is the receipt owner. A retry uses the exact already-filed row, including its original clock,
     * rather than recomputing a different grade at the retry time. A failed/partial append never acknowledges its OUT. */
    internal fun appendFollowBatch9320(file: File, incoming: List<FollowRow9320>, nowMs: Long,
                                      index: FollowIndex9320 = followIndex9320,
                                      prepare: (String) -> String = ::prepareFollow9320,
                                      append: (File, List<String>) -> Unit = ::appendRows9320): List<FiledFollow9320>? {
        var originalLength = -1L
        return try {
            require(nowMs > 0L)
            val unique = LinkedHashMap<String, FollowRow9320>()
            incoming.forEach { row ->
                require(row.receipt.length == 64 && row.receipt.all { it in '0'..'9' || it in 'a'..'f' })
                val old = unique.putIfAbsent(row.receipt, row)
                require(old == null || old.line == row.line)
            }
            index.ensure(file)
            val wanted = unique.keys.filterTo(HashSet()) { index.maybe(it) }
            val found = HashMap<String, FiledFollow9320>()
            if (wanted.isNotEmpty() && file.exists()) file.forEachLine { line ->
                val receipt = receiptOf9320(line)
                if (receipt != null && receipt in wanted) {
                    val row = try { JSONObject(line) } catch (_: Exception) { null }
                    if (row != null) {
                        val observed = row.getLong(FOLLOW_FILED_AT_9320); require(observed > 0L)
                        val prior = found.putIfAbsent(receipt, FiledFollow9320(line, observed, false))
                        require(prior == null || prior.line == line)
                    }
                }
            }
            val fresh = unique.filterKeys { it !in found }.mapValues { (receipt, row) ->
                val observed = if (row.observedAtMs > 0L) row.observedAtMs else nowMs
                require(observed <= nowMs)
                FiledFollow9320(JSONObject(prepare(row.line)).put(FOLLOW_RECEIPT_9320, receipt)
                    .put(FOLLOW_PREPARED_AT_9320, observed).put(FOLLOW_FILED_AT_9320, nowMs).toString(), nowMs, true)
            }
            originalLength = file.length()
            // Even an exact duplicate is synced before ACK; finding bytes in a cache alone is not durability.
            append(file, fresh.values.map { it.line })
            fresh.keys.forEach(index::add); index.remember(file)
            unique.keys.map { found[it] ?: fresh.getValue(it) }
        } catch (_: Throwable) {
            if (originalLength >= 0L) try { java.io.RandomAccessFile(file, "rw").use { it.setLength(originalLength); it.fd.sync() } } catch (_: Throwable) {}
            index.invalidate(); failed.incrementAndGet(); null
        }
    }

    private fun appendRows9320(file: File, rows: List<String>) {
        java.io.RandomAccessFile(file, "rw").use { out ->
            val size = out.length()
            if (rows.isNotEmpty() && size > 0L) {
                out.seek(size - 1L)
                val terminated = out.read() == '\n'.code
                out.seek(size)
                // Preserve an interrupted old tail as raw evidence; do not concatenate the next valid JSON onto it.
                if (!terminated) out.write('\n'.code)
            } else out.seek(size)
            rows.forEach { out.write((it + "\n").toByteArray(Charsets.UTF_8)) }
            out.fd.sync()
        }
    }

    /** Completion means the existing research file durably owns the rows, not that an enqueue succeeded or a trade
     * executed. Its ordinary consumer replay paths rebuild from that file; duplicate delivery does not append again. */
    internal fun noteFollowBatch9320(rows: List<FollowRow9320>, nowMs: Long, complete: (Boolean) -> Unit) {
        try { io.execute {
            // Grading/stamping happens on this worker, so a delayed queue cannot claim those facts were available at
            // intake. Preserve the preparation clock separately and publish with this actual writer-read clock.
            val filedAt = maxOf(nowMs, System.currentTimeMillis())
            val result = file8877()?.let { appendFollowBatch9320(it, rows, filedAt) }
            if (result == null) { complete(false); return@execute }
            for (stored in result) {
                val line = stored.line
                try { AuthorityTable8887.ensureStarted8887() } catch (_: Throwable) {}
                try { BasePocket8904.learnLine8904(line) } catch (_: Throwable) {}
                try { AgreementPocket8874.learnLine8929(line) } catch (_: Throwable) {}
                try { LanePocket8934.learnLine8934(line) } catch (_: Throwable) {}
                try { FilterLedger9078.learn9078(line) } catch (_: Throwable) {}
                val row = JSONObject(line)
                try { CoinGrades9286.outcome(row, stored.observedAtMs)?.let(CoinGrades9286::note) } catch (_: Throwable) {}
                try { ScoreLedger9121.observeFiled(row) } catch (_: Throwable) {}
                // Retried rows restore the journal's idempotent in-memory historical view; do not append a second
                // SharedRunnerLab journal record. Its existing research-file restore also covers restart gaps.
                try { if (stored.appended) SharedRunnerLab9051.note(line) else SharedRunnerLab9051.restore9098(row) } catch (_: Throwable) {}
                if (stored.appended) { written.incrementAndGet(); lastAtMs = filedAt }
            }
            complete(true)
            if (result.any { it.appended } && written.get() % CHECK_EVERY_8877 < result.size)
                file8877()?.let { try { trim8877(it) } catch (_: Throwable) { failed.incrementAndGet() } }
        } } catch (_: Throwable) { failed.incrementAndGet(); complete(false) }
    }

    // ── V5.0.8983 §A_DEAD_COIN_IS_A_ROW ──
    // Owner, 24 Nov 12:11: "nope. much worse". The 11:52 capture: the authority table's 1 h cells held 0 unpriced reads in
    // every lane (MOONSHOT n1158, EXPRESS n901, CORE n1264) against 9 % at 4 h and 15 % at 24 h, while the labeler's own
    // hour tallies lost 26-28 % of meme decisions (lanes60 MOONSHOT lost=340 of 1300, EXPRESS 356, CORE 353, MANIPULATED 369):
    // a decision whose mark was lost wrote no hour row (ForwardReturnLabeler7731 returned before note8877) and no 4 h / 24 h
    // wait. Every pocket was therefore mined on the coins that were still priced an hour later. Since 8983 such a decision is
    // read at the hour by ResearchFollow8884 (Jupiter); a coin Jupiter cannot price writes a NO_PRICE row, and a pocket counts
    // that row as the authority table already does for its PAYS verdict: everything lost ([UNPRICED_NET_8983]).
    //
    // V5.0.8992 §AN_UNPRICED_READ_IS_NOT_A_LOSS — the 23:24 capture on 5.0.8990: every lane pocket read "proven{… none}",
    // the base pocket's proof NONE, the agreement pocket's research NONE. Measured on that capture's research file, the
    // cohort the pockets are made of (off-pump, v3 >= 35, decided since 24 Nov): 74 rows the labeler priced itself, mean
    // +25.1 % (69 % up); 46 lost-mark rows Jupiter did price, mean +165.9 %, median +2.2 % (57 % up); 169 lost-mark rows
    // Jupiter could not price. Jupiter failed on about 79 % of that cohort against about 9 % elsewhere, and the lost-mark
    // rows it did price were not dead: the failure is Jupiter's coverage of young pools, and 8983 scored each one as the
    // whole stake lost, which buried every pocket. An unpriced read is therefore what it is — no reading: it is not filed
    // by any pocket. The row is still written and still counted ([unpricedSeen8992]), so the gap stays visible, and the
    // read itself is now asked of the chain first where a pool is known (ForwardReturnLabeler7731.stateMark8989).
    private const val UNPRICED_PREFIX_8983 = "NO_PRICE_JUP_8884:"
    private val unpricedSeen8992 = AtomicLong(0L)
    private val quarantinedSeen9043 = AtomicLong(0L)

    /** Pure: a research row's net for a pocket: its net, else NaN (not a reading — an unpriced or late read is unknown). */
    fun rowNet8983(o: org.json.JSONObject): Double {
        val read = ResearchEvidence9043.read9043(o)
        if (read.quality == ResearchEvidence9043.Quality.UNPRICED) unpricedSeen8992.incrementAndGet()
        if (read.quality == ResearchEvidence9043.Quality.QUARANTINED) quarantinedSeen9043.incrementAndGet()
        // V5.0.9191 — an hour that accepted too few marks to see its own low is not a read
        if (underObserved9191(o.optJSONObject("diag8891")?.let { if (it.has("accepted")) it.optInt("accepted", -1) else -1 } ?: -1)) {
            underObservedSeen9191.incrementAndGet()
            return Double.NaN
        }
        // V5.0.9415 — a row that ends exactly at its own peak with no low seen is not a read either (frozenHigh9415)
        // superseded by V5.0.9461 — a runner's row (high at or past the target exit's arm) is graded at the target exit's trail
        // line from its own observed high, never dropped; below the arm the target exit had not armed and the row stays unknown.
        // V5.0.9462 — an unpriced, late or quarantined row stays unknown whatever its shape (9461 graded a quarantined vault
        // artifact that happened to end at its own high: Aate9043AuthorityCohortTest)
        if (!read.net.isFinite()) return Double.NaN
        if (frozenHigh9415(o)) { frozenHighSeen9415.incrementAndGet(); return frozenHighNet9461(o) }
        return read.net
    }

    /**
     * V5.0.9191 §AN_HOUR_THAT_SAW_THREE_PRICES_DID_NOT_SEE_ITS_LOW — 2 Dec: 巴菲特's hour row accepted 3 marks and booked +2.4 %
     * with a low of 0.0 while the live position lost 97.07 % inside that hour; BUFFETT's row accepted 1 mark (low 0.0). In the
     * owner's 12:18 export the PumpSwap pocket's rows by accepted marks: 0-3 mean net +44.1 % rug 11.8 % (n17), 4-10 +12.9 %
     * rug 31.2 % (n32), 11-30 +14.3 % rug 21.9 % (n32), 31+ +1.0 % rug 36.4 % (n11) — the fewer the marks, the rosier the row.
     * A row whose label accepted [MIN_ACCEPTED_9191] marks or fewer is unknown to every pocket that reads rows through here
     * (as an unpriced row is); a row with no diag (the shipped seed) is read as before. Pure.
     */
    internal const val MIN_ACCEPTED_9191 = 3
    internal fun underObserved9191(accepted: Int): Boolean = accepted in 0..MIN_ACCEPTED_9191
    private val underObservedSeen9191 = java.util.concurrent.atomic.AtomicLong(0L)

    // ── V5.0.9415 §A_ROW_THAT_ENDS_AT_ITS_OWN_HIGH_IS_NOT_EVIDENCE — owner, 11 Dec 05:09 ("back test everything"); Base44 P1-11.
    // Backtest on bank part 1 (11 Dec 03:42, edge_research_8877, 68 h, first row per coin x lane x horizon, PRICED): 16.5 % of
    // hour rows end exactly at their own peak with no low seen (SetupBand9342.frozenHigh9348) - their last accepted mark is a
    // median ~52 min before the horizon's end, so what came after the high was never seen. Every positive pocket rests on them:
    // CORE liquidity $20-100k at 1 h reads +12.4+-11.7 % (n374) with them and -8.4+-2.7 % (n324) without (the 50 frozen rows
    // average +146.5 %); CYCLIC $20-100k +5.4 -> -1.8; MOONSHOT / EXPRESS / SHITCOIN $10-50k turn from -4..-9 % to -18..-22 %.
    // The pockets that were "proven" on them (CORE, CYCLIC) served coins into a zone that loses. Such a row is now UNKNOWN for
    // every reader of this net (lane pockets, setup bands, base / agreement pockets, the score ledger), counted, never a win.
    // A witnessed early target or stop (the row's own runner path) is unaffected: that is graded on its own clock elsewhere.
    private val frozenHighSeen9415 = java.util.concurrent.atomic.AtomicLong(0L)

    /** Pure (V5.0.9415): the row ended exactly at its own peak (> +10 %) with no low seen. */
    // ── V5.0.9461 §A_RUNNER_ROW_IS_GRADED_AT_ITS_TRAIL — owner, 12 Dec 22:48 / 23:02 / 13 Dec 00:33: the data was read to make the
    // runners disappear. 9415 made every row that ends at its own high UNKNOWN, so the coins still running at their last mark -
    // the runners the bot exists to hold - left every pocket, band and ledger, and the averages that remained were the coins that
    // died. The target exit (EdgeTruth9248: stop 15, trail 15 % off the high once +25 %) on a coin last seen at its high has at
    // least the trail line from that high: a runner's frozen row is graded there, less its own round trip (gross - net, else
    // [FROZEN_COST_PCT_9461]). A frozen row whose high is under the arm is a coin the target exit had not armed on: unknown. ──
    internal const val FROZEN_ARM_PCT_9461 = 25.0
    internal const val FROZEN_GIVE_PCT_9461 = 15.0
    internal const val FROZEN_COST_PCT_9461 = 3.0
    private val frozenRunnerGraded9461 = java.util.concurrent.atomic.AtomicLong(0L)
    internal fun frozenHighNet9461(o: org.json.JSONObject): Double {
        fun d(k: String) = if (!o.has(k) || o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        val peak = d("peakPct")
        if (!peak.isFinite() || peak < FROZEN_ARM_PCT_9461) return Double.NaN
        val cost = (d("gross") - d("net")).takeIf { it.isFinite() && it >= 0.0 } ?: FROZEN_COST_PCT_9461
        frozenRunnerGraded9461.incrementAndGet()
        return ((1.0 + peak / 100.0) * (1.0 - FROZEN_GIVE_PCT_9461 / 100.0) - 1.0) * 100.0 - cost
    }

    internal fun frozenHigh9415(o: org.json.JSONObject): Boolean {
        fun d(k: String) = if (!o.has(k) || o.isNull(k)) Double.NaN else o.optDouble(k, Double.NaN)
        return SetupBand9342.frozenHigh9348(d("gross"), d("peakPct"), d("minPct"))
    }

    /** One line: unpriced reads the pockets met and did not file (each mine pass re-reads the file, so this is a running tally). */
    fun unpricedLine8992(): String = "researchUnpriced8992[notFiled=${unpricedSeen8992.get()} quarantinedReads9043=${quarantinedSeen9043.get()} underObserved9191(<=${MIN_ACCEPTED_9191}marks)=${underObservedSeen9191.get()} endsAtOwnHigh9415=${frozenHighSeen9415.get()} runnerFrozenAtTrail9461=${frozenRunnerGraded9461.get()} rule=UNKNOWN_NOT_MINUS_100]"

    /**
     * V5.0.8990 §THE_PROVEN_POCKETS_SHIP_WITH_THE_BUILD — owner, 24 Nov 22:14: "the proven pockets. shouldn't they become from
     * trade one spec logic once nailed down?? remember we want a bot that starts super super smart and very good at
     * trading then just gets better and better over time." The pockets (lane, base, agreement) are mined from this file's
     * hour rows; the file lives on the device, so an install with no file — a new phone, cleared data — starts with no
     * pocket and needs a day of its own rows before one proves. The owner's own rows (13,022 hour reads of the meme and
     * hour lanes, 22-24 Nov 2026, the diagnostics dropped) now ship in the build ([SEED_ASSET_8990], gzip line JSON, the
     * same row format). Each pocket reads them first, then the device's file: the same miners, the same proof bars, and
     * every window keeps its newest coins, so the device's own rows join and then displace the shipped ones. A shipped
     * pocket is evidence like any other: every gate still decides, and its door answers for its live closes (8985).
     */
    // V5.0.8992 — the 23:24 capture (5.0.8990): researchSeed8990[linesRead=0]. The asset was named ".jsonl.gz"; the read
    // failed without a trace (its counter is not a report line). The asset is now a ".bin" (the same gzip bytes: no build
    // step treats that extension), the reader accepts gzip or plain lines by the stream's own magic, and the report line
    // names how the last read ended.
    const val SEED_ASSET_8990 = "research_seed_8990.bin"
    private val seedLines8990 = AtomicLong(0)
    @Volatile private var seedLast8992 = "not read yet"

    /** Pure (V5.0.8992): [raw] as text lines — gunzipped when it starts with the gzip magic (1f 8b), else as it is. */
    internal fun seedReader8992(raw: java.io.InputStream): java.io.BufferedReader {
        val pb = java.io.PushbackInputStream(java.io.BufferedInputStream(raw, 64 * 1024), 2)
        val head = ByteArray(2)
        var got = 0
        while (got < 2) { val k = pb.read(head, got, 2 - got); if (k <= 0) break; got += k }
        if (got > 0) pb.unread(head, 0, got)
        val gz = got == 2 && head[0] == 0x1f.toByte() && head[1] == 0x8b.toByte()
        return (if (gz) java.util.zip.GZIPInputStream(pb, 64 * 1024) else pb).bufferedReader(Charsets.UTF_8)
    }

    /** Each line of the shipped seed to [each]; the lines read (0 when the asset or the context is missing). */
    fun forEachSeedLine8990(open: () -> java.io.InputStream? = { com.lifecyclebot.AATEApp.appContextOrNull()?.assets?.open(SEED_ASSET_8990) },
                            each: (String) -> Unit): Int {
        var n = 0
        try {
            val raw = open()
            if (raw == null) { seedLast8992 = "no app context"; return 0 }
            seedReader8992(raw).useLines { lines ->
                lines.forEach { l -> if (l.isNotBlank()) { n++; try { each(l) } catch (_: Throwable) {} } }
            }
            seedLast8992 = "ok"
        } catch (t: Throwable) {
            seedLast8992 = "FAILED ${t.javaClass.simpleName}: ${t.message.orEmpty().take(60)} after $n lines"
            try { com.lifecyclebot.engine.PipelineHealthCollector.labelInc("RESEARCH_SEED_8990_READ_FAILED") } catch (_: Throwable) {}
        }
        seedLines8990.addAndGet(n.toLong())
        return n
    }
    fun seedLine8990(): String = "researchSeed8990[linesRead=${seedLines8990.get()} last=$seedLast8992 asset=$SEED_ASSET_8990 rule=the shipped hour rows are read by each pocket before the device's own file; the device's rows displace them as its windows fill]"

    fun file8877(): File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { File(it, FILE_8877) } } catch (_: Throwable) { null }

    /** Pure: one research row (JSON, NaN as null). */
    fun line8877(atMs: Long, horizonMs: Long, mint: String, lane: String, admitted: Boolean, stage: String, setup: String,
                 pred: Double, v3: Double, mcapUsd: Double, liqUsd: Double, costPct: Double, net: Double, gross: Double,
                 peakPct: Double, heldPeakPct: Double, minPct: Double, reason: String, diag: String = "", flow: String = "",
                 ageMin: Double = Double.NaN, path: String = "", priceProof9043: String = "", labelRecipe9043: String = "",
                 precursor9049: String = "", runnerPath9049: String = "", mode9347: String = "",
                 observationMs9480: Long? = null, clockBasis9480: String = ""): String {
        fun n(v: Double) = if (v.isFinite()) "%.6g".format(java.util.Locale.US, v) else "null"
        fun s(v: String, max: Int) = v.replace("\\", "").replace("\"", "").take(max)
        return "{\"t\":$atMs,\"horizonMs\":$horizonMs,\"mint\":${org.json.JSONObject.quote(s(mint, mint.length))},\"lane\":\"${s(lane, 32)}\",\"admitted\":$admitted," +
            "\"stage\":\"${s(stage, 32)}\",\"setup\":\"${s(setup, setup.length)}\",\"pred\":${n(pred)},\"v3\":${n(v3)},\"mcap\":${n(mcapUsd)}," +
            "\"liq\":${n(liqUsd)},\"cost\":${n(costPct)},\"net\":${n(net)},\"gross\":${n(gross)},\"peakPct\":${n(peakPct)}," +
            "\"heldPeakPct\":${n(RunnerResearchContract9050.heldPeak(reason, heldPeakPct))},\"minPct\":${n(minPct)},\"reason\":\"${s(reason, 80)}\"" +
            (if (RunnerResearchContract9050.sampledEndpoint(reason)) ",\"pathKind9050\":\"${RunnerResearchContract9050.ENDPOINT_ONLY}\"" else "") +
            ",\"originalReason9043\":" + org.json.JSONObject.quote(ResearchEvidence9043.originalReason9043(reason)) +
            (if (priceProof9043.startsWith("{") && priceProof9043.endsWith("}")) ",\"priceProof9043\":$priceProof9043" else "") +
            (if (labelRecipe9043.isNotBlank()) ",\"labelRecipe9043\":$labelRecipe9043,\"labelRecipeOrigin9043\":\"DECISION_FROZEN\""
             else ",\"labelRecipeOrigin9043\":" + org.json.JSONObject.quote(ForwardLabelRecipe9043.LEGACY)) +
            // V5.0.9002 — the coin's age at the decision, when it was known (LanePocket8934 mines it per lane)
            (if (ageMin.isFinite() && ageMin >= 0.0) ",\"age\":${n(ageMin)}" else "") +
            // V5.0.9347 — the trading mode the executor would have filed the coin under at the decision (SetupBand9342 mines it)
            (SetupBand9342.modeKey9347(mode9347).let { if (it.isNotEmpty()) ",\"mode9347\":\"$it\"" else "" }) +
            // V5.0.8891 — the hour read's path diagnostics (ForwardReturnLabeler7731.diagJson8891), when the labeler gives them
            (if (diag.startsWith("{") && diag.endsWith("}")) ",\"diag8891\":$diag" else "") +
            // V5.0.9013 — the hour's path: the low before the peak, when the peak came, the give-back after it (pathJson9013)
            (if (path.startsWith("{") && path.endsWith("}")) ",\"path9013\":$path" else "") +
            // V5.0.8924 — the buyer flow at the decision, when it was read
            (if (flow.startsWith("{") && flow.endsWith("}")) ",\"flow8924\":$flow" else "") +
            (if (observationMs9480 != null) ",\"observationMs9480\":$observationMs9480,\"clockBasis9480\":\"${s(clockBasis9480, 24)}\"" else "") +
            (if (precursor9049.startsWith("{") && precursor9049.endsWith("}")) ",\"precursor9049\":$precursor9049" else "") +
            (if (runnerPath9049.startsWith("{") && runnerPath9049.endsWith("}")) ",\"runnerPath9049\":$runnerPath9049" else "") + "}"
    }

    /**
     * V5.0.9013 §A_ROW_SAYS_WHICH_CAME_FIRST — owner, 25 Nov 19:57: "both" (the crypto rows carrying what their specialist
     * saw, and the rows carrying the price path). The 9012 audit could not grade a stop, a profit lock or a top-up for any
     * lane: a row held the hour's low and its peak but not their order, so "stop 20 % / take 50 %" was undecidable whenever
     * both were touched. The labeler already keeps the three facts that decide it for every observation and wrote none of
     * them: the lowest gross BEFORE the peak ([dipBeforePeakPct], ForwardReturnLabeler7731 dipBeforePeak7962), when the
     * peak was set ([peakAfterMs] after the decision) and the give-back five minutes after the peak ([giveback5Pct]). With
     * them a stop of S and a target of T resolve exactly: the stop came first when the dip before the peak reached -S; else
     * the target when the peak reached T; else the low after the peak. Pure; "" when the peak was never dated (a row
     * without a path stays as it was).
     */
    fun pathJson9013(dipBeforePeakPct: Double, peakAfterMs: Long, giveback5Pct: Double): String {
        if (peakAfterMs <= 0L) return ""
        fun n(v: Double) = if (v.isFinite()) "%.6g".format(java.util.Locale.US, v) else "null"
        return "{\"dip\":${n(dipBeforePeakPct)},\"tPeakS\":${peakAfterMs / 1000L},\"gb5\":${n(giveback5Pct)}}"
    }

    /**
     * Pure (V5.0.9013): did a stop of [stopPct] come before a target of [targetPct] on a row's path? null when the row cannot
     * say. Counted for the stop when the price reached it anywhere before its final peak (a target touched, lost and regained
     * reads as stopped: the cautious side).
     */
    fun stopFirst9013(dipBeforePeakPct: Double, peakPct: Double, minPct: Double, stopPct: Double, targetPct: Double): Boolean? {
        if (!(stopPct > 0.0) || !(targetPct > 0.0) || !peakPct.isFinite() || !minPct.isFinite()) return null
        val dip = if (dipBeforePeakPct.isFinite()) dipBeforePeakPct else return if (minPct > -stopPct) false else if (peakPct < targetPct) true else null
        return when {
            dip <= -stopPct -> true          // the stop was touched on the way to the peak
            peakPct >= targetPct -> false    // the target came with the stop untouched
            else -> minPct <= -stopPct       // neither before the peak: the stop only if the low after it reached it
        }
    }

    /**
     * V5.0.8924 §THE_RUNNER_STUDY_NEEDS_THE_BUYERS — owner, 22 Nov 00:39: "do all 5 now". The 8923 study found nothing in the
     * research rows that tells a launch runner (12 of 495 fresh pump.fun decisions ran 4x-100x) from the rest — the rows had no
     * buyer flow. Each hour row now carries the coin's buyer flow AT THE DECISION (BuyerFlow8666's 60 s window: distinct buyers,
     * new buyers in 15 s, buyers a minute, buy share, net SOL, buy-count acceleration, repeat buyers, sustained demand), so the
     * runner study and the authority table can grade them. Pure; "" when the flow was not read.
     */
    fun flowJson8924(v: com.lifecyclebot.engine.market.BuyerFlow8666.View?): String {
        if (v == null) return ""
        fun n(x: Double) = if (x.isFinite()) "%.4g".format(java.util.Locale.US, x) else "null"
        val e = v.evidence9056
        // Legacy manually constructed views remain serializable, but cannot establish receipt/identity evidence.
        if (e != null && !e.validFor(e.cutoffMs, v.atMs)) return ""
        val known = e == null || e.identities60
        val buyers = if (known) v.distinctBuyers60s.toString() else "null"
        val new15 = if (known) v.newBuyers15s.toString() else "null"
        val perMin = if (known) n(v.buyersPerMin) else "null"
        val repeat60 = if (known) v.repeatBuyers60s.toString() else "null"
        val sustained = if (known) v.sustainedDemand.toString() else "null"
        val proof = e?.let {
            ",\"ev9056\":{\"cutoff\":${it.cutoffMs},\"receipt\":${it.receiptMs},\"n\":${it.n60}," +
                "\"b60\":${it.buy60},\"id60\":${it.id60},\"b15\":${it.buy15},\"id15\":${it.id15}," +
                "\"signed\":${it.signed60},\"span\":${it.spanMs},\"b5\":${it.buy5}," +
                "\"net5\":${it.net5},\"net15\":${it.net15},\"netPrev15\":${it.netPrev15}," +
                "\"undated60\":${it.undated60},\"undatedBuy60\":${it.undatedBuy60},\"publicationClock9058\":${it.publicationClock9058}}"
        }.orEmpty()
        return "{\"asOfMs\":${v.atMs},\"buyers60\":$buyers,\"new15\":$new15,\"perMin\":$perMin,\"buyShare\":${n(v.buySharePct)}," +
            "\"netSol60\":${n(v.netSol60s)},\"buyTx15\":${v.buyTx15s},\"buyTxPrev15\":${v.buyTxPrev15s},\"repeat60\":$repeat60," +
            "\"txPerMin\":${n(v.txPerMin)},\"accel\":${n(v.volumeAccelScore)},\"sustained\":$sustained$proof}"
    }

    /** One shared parser for the stamped research flow; old unstamped rows are not proof. */
    internal fun flowEvidence9056(flow: org.json.JSONObject?, decisionMs: Long):
        com.lifecyclebot.engine.market.BuyerFlowEvidence9056.Snapshot? {
        return try {
            if (flow == null) return null
            val e = flow.getJSONObject("ev9056")
            val asOf = flow.getLong("asOfMs")
            val stamp = com.lifecyclebot.engine.market.BuyerFlowEvidence9056.Snapshot(
                e.getLong("cutoff"), asOf, e.getLong("receipt"), e.getInt("n"), e.getInt("b60"),
                e.getInt("id60"), e.getInt("b15"), e.getInt("id15"), e.getInt("signed"),
                e.getLong("span"), e.getInt("b5"), e.getDouble("net5"), e.getDouble("net15"), e.getDouble("netPrev15"),
                e.optInt("undated60",0), e.optInt("undatedBuy60",0), e.optBoolean("publicationClock9058",false))
            stamp.takeIf { it.validFor(decisionMs, asOf) }
        } catch (_: Exception) { null }
    }

    /** Compact immutable decision features from the existing EdgeModel snapshot, never re-read at label time.
     * Full asset identity is retained here (older research rows truncated asset IDs).
     * Legacy/missing features remain absent, and the flow source time is explicit.
     */
    internal fun precursor9049(mint: String, lane: String, atMs: Long, snap: EdgeModel8537.Snap?, flow: String, charts: DecisionCharts9097? = null, observationMode: String? = null): String {
        val o = org.json.JSONObject().put("v", 1).put("assetId", mint).put("lane", lane).put("atMs", atMs)
        val s = snap?.takeIf { it.mint == mint && it.raw.lane == lane && it.atMs == atMs }
        o.put("rawPresent", s != null)
        if (s != null) {
            val r = s.raw
            o.put("source", r.source.take(120)).put("phase", r.phase).put("modelEpoch", s.modelEpoch)
            fun n(k: String, v: Double) { if (v.isFinite()) o.put(k, v) }
            n("age",r.ageMin); n("runup",r.runup); n("pxPeak",r.pxPeak); n("dd",r.dd)
            n("liq",r.liq); n("mcap",r.mcap); n("v3",r.v3); n("pred",s.pred); n("cost",r.costPct)
            n("venue",LearnerColumns8798.valueOf8873(r.ext,"venue"))
            n("bp",r.bp); n("chg5m",r.chg5m); n("chg1h",r.chg1h); n("volAccel",r.volAccel)
            n("holderVel",r.holderVel); n("txVel",r.txVel); n("top",r.top); n("turnover",r.turnover)
            n("newBuyers15s8666",r.newBuyers15s8666)
            // V5.0.9207 — recorded only: the deployer's record as it stood when the coin was first seen, and the curve's
            //    progress at this decision (with age: how fast it filled). Absent when not known; never a zero.
            try {
                CreatorRecord9207.forRow9207(mint)?.let { c -> o.put("crCoins", c.priorCoins).put("crGrad", c.priorGraduated); n("crGapS", c.gapS) }
                CurveProgress9108.reading9108(mint, atMs)?.let { curve ->
                    n("cvProg", CurveProgress9108.fraction9108(curve.realTokens))
                    o.put("cvEventMs9470", curve.atMs).put("cvReceivedMs9470", curve.receivedMs)
                }
            } catch (_: Throwable) {}
            for (k in listOf("agePrice","ageBp","ageChg","ageLiq","ageHolders","secsSincePrint",
                "oppVolAccel","oppTxAccel","oppLiqDelta","buyTx15s","buyTxPrev15s","repeatBuyers60s"))
                n(k, LearnerColumns8798.valueOf8873(r.ext, k))
        }
        // A stale, absent or future observation is not zero demand.
        try {
            if (flow.isNotBlank()) {
                val b = org.json.JSONObject(flow)
                if (atMs - b.optLong("asOfMs") in 0L..20_000L) o.put("flow",b)
            }
        } catch (_: Exception) {}
        charts?.atDecision(mint, atMs)?.let { o.put("charts9097", it) }
        // V5.0.9121 — the whole scoring stack at the decision (unified components, V4, Cortex), within the frozen size
        try {
            ScoreLedger9121.snapshot9121(mint, lane, atMs)?.let { sc ->
                val room9729 = 3_900 - o.toString().length
                if (sc.toString().length < room9729) o.put("sc9121", sc)
                else {
                    val native = JSONObject()
                    for (k in listOf("native.score", "native.scaleMax", "native.setup", "native.signalAt", "native.eligible", "native.confidence", "v4.fragility"))
                        if (sc.has(k)) native.put(k, sc.get(k))
                    if (native.length() > 0 && native.toString().length < room9729)
                        o.put("sc9121", native)
                }
                Unit
            }
        } catch (_: Exception) {}
        val mode = when {
            FdgGate8365.shadowOnly8393() -> "SHADOW"
            observationMode?.uppercase() in setOf("PAPER","LIVE","SHADOW") -> observationMode!!.uppercase()
            FdgGate8365.paperContext8393() != null -> if (FdgGate8365.paperContext8393() == true) "PAPER" else "LIVE"
            com.lifecyclebot.engine.RuntimeModeAuthority.isLive() -> "LIVE"
            else -> "PAPER"
        }
        o.put("mode9286", mode).put("cortexRecipe9286", 3)
        val stack = com.lifecyclebot.engine.cortex.CortexCoinStack9287.describe(mint,mode,atMs)
        if (stack.length() > 0) o.put("stack9287",stack)
        o.put("nativeGrade9286",com.lifecyclebot.engine.cortex.CortexCombiner9122.read(o))
        // V5.0.9729 — written once: the row went to text here three times, whole, to learn its length.
        var text9729 = o.toString()
        if (text9729.length > 4096) { o.remove("charts9097"); text9729 = o.toString() }
        val frozen = text9729.takeIf { it.length <= 4096 } ?: JSONObject().apply {
            for (k in listOf("v","assetId","lane","atMs","rawPresent","pred","v3","liq","mcap","cost",
                "mode9286","cortexRecipe9286","nativeGrade9286","stack9287")) if (o.has(k)) put(k,o.get(k))
        }.toString()
        val shadow9729 = try { SharedRunnerLab9051.prediction(o) } catch (_: Exception) { null } ?: return frozen
        // A new last field: the text already written, with the field appended as the writer would.
        val field9729 = JSONObject().put("shadow9051", shadow9729).toString()
        return (text9729.dropLast(1) + "," + field9729.substring(1)).takeIf { it.length <= 4096 } ?: frozen
    }

    internal fun validPrecursor9049(raw: String, mint: String, lane: String, atMs: Long): String {
        if (raw.isBlank() || raw.length > 4096) return ""
        return try {
            val o = org.json.JSONObject(raw)
            raw.takeIf { o.optInt("v") == 1 && o.optString("assetId") == mint &&
                o.optString("lane") == lane && o.optLong("atMs") == atMs }.orEmpty()
        } catch (_: Exception) { "" }
    }

    /** ForwardReturnLabeler7731.bookTwoForty7944: write one decision's hour read. Never blocks the labeler. */
    fun note8877(line: String, nowMs: Long = System.currentTimeMillis()) {
        // Keep the raw numbers for forensic inspection; the shared read contract makes invalid outcomes unavailable.
        // Apply this on append AND in each reader so a retained historical artifact cannot re-enter a pocket at restart.
        val safeLine = try { ResearchEvidence9043.annotate9043(line) } catch (_: Exception) { failed.incrementAndGet(); return }
        // V5.0.9075 — witness and verdict on the filed row; V5.0.9077 — and the lane's own exit on its chain path
        val stamped9075 = try { LaneGrade9077.stamp9077(stamp9075(safeLine)) } catch (_: Exception) { try { stamp9075(safeLine) } catch (_: Exception) { safeLine } }
        if (safeLine.contains("\"quality9043\":\"QUARANTINED\"")) quarantined9043.incrementAndGet()
        try { AuthorityTable8887.ensureStarted8887() } catch (_: Throwable) {}   // V5.0.8887 — the hourly authority table grades these rows
        try { BasePocket8904.learnLine8904(safeLine) } catch (_: Throwable) {}   // V5.0.8904 — and the base pocket files its hour reads
        try { AgreementPocket8874.learnLine8929(safeLine) } catch (_: Throwable) {}   // V5.0.8929 — and the agreement pocket's research coin record
        try { LanePocket8934.learnLine8934(stamped9075) } catch (_: Throwable) {}   // V5.0.8934 — and every lane's own in-band cells (9077: with the lane grade)
        try { FilterLedger9078.learn9078(stamped9075) } catch (_: Throwable) {}   // V5.0.9078 — and each native rule against its lane's passes
        io.execute {
            try {
                val f = file8877() ?: return@execute
                val row9286 = org.json.JSONObject(stamped9075)
                CoinGrades9286.outcome(row9286,nowMs)?.let(CoinGrades9286::note)
                val bytes9320 = (stamped9075 + "\n").toByteArray(Charsets.UTF_8)
                val beforeLength9320 = f.length()
                val beforeModified9320 = f.lastModified()
                f.appendBytes(bytes9320)
                followIndex9320.ordinaryAppend(f, stamped9075, beforeLength9320, beforeModified9320, bytes9320.size)
                try { ScoreLedger9121.observeFiled(org.json.JSONObject(stamped9075)) } catch (_: Exception) {}
                SharedRunnerLab9051.note(stamped9075)
                lastAtMs = nowMs
                if (written.incrementAndGet() % CHECK_EVERY_8877 == 0L) trim8877(f)
            } catch (_: Throwable) { failed.incrementAndGet() }
        }
    }

    /** Keep the newest [KEEP_LINES_8877] lines once the file passes [MAX_LINES_8877] (streamed, never read whole). */
    private fun trim8877(file: File) {
        // V5.0.9718 §A_LINE_IS_COUNTED_NOT_READ — owner's report, 24 Dec: this file is 565 MB, and every 5,000 rows each of its lines was
        // turned into a String to be counted, then again to be copied: over a gigabyte thrown away a pass (38 samples of the
        // owner's 31.8 s CPU trace). Lines are now counted and copied as bytes through one reused buffer. A row is one JSON
        // object with no raw line break inside it, so a line feed is exactly a row's end; an unfinished last line still counts.
        val buf = ByteArray(TRIM_BUFFER_9718)
        val lines = countLines9718(file, buf)
        if (lines <= MAX_LINES_8877) return
        val skip = lines - KEEP_LINES_8877
        val tmp = File(file.parentFile, "$FILE_8877.trim")
        // The original file may already own acknowledged follow rows. Persist the replacement before renaming it
        // over that owner; a buffered close alone would weaken the completed append's durability guarantee.
        java.io.FileOutputStream(tmp).use { bytes ->
            copyAfterLine9718(file, bytes, skip, buf)
            bytes.fd.sync()
        }
        if (!tmp.renameTo(file)) tmp.delete() else followIndex9320.invalidate()
    }

    private const val TRIM_BUFFER_9718 = 64 * 1024
    private const val LF_9718 = '\n'.code.toByte()

    /** The lines of [file]: its line feeds, plus an unfinished last line. [buf] is the caller's scratch. */
    internal fun countLines9718(file: File, buf: ByteArray): Int {
        var lines = 0
        var last = LF_9718
        java.io.FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf); if (n < 0) break
                for (i in 0 until n) if (buf[i] == LF_9718) lines++
                if (n > 0) last = buf[n - 1]
            }
        }
        return if (last == LF_9718) lines else lines + 1
    }

    /** Writes every line of [file] after the first [skip] to [out], the last one ended with a line feed. */
    internal fun copyAfterLine9718(file: File, out: java.io.OutputStream, skip: Int, buf: ByteArray) {
        var left = skip
        var last = LF_9718
        java.io.FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(buf); if (n < 0) break
                var from = 0
                while (left > 0 && from < n) if (buf[from++] == LF_9718) left--
                if (from < n) { out.write(buf, from, n - from); last = buf[n - 1] }
            }
        }
        if (last != LF_9718) out.write(LF_9718.toInt())
    }

    // V5.0.8891 — hour reads booked on a stale last mark, by the check that refused the marks after it (measurement only)
    private val stale8891 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()

    /** ForwardReturnLabeler7731: one hour read whose last accepted mark was older than the labeler's price age bar. */
    fun noteStale8891(lastRefusal: String) {
        val k = lastRefusal.take(48)
        (stale8891[k] ?: if (stale8891.size >= 24) stale8891.computeIfAbsent("OTHER") { AtomicLong() } else stale8891.computeIfAbsent(k) { AtomicLong() }).incrementAndGet()
    }

    // ── V5.0.9075 §A_ROW_SAYS_IF_ITS_PATH_WAS_SEEN — the 29 Nov audit read 182,826 research rows: 147,617 of them carry a
    //    sampled or unpriced endpoint (reason JUP_8884 100,584, NO_PRICE_JUP_8884 25,385, DEX_9015 20,409, CHAIN_8993 1,239),
    //    and the `reason` field holds the price SOURCE, not the decision's verdict (that is originalReason9043). Read as one
    //    population, a quarter of first-hour coins looked like movers that no witnessed path showed. Every row now says, in
    //    two plain fields, whether its path was WITNESSED (a priced outcome on a tracked path), SAMPLED (a priced endpoint
    //    only: no low before the peak, no held peak) or UNPRICED (no priced outcome: unpriced, quarantined, late), and what
    //    the decision was (ADMIT or REFUSE, with the lane's own reason). The status line counts rows AND coins by witness. ──
    private val witnessRows9075 = java.util.concurrent.ConcurrentHashMap<String, AtomicLong>()
    private val witnessCoins9075 = java.util.concurrent.ConcurrentHashMap<String, MutableSet<String>>()
    private const val WITNESSED_9075 = "WITNESSED"
    private const val SAMPLED_9075 = "SAMPLED"
    private const val UNPRICED_9075 = "UNPRICED"

    /** Pure: the witness of one research row (legacy rows included: readers call this instead of trusting `reason`). */
    fun witness9075(o: org.json.JSONObject): String {
        o.optString("witness9075").takeIf { it.isNotBlank() }?.let { return it }
        val q = ResearchEvidence9043.read9043(o).quality
        if (q != ResearchEvidence9043.Quality.PRICED) return UNPRICED_9075
        return if (RunnerResearchContract9050.sampledEndpoint(o.optString("reason"), o.optString("pathKind9050"))) SAMPLED_9075 else WITNESSED_9075
    }

    /** Pure: the decision's verdict, ADMIT or REFUSE with the lane's own reason (never the price source). */
    fun verdict9075(o: org.json.JSONObject): String =
        o.optString("verdict9075").takeIf { it.isNotBlank() }
            ?: ((if (o.optBoolean("admitted", false)) "ADMIT:" else "REFUSE:") + ResearchEvidence9043.originalReason9043(o).take(64))

    /** note8877: add the two fields (once) and count the row and its coin. */
    internal fun stamp9075(line: String): String {
        val o = org.json.JSONObject(line)
        val w = witness9075(o)
        witnessRows9075.computeIfAbsent(w) { AtomicLong(0L) }.incrementAndGet()
        val coins = witnessCoins9075.computeIfAbsent(w) { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
        if (coins.size < 50_000) coins.add(o.optString("mint"))
        if (o.has("witness9075") && o.has("verdict9075")) return market9107(line)
        return market9107(line.trimEnd().dropLast(1) + ",\"witness9075\":\"$w\",\"verdict9075\":" + org.json.JSONObject.quote(verdict9075(o)) + "}")
    }

    /** V5.0.9107 — the coin's market on the row (MarketKey9107), before the lane grade and every record read it. */
    private fun market9107(line: String): String = try { com.lifecyclebot.network.MarketKey9107.stamp9107(line) } catch (_: Exception) { line }

    /** Pure: rows and coins by witness, e.g. WITNESSED=120r/41c. */
    fun witnessLine9075(): String = listOf(WITNESSED_9075, SAMPLED_9075, UNPRICED_9075).joinToString(" ") {
        "$it=${witnessRows9075[it]?.get() ?: 0}r/${witnessCoins9075[it]?.size ?: 0}c" }

    internal fun resetWitnessForTest9075() { witnessRows9075.clear(); witnessCoins9075.clear() }

    /** The brief: rows written this run and how long ago the last one landed. */
    fun statusLine8877(): String =
        "research8877[written=${written.get()} failed=${failed.get()} quarantined9043=${quarantined9043.get()} lastAgoS=${if (lastAtMs > 0L) (System.currentTimeMillis() - lastAtMs) / 1000L else -1L} " +
            "witness9075{${witnessLine9075()}} " +
            "staleHour8891{${stale8891.entries.sortedByDescending { it.value.get() }.joinToString(",") { "${it.key}=${it.value.get()}" }.ifBlank { "-" }}} " +
            "file=$FILE_8877 rule=research reads retain original refusal identity and outcome provenance; unavailable/quarantined values are not priced observations]"
}
