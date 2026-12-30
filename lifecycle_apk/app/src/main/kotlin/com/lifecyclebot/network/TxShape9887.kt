package com.lifecyclebot.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * V5.0.9887 §THE_WATCHED_WALLET_STREAM_CARRIES_ONLY_WHAT_ITS_READERS_READ — 29 Dec 04:46 report (5.0.9842, LIVE, 528 s):
 * allocMeter9261 jobs{WS_HELIUS_ENHANCED_9453 604MB 119KB/run}, the phone's largest allocator, and netBytes9368
 * ws:SMART_MONEY_STREAM=52MB/2951 frames (17.6 KB each) for buysSeen=0 sellsSeen=1. The watched-wallet subscription asked
 * Helius for every transaction in full (every instruction, inner instruction and log line, parsed), and each frame was
 * parsed whole on the socket's own reader thread, ahead of the tape and program frames on the same socket. Its two readers
 * (HeliusPushSwapParser7277, HeliusCadence8361.swapsOf8361) read only the signature, the account keys, the fee, the error
 * and the SOL and token balances before and after. Solana's "accounts" detail level carries exactly those (an
 * annotated account list beside the signatures, and the status meta without instructions or logs), so the subscription now
 * asks for that. The key list sits at transaction.accountKeys in that shape and at transaction.message.accountKeys in the
 * full shape; this reads both. A frame that does not carry the balances falls back to the full shape once (HeliusEnhancedWS).
 */
object TxShape9887 {
    /** The transaction object inside a notification's result (full: result.transaction.transaction; flat: result.transaction). */
    internal fun inner(result: JSONObject): JSONObject? {
        val outer = result.optJSONObject("transaction") ?: return null
        return outer.optJSONObject("transaction") ?: outer
    }

    /** Pure: the account-key list in either shape, or null when the frame has none. */
    internal fun keyArray(result: JSONObject): JSONArray? {
        val outer = result.optJSONObject("transaction") ?: return null
        val inner = outer.optJSONObject("transaction") ?: outer
        return (inner.optJSONObject("message") ?: outer.optJSONObject("message"))?.optJSONArray("accountKeys")
            ?: inner.optJSONArray("accountKeys") ?: outer.optJSONArray("accountKeys")
    }

    /** Pure: the account keys as strings, position kept (a key that cannot be read is ""). */
    internal fun keys(result: JSONObject): List<String> {
        val ak = keyArray(result) ?: return emptyList()
        val out = ArrayList<String>(ak.length())
        for (i in 0 until ak.length()) {
            out.add(when (val k = ak.opt(i)) { is JSONObject -> k.optString("pubkey", ""); is String -> k; else -> "" })
        }
        return out
    }

    /**
     * Pure: the frame carries what the watched-wallet readers read (keys, SOL balances and token balances, both sides).
     * V5.0.9900 — only a frame with a status meta can show that the shape lacks them: a frame with no meta at all is one
     * no reader can use in either shape, so it says nothing about the subscription and does not move it (5.0.9894's
     * Aate9863EnhancedSubscriptionFenceTest: a meta-less whale frame retired the live whale subscription).
     */
    internal fun carriesBalances(result: JSONObject): Boolean {
        val outer = result.optJSONObject("transaction") ?: return true
        val meta = outer.optJSONObject("meta") ?: result.optJSONObject("meta") ?: return true
        if (meta.has("err") && !meta.isNull("err")) return true   // a failed transaction is dropped by every reader either way
        return keyArray(result) != null && meta.optJSONArray("preBalances") != null && meta.optJSONArray("postBalances") != null &&
            meta.optJSONArray("preTokenBalances") != null && meta.optJSONArray("postTokenBalances") != null
    }

    const val ACCOUNTS_9887 = "accounts"
    const val FULL_9887 = "full"
}
