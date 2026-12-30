package com.lifecyclebot.network

import com.lifecyclebot.engine.ErrorLogger
import com.lifecyclebot.engine.PipelineHealthCollector
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9723 — the bot's own free data feed. Owner, 24 Dec: "build our own free data streams", "don't delete the old streams use
 * the new ones and keep all functional", "use them in combination to reduce costs to users".
 *
 * Helius's standard socket and PumpPortal's launch stream both relay what the chain publishes: a program writes its events into
 * the transaction log, and any Solana node serves those logs (`logsSubscribe`). Solana's public node does so with no key. It was
 * measured on 24 Dec from a Linux client:
 *  - pump.fun's mint authority as the filter: 70 of 70 launches the whole program feed carried in 150 s, 0.15 MB against 23 MB;
 *  - 40 single coins subscribed on one connection: 1,166 of 1,166 trades the whole program feed carried;
 *  - an idle connection is closed after 60 s (the sockets here ping), and a third connection opened at once was refused.
 *
 * What it does: [ChainLaunchFeed8179] opens its own socket on the public node first and adds two streams, pump.fun launches and
 * graduations, which reach the bot through PumpPortal's own hand-off (the first to hear a coin admits it, once). Helius carries
 * that feed when the free node does not. [HeliusWebSocket] (per-coin trades, wallets) stays on Helius and moves to the public
 * node only while Helius refuses the key or its quota, or no key is set. Bytes on a free socket spend data, never credits.
 */
object OwnFeed9723 {
    private const val TAG = "OwnFeed9723"
    const val SOCKET_URL = "wss://api.mainnet-beta.solana.com"
    const val HTTP_URL = "https://api.mainnet-beta.solana.com"
    /** Signs every pump.fun create, and no trade. */
    const val PUMP_MINT_AUTHORITY = ValidatorFeed8506.MINT_AUTHORITY
    /** Signs every pump.fun graduation (the move to a PumpSwap pool). */
    const val PUMP_MIGRATOR = "39azUYFWPz3VHgKCf3VChUwbpURdCHRxjWVowf5jUJjg"

    // ── which provider carries the per-coin socket ──

    private const val HOLD_BASE_MS = 10L * 60_000L
    private const val HOLD_MAX_MS = 60L * 60_000L
    private var refusedKey = ""
    private var refusals = 0
    private var heldUntilMs = 0L
    /** True while [HeliusWebSocket]'s open socket (the one [HeliusSocketShare8191] shares) is on the free node. */
    @Volatile var coinSocketFree = false

    /** Pure: how long Helius is left out after [inARow] refusals: 10, 20, 40, then 60 minutes, never under the provider's own wait. */
    fun holdMs(inARow: Int, providerWaitMs: Long): Long =
        maxOf((HOLD_BASE_MS shl (inARow - 1).coerceIn(0, 3)).coerceAtMost(HOLD_MAX_MS), providerWaitMs)

    /** Pure: does this handshake answer mean "not with this key" (refused or out of quota), which a retry does not change? */
    fun refusesKey(httpCode: Int): Boolean = httpCode == 401 || httpCode == 403 || httpCode == 429

    /** Helius refused [key]: its socket stays on the free node for [holdMs]. */
    @Synchronized fun heliusRefused(key: String, httpCode: Int, providerWaitMs: Long, nowMs: Long) {
        refusals = if (key == refusedKey) refusals + 1 else 1
        refusedKey = key
        heldUntilMs = nowMs + holdMs(refusals, providerWaitMs)
        PipelineHealthCollector.labelInc("OWN_FEED_HELIUS_REFUSED_${httpCode}_9723")
        ErrorLogger.warn(TAG, "Helius refused the socket (HTTP $httpCode): coin trades move to the free node for ${holdMs(refusals, providerWaitMs) / 60_000L} min")
    }

    @Synchronized fun heliusOpened() { refusals = 0; heldUntilMs = 0L }

