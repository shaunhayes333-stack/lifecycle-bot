package com.lifecyclebot.engine

/**
 * V5.0.7976 — the owner trades by hand in the bot's wallet. The wallet tracker parses every buy it sees in that wallet
 * (TX_PARSE) and the exit-coverage guard used to count the owner's manual buys as unmanaged BOT holdings (5.0.7972
 * held TNSR, bought by hand, "outside canonical exit scope"). Those rows are left alone everywhere: not adopted, not
 * sold, and not counted against the bot's own exit coverage.
 *
 * V5.0.9574 R159 (rewritten whole) — what counts as "the bot bought it". 7976 looked only at fill lots, so a buy the
 * bot signed and landed but never booked was ruled the owner's: BOWIE (2rfqNmyo…pump, 23:37, confirmed in 6.4 s) was cut
 * by the 15 s worker budget before booking, the wallet scan then filed it OWNER_MANUAL_7976 and no exit managed it.
 * The bot's own evidence is now every buy it signed or saw confirm, from three records that survive a learning reset:
 *  - FillLotLedger6344 buy lots (signature and mint),
 *  - SignedTxLedger8085 BUY rows that were not refused or failed (signature; mint when chain-confirmed),
 *  - ExecTrace9087 confirmed BUY legs (signature and mint, kept in exec_trace_9087.jsonl across restarts).
 * A holding is the owner's only when none of them, nor the bot's live journal, knows it.
 */
object OwnerManualHoldings7976 {

    /** The bot's own buy evidence: signatures it sent and mints it confirmed a buy for. */
    internal class BotEvidence9574(val signatures: Set<String>, val mints: Set<String>,
                          val lotSignatures: Set<String> = emptySet(), val lotMints: Set<String> = emptySet())

    /** Pure: is this tracker row the owner's manual buy? */
    fun ownerManual7976(isBotBuySource: Boolean, buySignature: String?, botSignatures: Set<String>, botHoldsLot: Boolean): Boolean =
        !isBotBuySource && !buySignature.isNullOrBlank() && buySignature !in botSignatures && !botHoldsLot

    /** Pure: a signed-tx row is bot buy evidence unless it never reached the chain or failed there. */
    internal fun signedBuyCounts9574(side: String, state: com.lifecyclebot.network.SignedTxLedger8085.State): Boolean =
        side == "BUY" && state != com.lifecyclebot.network.SignedTxLedger8085.State.FAILED_ON_CHAIN &&
            state != com.lifecyclebot.network.SignedTxLedger8085.State.EXPIRED_PROVEN &&
            state != com.lifecyclebot.network.SignedTxLedger8085.State.SUBMIT_REJECTED

    /** Pure: fold the three records into one evidence set. Each pair is (signature, mint); a blank mint adds the signature only. */
    internal fun evidence9574(lots: List<Pair<String, String>>, signedRows: List<Pair<String, String>>,
                              confirmedLegs: List<Pair<String, String>>): BotEvidence9574 {
        val sigs = HashSet<String>()
        val mints = HashSet<String>()
        (lots + signedRows + confirmedLegs).forEach { (sig, mint) ->
            if (sig.isNotBlank()) sigs += sig
            if (mint.isNotBlank()) mints += mint
        }
        return BotEvidence9574(sigs, mints, lots.map { it.first }.filter { it.isNotBlank() }.toSet(),
            lots.map { it.second }.filter { it.isNotBlank() }.toSet())
    }

    @Volatile private var cache: Pair<Long, BotEvidence9574>? = null

    private fun botEvidence(nowMs: Long): BotEvidence9574 {
        cache?.let { (at, v) -> if (nowMs - at in 0L..30_000L) return v }
        val lots = try {
            FillLotLedger6344.snapshotForWallet(WalletManager.currentPubkey()).map { it.buyTxSig to it.mintAddress }
        } catch (_: Throwable) { emptyList() }
        val signed = try {
            com.lifecyclebot.network.SignedTxLedger8085.allRows8144().filter { signedBuyCounts9574(it.side, it.state) }.map {
                it.signature to (if (it.state == com.lifecyclebot.network.SignedTxLedger8085.State.CONFIRMED) it.mint else "")
            }
        } catch (_: Throwable) { emptyList() }
        val legs = try { com.lifecyclebot.engine.truth.ExecTrace9087.confirmedSends9574("BUY") } catch (_: Throwable) { emptyList() }
        val v = evidence9574(lots, signed, legs)
        cache = nowMs to v
        return v
    }

    /** Is [mint] in the wallet only because the owner bought it by hand? */
    fun isOwnerManual7976(mint: String, nowMs: Long = System.currentTimeMillis()): Boolean = try {
        val p = HostWalletTokenTracker.getEntry(mint)
        // V5.0.8024 — a mint the bot's own journal traded live is never the owner's hand buy.
        if (p == null || BotJournalMints8024.botTraded8024(mint, nowMs)) false else {
            val ev = botEvidence(nowMs)
            val botSource = p.source == HostWalletTokenTracker.PositionSource.BOT_BUY
            val manual = ownerManual7976(botSource, p.buySignature, ev.signatures, mint in ev.mints)
            if (manual) try { PipelineHealthCollector.labelInc("OWNER_MANUAL_HOLDING_EXCLUDED_7976") } catch (_: Throwable) {}
            // A bot buy that the fill lots alone would have handed to the owner (the BOWIE case): count it.
            else if (ownerManual7976(botSource, p.buySignature, ev.lotSignatures, mint in ev.lotMints))
                try { PipelineHealthCollector.labelInc("BOT_SIGNED_BUY_RECLAIMED_9574") } catch (_: Throwable) {}
            manual
        }
    } catch (_: Throwable) { false }
}
