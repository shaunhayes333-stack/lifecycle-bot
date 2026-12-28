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

    /**
     * V5.0.9865 — size a funding source against its own raw quantity and observed decimals,
     * never a default token scale or 95% UI-balance tolerance. Round down the requested
     * notional at the source's indivisible unit; no partial ticket or overflow.
     */
    fun fullFundingRaw9865(usd: Double, priceUsd: Double, available: BigInteger?, decimals: Int?): Long? {
        if (!usd.isFinite() || usd <= 0.0 || !priceUsd.isFinite() || priceUsd <= 0.0 ||
            available == null || decimals == null || decimals !in 0..18) return null
        val raw = java.math.BigDecimal.valueOf(usd).movePointRight(decimals)
            .divide(java.math.BigDecimal.valueOf(priceUsd), 0, java.math.RoundingMode.DOWN).toBigInteger()
        if (raw.signum() <= 0 || raw.bitLength() > 63 || raw > available) return null
        return raw.toLong()
    }

    private const val SOL_RESERVE_9865 = 0.012

    /** Preserve the existing spot gas/rent reserve when an explicit collateral conversion spends SOL. */
    fun spendableSolRaw9865(balanceSol: Double): BigInteger? =
        if (!balanceSol.isFinite() || balanceSol < SOL_RESERVE_9865) null
        else java.math.BigDecimal.valueOf(balanceSol).subtract(java.math.BigDecimal.valueOf(SOL_RESERVE_9865))
            .movePointRight(9).toBigInteger()

    /**
     * Choose one already-supported source that covers the full USDC shortfall.
     * USDC already owned contributes to the target balance, never a source for
     * additional USDC. This is only a capacity hint; the bridge rechecks raw funds.
     */
    fun usdcFundingSource9865(shortfallUsd: Double, priority: List<String>,
                             balances: Map<String, Double>, usdValues: Map<String, Double>,
                             solMint: String, usdcMint: String): String? {
        if (!shortfallUsd.isFinite() || shortfallUsd <= 0.0) return null
        val sol = balances[solMint] ?: return null
        if (spendableSolRaw9865(sol) == null) return null
        return priority.firstOrNull { mint ->
            if (mint == usdcMint) false
            else {
                val value = usdValues[mint]
                val ui = balances[mint]
                value != null && value.isFinite() && ui != null && ui.isFinite() && ui > 0.0 &&
                    (if (mint == solMint) value * (sol - SOL_RESERVE_9865) / sol else value) >= shortfallUsd
            }
        }
    }

    data class Fill(val raw: Long, val decimals: Int, val principalSol: Double, val feeSol: Double) {
        val ui: Double get() = java.math.BigDecimal.valueOf(raw).movePointLeft(decimals).toDouble()
    }

    /** The meme verifier checks the signature, owner, mint, decimals and both sides of every token account. */
    fun buy(result: JSONObject?, owner: String, sig: String, target: String, source: String,
            sourceRaw: Long, nativeSol: String): Fill? {
        if (result == null || source == target || source.isBlank() || sourceRaw <= 0L) return null
        val tx = TradeVerifier.parseTransactionForOwner(result, owner, target, sig) ?: return null
        if (tx.metaErr != null || !tx.postExisted) return null
        val raw = tx.rawAfter - tx.rawBefore
        if (raw.signum() <= 0 || raw.bitLength() > 63) return null
        val principal = if (source == nativeSol) {
            val spent = TradeVerifier.buySolSpent7928(tx.solBefore, tx.solAfter, tx.ataRentLamports)
            if (spent <= tx.feeLamports || spent - tx.feeLamports < sourceRaw) return null
            (spent - tx.feeLamports) / 1e9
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
            tx.rawBefore - tx.rawAfter != remainingRaw) return null
        val parsed = try { TxParseHelper.parseTransaction8090(owner, sig, result) } catch (_: Exception) { null }
        if (parsed == null || parsed.tokenDeltas[mint]?.rawDelta != remainingRaw.negate()) return null
        // SOL is the final asset of a spot exit. Refunded account rent is not profit.
        val proceeds = TradeVerifier.sellSolReceived7928(tx.solBefore, tx.solAfter, tx.closedRentLamports)
        if (proceeds <= 0L) return null
        return parsed.copy(solDeltaLamports = proceeds)
    }
}
