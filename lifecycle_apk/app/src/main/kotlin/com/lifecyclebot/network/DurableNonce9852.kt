package com.lifecyclebot.network

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * V5.0.9854 §R500_SELL_ROUTES_RACE_ON_ONE_DURABLE_NONCE — owner, 29 Dec 3:45 AM: "yes" to the two-route sell race and to
 * opening its nonce account from his wallet once (about 0.0015 SOL rent, refundable if the account is closed).
 *
 * A live sell is signed on the wallet's one durable nonce instead of a recent blockhash: the transaction's first instruction
 * is the System Program's AdvanceNonceAccount and its blockhash field holds the nonce's stored value. Every sell route signed
 * on the same stored value (the local pump.fun build, PumpPortal's build, Jupiter's) can be in flight at once, and AT MOST
 * ONE of them can land: the first to land advances the nonce, and the chain refuses every other transaction that still
 * carries the old value. So:
 *
 *  - when the pump-first sell is sent and unconfirmed, the Jupiter sell goes out at once on the same nonce instead of waiting
 *    for the first one's fate (Executor.tryPumpPortalSell → null, SolanaWallet.guardDuplicate8085 lets the second through
 *    only when both carry this account and this value);
 *  - a nonce-signed sell is dead exactly when the account's finalized value is no longer its own and the chain never saw it
 *    ([stillValid9852], read by SolanaWallet.blockhashValid8085 and SellRouteProbe8144 in place of isBlockhashValid, which
 *    calls a nonce value invalid at once and would let a third sell be signed while the durable one could still land).
 *
 * The account: created once with System CreateAccountWithSeed from the wallet itself (seed [SEED_9852], owner the System
 * Program), so its address is fixed by the wallet and a second create can only fail on chain ("already in use"); the wallet
 * is its authority. Rent is the chain's own rent-exempt minimum for 80 bytes, read before the send and refused above
 * [tx.MAX_RENT_LAMPORTS_9852]. Opening runs from the held-coin pass (Executor.capitalRotation7948 → [keepWarm9852]), live only.
 */
object DurableNonce9852 {
    private val tx = DurableNonceTx9852
    /** Opening sends at most this many create transactions in the app's life; a later one runs only after the chain proved the earlier one absent. */
    private const val MAX_OPEN_TRIES_9852 = 3
    /** A landed nonce sell moves the value; it is read again this long after every nonce-signed send. */
    private const val REREAD_AFTER_SEND_MS_9852 = 1_500L
    private const val WARM_EVERY_MS_9852 = 5_000L


    // ── state ───────────────────────────────────────────────────────────────

    @Volatile private var account = ""
    @Volatile private var authority = ""
    @Volatile private var value = ""
    @Volatile private var valueAtMs = 0L
    @Volatile private var lastWarmMs = 0L
    @Volatile private var rentPaid = 0L
    @Volatile private var openSig = ""
    @Volatile private var openTries = 0
    @Volatile private var loaded = false
    private val counts = ConcurrentHashMap<String, AtomicLong>()
    private fun inc(k: String) { counts.computeIfAbsent(k) { AtomicLong(0L) }.incrementAndGet() }
    private const val FILE_9852 = "durable_nonce_9852.txt"

    internal fun stored9852(): String = listOf(account, rentPaid.toString(), openSig, openTries.toString()).joinToString(",")
    internal fun restore9852(text: String) {
        val p = text.trim().split(',')
        if (p.size >= 4) { account = p[0]; rentPaid = p[1].toLongOrNull() ?: 0L; openSig = p[2]; openTries = p[3].toIntOrNull() ?: 0 }
        loaded = true
    }
    private fun file(): java.io.File? = try { com.lifecyclebot.AATEApp.appContextOrNull()?.filesDir?.let { java.io.File(it, FILE_9852) } } catch (_: Throwable) { null }
    private fun load() { if (loaded) return; loaded = true; try { file()?.takeIf { it.exists() }?.readText()?.let { restore9852(it) } } catch (_: Throwable) {} }
    private fun save() { try { file()?.writeText(stored9852()) } catch (_: Throwable) {} }

    /**
     * The account and value a sell signs on, or null (no account yet). Only the wallet can advance its nonce, and only a nonce
     * transaction of ours that lands does: the value read last stays the value to sign on. Signed again while an earlier sell on
     * it is unresolved, the two race and one at most lands; after one landed, a sell on the old value can never land, its
     * finalized check proves it dead ([stillValid9852]) and the value read after the send ([noteSent9852]) is the next one.
     */
    private fun current9852(walletB58: String): Pair<String, String>? {
        if (account.isBlank() || value.isBlank() || authority != walletB58) return null
        return account to value
    }

    fun noteSent9852(w: SolanaWallet) {
        inc("sent")
        try { Thread({ try { Thread.sleep(REREAD_AFTER_SEND_MS_9852); refresh9852(w) } catch (_: Throwable) {} }, "DurableNonce9852Reread").apply { isDaemon = true }.start() } catch (_: Throwable) {}
    }

