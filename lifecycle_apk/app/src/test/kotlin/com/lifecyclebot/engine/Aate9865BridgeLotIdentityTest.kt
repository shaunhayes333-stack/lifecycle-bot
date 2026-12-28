package com.lifecyclebot.engine

import com.lifecyclebot.perps.crypto.BridgeLotIdentity9865
import org.junit.Assert.*
import org.junit.Test
import java.math.BigInteger
import java.io.File

class Aate9865BridgeLotIdentityTest {
    private val token = "0x" + "AB".repeat(20)
    private val raw = BigInteger("2250000")
    private val w = BridgeLotIdentity9865.Witness("lot-1", "base", token, "source-confirmed", "order-1", raw, 6, "OPEN")
    private fun identity(record: BridgeLotIdentity9865.Witness = w, supported: Boolean = true,
                         position: String = "lot-1", mint: String = token, signature: String = "source-confirmed",
                         amount: BigInteger = raw, decimals: Int = 6) =
        BridgeLotIdentity9865.canonical(record, supported, position, mint, signature, amount, decimals)

    @Test fun exactFundedLotRestoresItsOwnChainNotAnAddressAlias() {
        assertEquals("base|" + token.lowercase(), identity())
        assertEquals("base|" + token.lowercase(), identity(mint = token.lowercase()))
        assertEquals("arbitrum|" + token.lowercase(), identity(w.copy(chainKey = "arbitrum")))
        for (state in listOf("REVERSE_PREPARED", "REVERSE_SUBMITTED", "CLOSED"))
            assertEquals("base|" + token.lowercase(), identity(w.copy(state = state)))
        assertNull(identity(w.copy(state = "FORWARD_PREPARED")))
        assertNull(identity(w.copy(orderId = "")))
        assertNull(identity(w.copy(chainKey = "")))
        assertNull(identity(supported = false))
        assertNull(identity(position = "lot-2"))
        assertNull(identity(signature = "wrong"))
        assertNull(identity(signature = ""))
        assertNull(identity(mint = "0x" + "CD".repeat(20)))
        assertNull(identity(amount = raw - BigInteger.ONE))
        assertNull(identity(amount = BigInteger.ZERO))
        assertNull(identity(decimals = 9))
    }

    @Test fun recoveryAndReverseBothUseTheDurableWitness() {
        val trader = File("src/main/kotlin/com/lifecyclebot/perps/CryptoAltTrader.kt").readText()
        assertTrue(trader.contains("canonicalLotIdentity9865(cp) ?: return@forEach"))
        assertTrue(trader.contains("canonicalLotIdentity9865(cp) ?: return null"))
        assertTrue(trader.contains("canonicalLotIdentity9865(cp) ?: continue"))
        assertTrue(trader.contains("canonicalAssetKey = assetIdentity9865"))
        val market = File("src/main/kotlin/com/lifecyclebot/perps/MarketsLiveExecutor.kt").readText()
        val close = market.substringAfter("CryptoBridgeAdapter.ownsPosition6649(positionId)")
        assertTrue(close.indexOf("CryptoBridgeAdapter.heldIdentity9865(positionId") in 0 until
            close.indexOf("CryptoBridgeAdapter.sellEvmToSol(wallet, positionId)"))
        assertTrue(close.contains("pos.remainingQtyRaw != pos.originalQtyRaw"))
        val adapter = File("src/main/kotlin/com/lifecyclebot/perps/crypto/CryptoBridgeAdapter.kt").readText()
        assertTrue(adapter.contains("BRIDGE_PREPARED_IDENTITY_MISMATCH_9865"))
    }
}