    /** Is the free node the one to use for [key] now? A key the owner has just replaced is tried on Helius at once. */
    @Synchronized fun useFree(key: String, nowMs: Long): Boolean =
        key.isBlank() || (key == refusedKey && nowMs < heldUntilMs)

    // ── the launch feed's own socket: free node first, Helius while the free node is out ──

    private const val FREE_RETRY_MIN_MS = 2_000L
    private const val FREE_RETRY_MAX_MS = 5L * 60_000L
    private var freeFailures = 0
    @Volatile private var freeNotBeforeMs = 0L

    /** Pure: the wait before the free node is tried again: 2 s doubling to 5 minutes. */
    fun freeRetryMs(inARow: Int): Long = (FREE_RETRY_MIN_MS shl (inARow - 1).coerceIn(0, 8)).coerceAtMost(FREE_RETRY_MAX_MS)

    fun freeReady(nowMs: Long): Boolean = nowMs >= freeNotBeforeMs

    /** The free socket was lost after living [livedMs]; returns the wait before the next try. */
    @Synchronized fun freeLost(livedMs: Long, nowMs: Long): Long {
        freeFailures = if (livedMs >= 60_000L) 1 else freeFailures + 1
        return freeRetryMs(freeFailures).also { freeNotBeforeMs = nowMs + it }
    }

    // ── pump.fun launches and graduations ──

    private val launches = AtomicLong(0)
    private val launchesFirst = AtomicLong(0)
    private val launchesUnpriced = AtomicLong(0)
    private val graduations = AtomicLong(0)
    private val graduationsFirst = AtomicLong(0)
    @Volatile private var lastHeardMs = 0L

    /** One successful transaction of the two pump.fun streams. */
    fun onPumpLogs(logs: List<String>, sig: String, nowMs: Long) {
        val emitted by lazy(LazyThreadSafetyMode.NONE) { HeliusCurveTape8354.pumpEmitted9105(logs) }
        // the program's own create facts (creator, birth second, quote) are written by the same reader the trade tape uses
        HeliusCurveTape8354.creates8840(logs, sig, nowMs)
        for ((i, line) in logs.withIndex()) {
            if (line.startsWith(HeliusCurveTape8354.CREATE_LINE_PREFIX_8840) && i in emitted) {
                val ev = ChainLaunchFeed8179.decodeCreateEventLine8840(line) ?: continue
                if (ev.mayhem9726 == true) { lastHeardMs = nowMs; launches.incrementAndGet(); continue }   // V5.0.9726 — banned
                val devBuy = HeliusCurveTape8354.tradesInLogs8354(logs).lastOrNull { it.mint == ev.mint }
                lastHeardMs = nowMs
                launches.incrementAndGet()
                val frame = createFrame(ev, devBuy, sig)
                // V5.0.9890 (R700) — a paired launch whose quote has no SOL rate this second waits for it (30 s), never admitted unpriced
                if (!pricePaired9890(frame, ev, devBuy, nowMs)) { holdPaired9890(frame, ev, nowMs); continue }
                if (!frame.has("vSolInBondingCurve")) { launchesUnpriced.incrementAndGet(); continue }
                if (PumpFunWS.offerCreate9723(frame)) launchesFirst.incrementAndGet()
            } else if (line.startsWith(GRADUATION_PREFIX) && i in emitted) {
                val mint = graduatedMint(line) ?: continue
                lastHeardMs = nowMs
                try { Graduation9887.decode9887(line, nowMs)?.let { Graduation9887.note9887(it) } } catch (_: Throwable) {}   // V5.0.9889 (R404)
                graduations.incrementAndGet()
                if (PumpFunWS.offerMigration9723(mint)) graduationsFirst.incrementAndGet()
            }
        }
    }