    /** One bounded read of the account at [commitment]: (authority, value), or null (absent / not initialized / no answer). */
    private fun read(w: SolanaWallet, acct: String, commitment: String): Pair<String, String>? = try {
        val r = w.rpcCall("getAccountInfo", JSONArray().put(acct).put(JSONObject().put("encoding", "base64").put("commitment", commitment)))
        val v = r.optJSONObject("result")?.opt("value")
        if (v !is JSONObject) null else {
            val d = v.optJSONArray("data")?.optString(0).orEmpty()
            if (d.isBlank() || v.optString("owner") != tx.SYSTEM_9852) null else tx.decodeAccount9852(Base64.getDecoder().decode(d))
        }
    } catch (_: Throwable) { null }

    /** Refreshes the value the next sell signs on (confirmed commitment: the newest value a landed sell left). */
    private fun refresh9852(w: SolanaWallet): Boolean {
        load()
        val acct = account.ifBlank { return false }
        val t = System.currentTimeMillis()
        val got = read(w, acct, "confirmed") ?: return false
        authority = got.first; value = got.second; valueAtMs = t
        return true
    }

    /** Can a nonce-signed [signedB64] still land? false only when the finalized value has moved on; null without proof. */
    fun stillValid9852(w: SolanaWallet, signedB64: String): Boolean? {
        val n = tx.nonceOf9852(signedB64) ?: return null
        return tx.validFrom9852(n, read(w, n.first, "finalized")?.second)
    }

    /** The held-coin pass (live): keeps the value fresh every [WARM_EVERY_MS_9852], and opens the account once if it is missing. */
    fun keepWarm9852(w: SolanaWallet) {
        val now = System.currentTimeMillis()
        if (now - lastWarmMs < WARM_EVERY_MS_9852) return
        lastWarmMs = now
        try { Thread({ try { warm(w) } catch (_: Throwable) {} }, "DurableNonce9852").apply { isDaemon = true }.start() } catch (_: Throwable) {}
    }

    @Synchronized private fun warm(w: SolanaWallet) {
        load()
        val mine = tx.seedAddress9852(w.publicKeyB58)
        if (account.isNotBlank() && account != mine) { account = ""; value = ""; rentPaid = 0L; openSig = ""; openTries = 0 }
        val got = read(w, mine, "confirmed")
        if (got != null) {
            if (got.first != w.publicKeyB58) { inc("foreignAuthority"); return }
            if (account != mine) { account = mine; save() }
            authority = got.first; value = got.second; valueAtMs = System.currentTimeMillis()
            return
        }
        // absent: open it, once, unless an earlier open may still land
        // an earlier open still unresolved may land; a second create of the same seeded address can only fail ("already in use")
        if (openSig.isNotBlank() && SignedTxLedger8085.get(openSig)?.unresolved == true) return
        if (openTries >= MAX_OPEN_TRIES_9852) { inc("openTriesSpent"); return }
        val rent = try { w.rpcCall("getMinimumBalanceForRentExemption", JSONArray().put(tx.NONCE_SPACE_9852)).optLong("result", 0L) } catch (_: Throwable) { 0L }
        if (rent !in 1..tx.MAX_RENT_LAMPORTS_9852) { inc("rentRefused"); return }
        val hash = try { w.rpcCall("getLatestBlockhash", JSONArray().put(JSONObject().put("commitment", "confirmed")))
            .optJSONObject("result")?.optJSONObject("value")?.optString("blockhash").orEmpty() } catch (_: Throwable) { "" }
        if (hash.isBlank()) return
        openTries += 1; account = mine; rentPaid = rent; save()
        SignedTxLedger8085.intend(SignedTxLedger8085.Intent(mine, "NONCE_OPEN", route = "SYSTEM"))
        val sig = try { w.signSendAndConfirm(tx.openTx9852(w.publicKeyB58, rent, hash)) }
            catch (e: SolanaWallet.SentButUnconfirmed7733) { e.signature }
            catch (_: Throwable) { "" }
        openSig = sig; save()
        inc(if (sig.isBlank()) "openFailed" else "opened")
        try { com.lifecyclebot.engine.ForensicLogger.lifecycle("DURABLE_NONCE_OPEN_9852", "account=$mine rentLamports=$rent sig=${sig.take(20)} try=$openTries") } catch (_: Throwable) {}
    }

    /** Called by SolanaWallet.signTracked8085 for a live SELL: the transaction to sign (on the nonce when possible). */
    fun forSell9852(w: SolanaWallet, unsignedB64: String): String {
        load()
        if (account.isBlank()) return unsignedB64
        val cur = current9852(w.publicKeyB58) ?: run { refresh9852(w); current9852(w.publicKeyB58) } ?: run { inc("noValue"); return unsignedB64 }
        val injected = tx.inject9852(unsignedB64, w.publicKeyB58, cur.first, cur.second) ?: run { inc("notInjected"); return unsignedB64 }
        inc("injected")
        return injected
    }

    fun noteRace9852() = inc("raced")
    fun nonceOf9852(txB64: String): Pair<String, String>? = tx.nonceOf9852(txB64)
    fun sameNonce9852(aB64: String, bB64: String): Boolean = tx.sameNonce9852(aB64, bB64)

    fun line9852(): String = "durableNonce9852[account=${account.ifBlank { "-" }} rentLamports=$rentPaid openSig=${openSig.take(16).ifBlank { "-" }} tries=$openTries " +
        "valueAgeMs=${if (valueAtMs > 0L) System.currentTimeMillis() - valueAtMs else -1} " +
        counts.entries.sortedBy { it.key }.joinToString(" ") { "${it.key}=${it.value.get()}" } + "]"

}
