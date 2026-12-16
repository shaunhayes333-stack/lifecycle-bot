import com.lifecyclebot.engine.chart.PathShape9574
import java.io.File

/**
 * V5.0.9574 — the chart library's path read on real coins, coin by coin (a test tool, not part of the app).
 * Input: runner chart lines (RunnerChart9521 format v1; tools/shape_lines.py writes them from fetched paths, the phone's
 * recorder saves the same). Every coin is read only by OTHER coins whose own paths had finished before that second (never itself, never the future).
 * Output: one row per coin at the second the bot first decided on it (or the first second its path can be read), with its
 * nearest coins by name, what their own later paths made, and what this coin's own path made from there.
 * Usage: ShapeReplay9574Kt <lines.jsonl> [delaySec=5] [costPct=3.5] [stakeSol=0.05]
 */
private class Meta(val kind: String, val src: String, val reportPeak: Double?, val decSec: Int?)

private fun meta(line: String): Meta {
    fun s(k: String) = Regex("\"$k\":\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: ""
    fun n(k: String) = Regex("\"$k\":(-?[0-9.eE+-]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()
    return Meta(s("kind"), s("src"), n("reportPeakPct"), n("decSec")?.toInt())
}

/** The bars of [p] that had finished by [sec] seconds of its life. */
private fun first(p: PathShape9574.Path, sec: Int): PathShape9574.Path {
    val n = p.cut(sec)
    return PathShape9574.Path(p.mint, p.sym, p.t0Ms, p.bornKnown, p.hasSides, p.sec.copyOf(n), p.dur.copyOf(n), p.o.copyOf(n), p.h.copyOf(n),
        p.l.copyOf(n), p.c.copyOf(n), p.buys.copyOf(n), p.sells.copyOf(n), p.buySol.copyOf(n), p.sellSol.copyOf(n))
}

fun main(args: Array<String>) {
    val delay = args.getOrNull(1)?.toInt() ?: 5
    val cost = args.getOrNull(2)?.toDouble() ?: 3.5
    val stake = args.getOrNull(3)?.toDouble() ?: 0.05
    val paths = ArrayList<PathShape9574.Path>(); val metas = ArrayList<Meta>()
    // the first 65 minutes of each coin, the span the phone's own launch store replays (ChartReader7950.PATH_DONE_MS_9574)
    File(args[0]).forEachLine { ln -> PathShape9574.parse9521(ln)?.let { paths.add(first(it, 3_900)); metas.add(meta(ln)) } }
    val shelf = PathShape9574.Shelf(paths.size * 48 + 16)
    for (p in paths) shelf.add(p, p.t0Ms + 3_900_000L, 1f, 1_800, delay, cost, stake)
    shelf.fit()
    println("shelf coins=${shelf.coins} anchors=${shelf.anchors} exit=trail${"%.0f".format(PathShape9574.TRAILS_9574[shelf.trail] * 100)}% delay=${delay}s cost=$cost% stake=$stake SOL (each coin read only by other coins whose paths had already finished)")
    val order = paths.indices.sortedWith(compareBy<Int>({ when (metas[it].kind) { "runner" -> 0; "traded" -> 1; "scanned" -> 2; else -> 3 } }, { -(metas[it].reportPeak ?: 0.0) }))
    val fired = ArrayList<String>()
    var lastKind = ""
    for (i in order) {
        val p = paths[i]; val m = metas[i]
        if (m.kind != lastKind) { println("\n== ${m.kind.uppercase()} =="); lastKind = m.kind }
        val name = "${p.sym.ifBlank { "?" }} ${p.mint.take(6)}"
        val head = "$name src=${m.src} bars=${p.n} life=${p.endSec}s" + (m.reportPeak?.let { " reportPeak=${"%+.0f".format(it)}%" } ?: "") + (m.decSec?.let { " botDecided=${it}s" } ?: "")
        val anchors = PathShape9574.anchorSecs9574(minOf(1_800, p.endSec))
        var at = -1; var f: ByteArray? = null
        for (a in anchors) { if (m.decSec != null && a < m.decSec) continue; f = PathShape9574.encode9574(p, a); if (f != null) { at = a; break } }
        if (f == null) for (a in anchors) { f = PathShape9574.encode9574(p, a); if (f != null) { at = a; break } }
        if (f == null) { println("$head | no read: fewer than two finished bars"); continue }
        val own = PathShape9574.outcome9574(p, at, delay, cost, stake)
        val r = shelf.read(f, at, 0, p.mint, p.t0Ms + at * 1000L)
        val ownTxt = own?.let { "own after: best=${"%+.0f".format(it.bestPct)}% worstFirst=${"%+.0f".format(it.worstPct)}% byGiveBack[${PathShape9574.TRAILS_9574.indices.joinToString(" ") { j -> "%.0f%%:%+.0f%%".format(PathShape9574.TRAILS_9574[j] * 100, it.netPct[j]) }}]${if (it.thin) " THIN(flow under 10x stake)" else ""}" } ?: "own after: -"
        println("$head | $ownTxt | ${r?.let { PathShape9574.row9574(it) } ?: "no neighbours"}")
        // every later second the read cleared the bar: the first one, with this coin's own result from there
        var firstClear = -1
        for (a in anchors) {
            val ff = PathShape9574.encode9574(p, a) ?: continue
            val rr = shelf.read(ff, a, 0, p.mint, p.t0Ms + a * 1000L) ?: continue
            if (PathShape9574.clearsBar9574(rr)) { firstClear = a; val oo = PathShape9574.outcome9574(p, a, delay, cost, stake)
                fired.add("${m.kind} $name at=${a}s read=${"%+.0f".format(rr.netMean)}%±${"%.0f".format(rr.netSe)} own net=${oo?.let { "%+.0f".format(it.netPct[shelf.trail]) } ?: "-"}% best=${oo?.let { "%+.0f".format(it.bestPct) } ?: "-"}%${if (oo?.thin == true) " THIN" else ""}")
                break }
        }
        if (firstClear < 0 && m.kind == "runner") { /* a runner the read never cleared: already visible in its row */ }
    }
    println("\n== EVERY COIN WHERE THE READ CLEARED THE BAR (first second it did), trade by trade ==")
    fired.forEach { println(it) }
    println("cleared=${fired.size} of ${paths.size} coins")
}