    /**
     * V5.0.9890 (R700) — a launch paired with a stock, a major or another coin is priced from its own reserves at that asset's
     * chain rate: after the creator's buy in the same transaction, else as the curve was born (the event's own
     * virtual_quote_reserves, pump.json CreateEvent; its virtual_sol_reserves field is the SOL curve's). True when the frame needs
     * nothing more: a SOL launch, or a paired one now priced. False: the quote has no rate this second (or its decimals are
     * unread), so the launch waits for it ([holdPaired9890]). Replaces pricePaired9726, which read the SOL field and dropped a
     * launch whose rate was cold at birth.
     */
    private fun pricePaired9890(j: JSONObject, ev: ChainLaunchFeed8179.CreateEvent8840, devBuy: ChainLaunchFeed8179.TradeEvent8179?, nowMs: Long): Boolean {
        if (QuoteTruth8952.kind8952(ev.quoteMint8952) == QuoteTruth8952.SOL) return true
        val factor = if (devBuy != null) 1.0 else (try { QuoteTruth8952.lamportFactor9106(ev.mint, nowMs) } catch (_: Throwable) { null }) ?: return false
        val quoteSide = devBuy?.virtualSol ?: birthQuote9890(ev.virtualQuote9890, ev.virtualSol9723)
        if (pairedFrame9726(j, quoteSide * factor, devBuy?.virtualTokens ?: ev.virtualTokens9723, devBuy?.realSol ?: 0.0, ev.supply9723))
            pairedPriced9726.incrementAndGet()
        return true
    }

    /** Pure (R700): a paired curve's quote side at birth, the event's virtual_quote_reserves, else (older layout) its SOL field. */
    internal fun birthQuote9890(virtualQuote: Double, virtualSol: Double): Double =
        if (virtualQuote.isFinite() && virtualQuote > 0.0) virtualQuote else virtualSol

    /** A paired launch waiting for its quote's rate: the create frame, the event and when it was heard. */
    private class Held9890(val frame: JSONObject, val ev: ChainLaunchFeed8179.CreateEvent8840, val heardMs: Long)
    internal const val HOLD_MS_9890 = 30_000L
    private val held9890 = java.util.LinkedHashMap<String, Held9890>()
    private val heldPriced9890 = AtomicLong(0)
    private val heldExpired9890 = AtomicLong(0)

    private fun holdPaired9890(frame: JSONObject, ev: ChainLaunchFeed8179.CreateEvent8840, nowMs: Long) = synchronized(held9890) {
        if (held9890.size >= 256) held9890.remove(held9890.keys.first())?.let { heldExpired9890.incrementAndGet(); launchesUnpriced.incrementAndGet() }
        held9890[ev.mint] = Held9890(frame, ev, nowMs)
        try { PumpSwapTape8307.warmNow9890(ev.quoteMint8952, nowMs) } catch (_: Throwable) {}   // its rate is asked for now, not on the next tick
    }

    /** PumpSwapTape8307.warmQuotes9726, every 5 s: each held launch is priced at its quote's rate once one exists, or dropped after 30 s. */
    internal fun retryPaired9890(nowMs: Long) {
        val due = synchronized(held9890) { held9890.values.toList() }
        for (h in due) {
            val expired = nowMs - h.heardMs !in 0L..HOLD_MS_9890
            val priced = !expired && pricePaired9890(h.frame, h.ev, null, nowMs)
            if (!priced && !expired) continue
            synchronized(held9890) { held9890.remove(h.ev.mint) }
            if (!priced || !h.frame.has("vSolInBondingCurve")) { heldExpired9890.incrementAndGet(); launchesUnpriced.incrementAndGet(); continue }
            heldPriced9890.incrementAndGet()
            if (PumpFunWS.offerCreate9723(h.frame)) launchesFirst.incrementAndGet()
        }
    }

    private val pairedPriced9726 = AtomicLong(0)

    /** Pure: writes a paired launch's reserves, already in SOL, into the frame [j]; false when they price nothing. */
    internal fun pairedFrame9726(j: JSONObject, sol: Double, tokens: Double, realSol: Double, supply: Double): Boolean {
        if (!(sol > 0.0 && tokens > 0.0) || !sol.isFinite() || !tokens.isFinite() || !realSol.isFinite() || realSol < 0.0) return false
        j.put("vSolInBondingCurve", sol).put("vTokensInBondingCurve", tokens).put("realSolInCurve9726", realSol)
        if (supply > 0.0 && supply.isFinite()) j.put("marketCapSol", sol / tokens * supply)
        return true
    }

