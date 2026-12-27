package com.lifecyclebot.engine

import com.lifecyclebot.engine.execution.TxParseHelper
import org.json.JSONObject
import java.math.BigInteger

/** The response and the receipt name the assets. A route may pass through USDC without delivering USDC. */
internal object CryptoBridgeReceipt9764 {
    const val TARGET_PROOF = "TX_META_DELTA_CONFIRMED"

    /** SwapQuote's convenience properties can echo the request even if the provider replied for another order. */
    fun exactQuote(raw: JSONObject, input: String, target: String, amount: Long, output: Long): Boolean =
        input.isNotBlank() && target.isNotBlank() && input != target && amount > 0 && output > 0 &&
            raw.optString("inputMint") == input && raw.optString("outputMint") == target &&
            raw.optString("inAmount").toLongOrNull() == amount &&
            (raw.optString("outAmount").toLongOrNull() ?: raw.optString("outputAmount").toLongOrNull()) == output

    /** An existing stable balance can pay a whole order or none of it. Never book dust at the full ticket cost. */
    fun fullUsdcRaw(usd: Double, available: BigInteger?, decimals: Int?): Long? {
        if (!usd.isFinite() || usd <= 0.0 || available == null || decimals != 6) return null
        val raw = java.math.BigDecimal.valueOf(usd).movePointRight(6).toBigInteger()
        if (raw.signum() <= 0 || raw.bitLength() > 63 || raw > available) return null
        return raw.toLong()
    }

    data class Fill(val raw: Long, val decimals: Int, val principalSol: Double, val feeSol: Double) {
        val ui: Double get() = java.math.BigDecimal.valueOf(raw).movePointLeft(decimals).toDouble()
    }

    /** A stablecoin used inside an atomic route cannot change the owner's unrelated inventory.
     * Reuse the owner-account decoder so a missing half of a balance row is never treated as zero. */
    private fun unchangedStables(result: JSONObject, owner: String, sig: String, input: String, output: String): Boolean {
        for (mint in listOf(UniversalBridgeEngine.USDC_MINT, UniversalBridgeEngine.USDT_MINT)) {
            if (mint == input || mint == output) continue
            val tx = TradeVerifier.parseTransactionForOwner(result, owner, mint, sig) ?: return false
            if (tx.rawBefore != tx.rawAfter) return false
        }
        return true
    }

    /** The meme verifier checks the signature, owner, mint, decimals and both sides of every token account. */
    fun buy(result: JSONObject?, owner: String, sig: String, target: String, source: String,
            sourceRaw: Long, nativeSol: String, senderTipLamports: Long = 0L): Fill? {
        if (result == null || source == target || source.isBlank() || sourceRaw <= 0L) return null
        val tx = TradeVerifier.parseTransactionForOwner(result, owner, target, sig) ?: return null
        if (tx.metaErr != null || !tx.postExisted || !unchangedStables(result, owner, sig, source, target)) return null
        val raw = tx.rawAfter - tx.rawBefore
        if (raw.signum() <= 0 || raw.bitLength() > 63) return null
        val principal = if (source == nativeSol) {
            val spent = TradeVerifier.buySolSpent7928(tx.solBefore, tx.solAfter, tx.ataRentLamports)
            // Only the actual signed envelope can explain a debit beyond the exact-in ticket.
            // Preserve the real wallet cost including that tip. The network fee is booked separately.
            if (spent <= tx.feeLamports || senderTipLamports < 0L) return null
            val principalAndTip = spent - tx.feeLamports
            if (principalAndTip - senderTipLamports != sourceRaw) return null
            principalAndTip / 1e9
        } else {
            val debit = TradeVerifier.parseTransactionForOwner(result, owner, source, sig) ?: return null
            if (debit.rawBefore - debit.rawAfter != BigInteger.valueOf(sourceRaw)) return null
            0.0 // A token-funded Markets order retains its original SOL-equivalent ticket.
        }
        return Fill(raw.toLong(), tx.decimals, principal, tx.feeLamports / 1e9)
    }

    /** Both the exact canonical debit and the owner proceeds must belong to this submission. */
    fun fullSale(result: JSONObject?, owner: String, sig: String, mint: String, decimals: Int,
                 remainingRaw: BigInteger): TxParseHelper.ParseResult? {
        if (result == null || remainingRaw.signum() <= 0) return null
        val tx = TradeVerifier.parseTransactionForOwner(result, owner, mint, sig) ?: return null
        if (tx.metaErr != null || !tx.preExisted || tx.decimals != decimals ||
            tx.rawBefore - tx.rawAfter != remainingRaw ||
            !unchangedStables(result, owner, sig, mint, UniversalBridgeEngine.SOL_MINT)) return null
        val parsed = try { TxParseHelper.parseTransaction8090(owner, sig, result) } catch (_: Exception) { null }
        if (parsed == null || parsed.tokenDeltas[mint]?.rawDelta != remainingRaw.negate()) return null
        // SOL is the final asset of a spot exit. Refunded account rent is not profit.
        val proceeds = TradeVerifier.sellSolReceived7928(tx.solBefore, tx.solAfter, tx.closedRentLamports)
        if (proceeds <= 0L) return null
        return parsed.copy(solDeltaLamports = proceeds)
    }
}
