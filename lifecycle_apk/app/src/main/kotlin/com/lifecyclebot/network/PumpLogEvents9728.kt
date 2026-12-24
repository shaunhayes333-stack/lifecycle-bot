package com.lifecyclebot.network

/**
 * V5.0.9728 — what one transaction's logs hold for the trade tape: the coins it created and the trades it made, and nothing else.
 *
 * On the report of 25 Dec (5.0.9727) the tape queued every message whole, several thousand characters each, for one thread; 17,892
 * of them waited more than 30 s and 2,501 were dropped. The socket's reader now takes from a message only the event lines and queues
 * those, a few hundred bytes a trade, so nothing a stalled app keeps waiting is text it will throw away.
 */
internal class PumpTx9728(val sig: String, val creates: List<ChainLaunchFeed8179.CreateEvent8840>, val trades: List<Trade>) {
    /** One TradeEvent as the program logged it. [emitted]: the pump.fun program itself logged it (null = its coin was known, not asked). */
    class Trade(val bytes: ByteArray, val mint: String, val emitted: Boolean?) {
        /** The chain second the program stamped on the trade, or 0. */
        val chainSec: Long get() = if (bytes.size >= STAMP_AT + 8) (7 downTo 0).fold(0L) { v, i -> (v shl 8) or (bytes[STAMP_AT + i].toLong() and 0xffL) } else 0L
    }

    /**
     * The same transaction per coin, each part in the order the program logged it. Nearly every transaction names one coin and is
     * returned as it is.
     */
    fun byCoin(): List<Pair<String, PumpTx9728>> {
        val first = creates.firstOrNull()?.mint ?: trades.firstOrNull()?.mint ?: return emptyList()
        if (creates.all { it.mint == first } && trades.all { it.mint == first }) return listOf(first to this)
        return (creates.map { it.mint } + trades.map { it.mint }).distinct()
            .map { m -> m to PumpTx9728(sig, creates.filter { it.mint == m }, trades.filter { it.mint == m }) }
    }

    companion object {
        private const val STAMP_AT = 89
        internal const val TRADE_LINE = "Program data: vdt/007m"   // the TradeEvent discriminator's first six bytes in base64
        private const val DATA_AT = 14

        /** From a transaction's log lines. A create counts only when the pump.fun program itself logged it. */
        fun of(logs: List<String>, sig: String): PumpTx9728 {
            val emitted by lazy(LazyThreadSafetyMode.NONE) { HeliusCurveTape8354.pumpEmitted9105(logs) }
            val creates = ArrayList<ChainLaunchFeed8179.CreateEvent8840>(1)
            val trades = ArrayList<Trade>(2)
            for ((i, line) in logs.withIndex()) {
                if (line.startsWith(TRADE_LINE)) trade(line)?.let { (b, m) -> trades.add(Trade(b, m, if (known(m)) null else i in emitted)) }
                else if (line.startsWith(HeliusCurveTape8354.CREATE_LINE_PREFIX_8840)) {
                    val ev = try { ChainLaunchFeed8179.decodeCreateEventLine8840(line) } catch (_: Throwable) { null } ?: continue
                    if (i in emitted) creates.add(ev)
                }
            }
            return PumpTx9728(sig, creates, trades)
        }

        /**
         * From one logsNotification as it arrived, or null when it states no signature, a failed transaction, or no logs. The text is
         * walked once and only the event lines are copied out of it; the log stack is read only for a create or a coin not yet known.
         */
        fun read(text: String): PumpTx9728? {
            val lines = eventLines(text) ?: return full(text)
            if (lines.second.any { !it.startsWith(TRADE_LINE) }) return full(text)
            val trades = ArrayList<Trade>(lines.second.size)
            for (line in lines.second) {
                val (b, m) = trade(line) ?: continue
                if (!known(m)) return full(text)
                trades.add(Trade(b, m, null))
            }
            return PumpTx9728(lines.first, emptyList(), trades)
        }

        /** The signature and the event lines of a plain frame; null when the frame is not laid out as expected. */
        private fun eventLines(text: String): Pair<String, List<String>>? {
            if (!text.contains("\"err\":null")) return null
            val sigAt = text.indexOf("\"signature\":\"").takeIf { it >= 0 }?.plus(13) ?: return null
            val sigEnd = text.indexOf('"', sigAt)
            var pos = text.indexOf("\"logs\":[").takeIf { it >= 0 }?.plus(8) ?: return null
            if (sigEnd <= sigAt) return null
            val out = ArrayList<String>(2)
            while (pos < text.length) {
                val c = text[pos]
                if (c == ']') return text.substring(sigAt, sigEnd) to out
                if (c != '"') { if (c == ',' || c == ' ' || c == '\n' || c == '\r' || c == '\t') { pos++; continue }; return null }
                val start = pos + 1
                var end = start
                while (end < text.length && text[end] != '"') end += if (text[end] == '\\') 2 else 1
                if (end >= text.length) return null
                if (text.startsWith(TRADE_LINE, start) || text.startsWith(HeliusCurveTape8354.CREATE_LINE_PREFIX_8840, start))
                    out.add(text.substring(start, end))
                pos = end + 1
            }
            return null
        }

        private fun full(text: String): PumpTx9728? {
            HeliusCurveTape8354.parseLogsFrame9654(text)?.let { return of(it.logs, it.sig) }
            val v = NetParseGuard8305.parseObject8305("CURVE_TAPE_8354", text, NetParseGuard8305.FRAME_CAP_TX_8305)
                ?.optJSONObject("params")?.optJSONObject("result")?.optJSONObject("value") ?: return null
            val sig = v.optString("signature", "")
            val arr = v.optJSONArray("logs")
            if (sig.isBlank() || !v.isNull("err") || arr == null) return null
            return of((0 until arr.length()).map { arr.optString(it, "") }, sig)
        }

        private fun known(mint: String): Boolean = PumpCurveKeys7269.isPumpMint8658(mint)

        private fun trade(line: String): Pair<ByteArray, String>? {
            val b = try { java.util.Base64.getDecoder().decode(line.substring(DATA_AT).trim()) } catch (_: Throwable) { return null }
            return ChainLaunchFeed8179.tradeEventMint9728(b)?.let { b to it }
        }
    }
}

/**
 * V5.0.9728 — a few ordered queues for the trade tape, chosen by coin: one coin's events are always handled one after another in the
 * order they arrived, and a slow step on one coin holds up only the coins on its lane. The one thread that did this work used 39 s of
 * CPU in 16 minutes and took 524 s over it (5.0.9727, 25 Dec): it mostly waited, and every coin waited behind it.
 */
internal class CoinLanes9728<T>(private val name: String, private val lanes: Int, capPerLane: Int, dropped: () -> Unit, private val handle: (T) -> Unit) {
    private val queues = List(lanes) { LatestFrameQueue9320<T>(capPerLane, dropped) }
    private val threads = arrayOfNulls<Thread>(lanes)

    val size: Int get() = queues.sumOf { it.size }

    fun laneOf(coin: String): Int = Math.floorMod(coin.hashCode(), lanes)

    fun offer(coin: String, value: T) {
        val lane = laneOf(coin)
        queues[lane].offer(value)
        if (threads[lane] == null) start(lane)
    }

    @Synchronized private fun start(lane: Int) {
        if (threads[lane] != null) return
        threads[lane] = Thread({
            while (true) {
                val v = try { queues[lane].take() } catch (_: InterruptedException) { continue }
                try { handle(v) } catch (_: Throwable) {}   // one bad event never stops its lane
            }
        }, "$name-$lane").apply { isDaemon = true; start() }
    }
}