    /**
     * Pure: the launch in the fields PumpPortal's create frame carries, so one reader serves both. The curve's reserves are those
     * after the creator's own buy in the same transaction, else the ones the curve was born with. A curve quoted in anything but
     * SOL states no SOL reserves: the frame then has no price, and none is assumed.
     */
    fun createFrame(ev: ChainLaunchFeed8179.CreateEvent8840, devBuy: ChainLaunchFeed8179.TradeEvent8179?, sig: String): JSONObject {
        val j = JSONObject().put("txType", "create").put("pool", "pump").put("mint", ev.mint).put("name", ev.name).put("symbol", ev.symbol)
            .put("traderPublicKey", ev.user).put("creator", ev.creator).put("bondingCurveKey", ev.bondingCurve).put("signature", sig)
        if (QuoteTruth8952.kind8952(ev.quoteMint8952) != QuoteTruth8952.SOL) return j
        val sol = devBuy?.virtualSol ?: ev.virtualSol9723
        val tokens = devBuy?.virtualTokens ?: ev.virtualTokens9723
        if (!(sol > 0.0 && tokens > 0.0) || !sol.isFinite() || !tokens.isFinite()) return j
        j.put("vSolInBondingCurve", sol).put("vTokensInBondingCurve", tokens)
        if (ev.supply9723 > 0.0 && ev.supply9723.isFinite()) j.put("marketCapSol", sol / tokens * ev.supply9723)
        return j
    }

    /** base64 of the first six bytes of pump.fun's CompletePumpAmmMigrationEvent discriminator. */
    private const val GRADUATION_PREFIX = "Program data: velduVyU"
    private val GRADUATION_DISC = byteArrayOf(0xbd.toByte(), 0xe9.toByte(), 0x5d, 0xb9.toByte(), 0x5c, 0x94.toByte(), 0xea.toByte(), 0x94.toByte())

    /** Pure: the coin a graduation line names: discriminator(8) user(32) mint(32) …; null for any other line. */
    fun graduatedMint(line: String): String? {
        if (!line.startsWith(GRADUATION_PREFIX)) return null
        val b = try { java.util.Base64.getDecoder().decode(line.substring(14).trim()) } catch (_: Throwable) { return null }
        if (b.size < 72) return null
        for (i in 0 until 8) if (b[i] != GRADUATION_DISC[i]) return null
        return try { com.lifecyclebot.engine.truth.AddressText9729.at(b, 40) } catch (_: Throwable) { null }
    }

    fun statusLine(nowMs: Long = System.currentTimeMillis()): String {
        val held = synchronized(this) { (heldUntilMs - nowMs).coerceAtLeast(0L) / 60_000L to refusals }
        return "ownFeed9723[launchSocket=${ChainLaunchFeed8179.carrier9723()} coinSocket=${if (coinSocketFree) "FREE_NODE" else "HELIUS"} " +
            "launches=${launches.get()} first=${launchesFirst.get()} notSolQuoted=${launchesUnpriced.get()} pairedPriced9726=${pairedPriced9726.get()} pairedHeld9890{priced=${heldPriced9890.get()},expired=${heldExpired9890.get()}} graduations=${graduations.get()} first=${graduationsFirst.get()} " +
            "lastHeard=${if (lastHeardMs > 0L) "${(nowMs - lastHeardMs) / 1000}s" else "-"} heliusHeldMin=${held.first} heliusRefusals=${held.second} " +
            "freeRetryInSec=${(freeNotBeforeMs - nowMs).coerceAtLeast(0L) / 1000} " +
            "rule=free node first for launches, graduations and pool creations; per-coin trades on Helius, on the free node while Helius refuses; first = coins this feed brought before PumpPortal]"
    }
}
