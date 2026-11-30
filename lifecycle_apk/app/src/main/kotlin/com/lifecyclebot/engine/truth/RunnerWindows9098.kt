package com.lifecyclebot.engine.truth

/** Absolute return barriers share the existing witnessed native mark stream. Each lane freezes
 * its own decision, costs, entry delay and stop. A source gap permanently ends its evidence. */
internal class RunnerWindows9098 {
    data class Decision(val lane: String, val at: Long, val anchor: NativeZoneSequence9058.Mark,
                        val latency: Long, val stop: Double, val cost: Double, val features: DoubleArray)
    data class Result(val lane: String, val row: RunnerBarrierLearning9051.Sample)
    private class Window(val d: Decision, var entry: NativeZoneSequence9058.Mark? = null,
                         var last: Long = 0, var path: RunnerTargetPath9049? = null)
    private val windows = HashMap<String, MutableMap<String, Window>>()
    private var size = 0
    private val ready = java.util.ArrayDeque<Result>()
    private var censored = 0L
    private var overflow = 0L
    private var lastResult = "none"

    @Synchronized fun active(mint: String) = windows.containsKey(mint)
    @Synchronized fun enroll(d: Decision) {
        if (d.at !in 1L..Long.MAX_VALUE-RunnerBarrierLearning9051.HOUR || !d.anchor.validAt(d.at) ||
            d.latency !in 1L..60_000L || d.stop !in 0.01..100.0 || d.cost !in 0.0..100.0 ||
            d.features.isEmpty() || d.features.any { it.isInfinite() } || d.lane.isBlank()) return
        if (windows[d.anchor.asset]?.containsKey(d.lane) == true) return
        if (size >= 512) { overflow++; return }
        windows.getOrPut(d.anchor.asset) { HashMap() }[d.lane] = Window(d)
        size++
    }
    private fun deadline(w: Window): Long = if (w.entry == null)
        w.d.at + minOf(60_000L, w.d.latency + RunnerBarrierLearning9051.GAP)
        else minOf(w.d.at + RunnerBarrierLearning9051.HOUR, w.last + RunnerBarrierLearning9051.GAP)

    private fun finish(w: Window, now: Long) {
        size--
        val y = w.path?.labels9098(w.d.latency)
        if (y == null || y.none { it >= 0 }) { censored++; return }
        val sample = RunnerBarrierLearning9051.Sample(w.d.anchor.asset,w.d.at,now,w.d.features,y)
        lastResult = "${sample.asset}/${w.d.lane}/${sample.decision} heads=${y.joinToString(",")}"
        if (ready.size >= 512) { ready.removeFirst(); overflow++ }
        ready.addLast(Result(w.d.lane,sample))
    }
    @Synchronized fun mark(m: NativeZoneSequence9058.Mark, now: Long) {
        val lanes = windows[m.asset] ?: return
        if (!m.validAt(now)) return
        val iter = lanes.values.iterator()
        while (iter.hasNext()) {
            val w = iter.next()
            if (!w.d.anchor.same(m)) continue
            if (m.event > deadline(w)) {
                finish(w,now); iter.remove(); continue
            }
            val entry = w.entry
            if (entry == null) {
                if (m.event < w.d.at + w.d.latency) continue
                w.path = RunnerTargetPath9049.start(w.d.at,m.event,w.d.stop,w.d.cost) ?: continue
                w.entry = m; w.last = m.event
            } else if (m.event > w.last) {
                val gross = (m.usd / entry.usd - 1.0) * 100.0
                if (!gross.isFinite()) continue
                w.path?.observe(m.event,gross)
                w.last = m.event
                if (gross <= -w.d.stop || gross-w.d.cost >= RunnerBarrierLearning9051.extendedTargets.last() ||
                    m.event == w.d.at + RunnerBarrierLearning9051.HOUR) {
                    finish(w,now); iter.remove()
                }
            }
        }
        if (lanes.isEmpty()) windows.remove(m.asset)
    }
    @Synchronized fun expire(now: Long) {
        val groups = windows.values.iterator()
        while (groups.hasNext()) {
            val lanes = groups.next()
            val iter = lanes.values.iterator()
            while (iter.hasNext()) {
                val w = iter.next()
                // A valid native event may arrive up to five seconds after its source timestamp.
                if (now-deadline(w) > 5_000L) { finish(w,now); iter.remove() }
            }
            if (lanes.isEmpty()) groups.remove()
        }
    }
    @Synchronized fun drain(): List<Result> = ready.toList().also { ready.clear() }
    @Synchronized fun status() = "active=$size pending=${ready.size} censored=$censored overflow=$overflow last=$lastResult"
}
