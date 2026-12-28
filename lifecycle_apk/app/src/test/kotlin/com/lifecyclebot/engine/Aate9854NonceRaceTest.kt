package com.lifecyclebot.engine

import com.lifecyclebot.network.DurableNonceTx9852
import com.lifecyclebot.network.HeliusSenderEnvelope7250
import io.github.novacrypto.base58.Base58
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * V5.0.9854 (R500) — the two-route sell race on one durable nonce. A replay of the chain's own rule for a durable nonce
 * transaction (its first instruction advances the account, and it lands only while its blockhash field equals the account's
 * stored value, which landing moves on) over the bytes AATE signs: two sells on the same value, sent in either order, land
 * exactly once; a third signed on the old value after one landed never lands.
 */
class Aate9854NonceRaceTest {
    private val tx = DurableNonceTx9852
    private val wallet = "9xQeWvG816bUx9EPjHmaT23yvVM2ZWbrrpZb9PusVFin"
    private val nonce = tx.seedAddress9852(wallet)
    private val v1 = key(7).b58()
    private val v2 = key(8).b58()

    @Test fun theAccountIsTheWalletsOwnSeededAddress() {
        // sha256(wallet ‖ "aate-sell-nonce" ‖ System Program), computed outside Kotlin
        assertEquals("Ddeqz9qGK3RwGv9KvfQo65fxvBxxMieD2P1TnbwLwJnC", nonce)
        assertEquals(nonce, tx.seedAddress9852(wallet))
    }

    @Test fun openingCreatesTheSeededAccountAndMakesTheWalletItsAuthority() {
        val m = parse(tx.openTx9852(wallet, 1_447_680L, v1))
        assertEquals(listOf(wallet, nonce, tx.SYSTEM_9852, tx.RECENT_BLOCKHASHES_9852, tx.RENT_SYSVAR_9852), m.keys)
        assertEquals(Triple(1, 0, 3), m.header)
        val (create, init) = m.ixs
        assertEquals(tx.SYSTEM_9852, m.keys[create.program]); assertEquals(listOf(0, 1), create.accounts)
        assertEquals(3, le32(create.data, 0))
        assertEquals(wallet, create.data.copyOfRange(4, 36).b58())
        assertEquals("aate-sell-nonce", String(create.data.copyOfRange(44, 59)))
        assertEquals(1_447_680L, le64(create.data, 59)); assertEquals(80L, le64(create.data, 67))
        assertEquals(tx.SYSTEM_9852, create.data.copyOfRange(75, 107).b58())
        assertEquals(listOf(1, 3, 4), init.accounts); assertEquals(6, le32(init.data, 0))
        assertEquals(wallet, init.data.copyOfRange(4, 36).b58())
    }

    @Test fun rentAboveTheOwnersYesIsNeverSent() {
        assertTrue(runCatching { tx.openTx9852(wallet, 1_600_001L, v1) }.isFailure)
        assertTrue(runCatching { tx.openTx9852(wallet, 0L, v1) }.isFailure)
    }

    @Test fun aSellOnTheNonceAdvancesItFirstAndKeepsEveryOriginalAccount() {
        val orig = sell(seed = 1, lookups = true)
        val inj = tx.inject9852(orig, wallet, nonce, v1)!!
        val before = parse(orig); val after = parse(inj)
        assertEquals(v1, after.blockhash)
        val adv = after.ixs.first()
        assertEquals(tx.SYSTEM_9852, after.keys[adv.program]); assertEquals(4, le32(adv.data, 0))
        assertEquals(listOf(nonce, tx.RECENT_BLOCKHASHES_9852, wallet), adv.accounts.map { after.resolve(it) })
        assertTrue(after.writable(adv.accounts[0])); assertFalse(after.writable(adv.accounts[1])); assertEquals(0, adv.accounts[2])
        assertEquals(before.ixs.size + 1, after.ixs.size)
        before.ixs.zip(after.ixs.drop(1)).forEach { (b, a) ->
            assertEquals(before.resolve(b.program), after.resolve(a.program))
            assertEquals(b.accounts.map(before::resolve), a.accounts.map(after::resolve))
            assertEquals(b.accounts.map(before::writable), a.accounts.map(after::writable))
            assertTrue(b.data.contentEquals(a.data))
        }
        assertEquals(nonce to v1, tx.nonceOf9852(inj))
        assertNull(tx.nonceOf9852(orig))
    }

    @Test fun theSenderTipAfterwardsKeepsTheAdvanceFirst() {
        val inj = tx.inject9852(sell(seed = 2, lookups = true), wallet, nonce, v1)!!
        val env = HeliusSenderEnvelope7250.build(inj, wallet, 25_000L).txBase64
        assertEquals(nonce to v1, tx.nonceOf9852(env))
    }

    @Test fun twoRoutesOnOneValueLandOnceInEitherOrder() {
        for (pumpFirst in listOf(true, false)) {
            val chain = Chain(mapOf(nonce to v1))
            val pump = tx.inject9852(sell(seed = 3, lookups = false), wallet, nonce, v1)!!
            val jup = tx.inject9852(sell(seed = 4, lookups = true), wallet, nonce, v1)!!
            assertTrue(tx.sameNonce9852(pump, jup))
            val order = if (pumpFirst) listOf(pump, jup) else listOf(jup, pump)
            assertTrue(chain.land(order[0], v2)); assertFalse(chain.land(order[1], key(9).b58()))
            assertEquals(v2, chain.values[nonce])
            // a sell still signed on the old value after one landed is dead, and the finalized check says so
            assertFalse(tx.validFrom9852(tx.nonceOf9852(order[1])!!, chain.values[nonce])!!)
            assertTrue(tx.validFrom9852(nonce to v2, chain.values[nonce])!!)
        }
    }

    @Test fun onlyTheSameAccountAndValueMayRace() {
        val a = tx.inject9852(sell(seed = 5, lookups = false), wallet, nonce, v1)!!
        assertFalse(tx.sameNonce9852(a, tx.inject9852(sell(seed = 6, lookups = false), wallet, nonce, v2)!!))
        assertFalse(tx.sameNonce9852(a, sell(seed = 6, lookups = false)))
        assertFalse(tx.sameNonce9852(sell(seed = 5, lookups = false), sell(seed = 6, lookups = false)))
        assertNull(tx.validFrom9852(nonce to v1, null))
    }

    @Test fun anythingElseGoesOutAsBeforeOnItsBlockhash() {
        val once = tx.inject9852(sell(seed = 7, lookups = false), wallet, nonce, v1)!!
        assertNull("already on a nonce", tx.inject9852(once, wallet, nonce, v1))
        assertNull("another payer", tx.inject9852(sell(seed = 7, lookups = false), key(99).b58(), nonce, v1))
        assertNull("over the packet limit", tx.inject9852(sell(seed = 8, lookups = false, dataBytes = 1_000), wallet, nonce, v1))
        assertNull("not a transaction", tx.inject9852("AAAA", wallet, nonce, v1))
    }

    @Test fun theAccountsDataGivesItsAuthorityAndValue() {
        val d = ByteArray(80).also { put32(it, 0, 1); put32(it, 4, 1); key(1).copyInto(it, 8); key(7).copyInto(it, 40) }
        assertEquals(key(1).b58() to v1, tx.decodeAccount9852(d))
        assertNull(tx.decodeAccount9852(d.copyOf().also { put32(it, 4, 0) }))
        assertNull(tx.decodeAccount9852(ByteArray(79)))
    }

    // ── a replay of the chain's durable nonce rule ──
    private class Chain(start: Map<String, String>) {
        val values = start.toMutableMap()
        fun land(b64: String, next: String): Boolean {
            val (acct, signed) = DurableNonceTx9852.nonceOf9852(b64) ?: return false
            if (values[acct] != signed) return false
            values[acct] = next
            return true
        }
    }

    // ── a v0 sell like Jupiter's and the local build's: payer, writable and read-only accounts, compute price, a lookup table ──
    private fun sell(seed: Int, lookups: Boolean, dataBytes: Int = 24): String {
        val keys = listOf(Base58.base58Decode(wallet), key(seed * 10 + 1), key(seed * 10 + 2), key(seed * 10 + 3),
            Base58.base58Decode("ComputeBudget111111111111111111111111111111"), key(seed * 10 + 4))
        val out = ByteArrayOutputStream()
        out.write(1); out.write(ByteArray(64))
        out.write(0x80); out.write(1); out.write(0); out.write(3)
        out.write(keys.size); keys.forEach(out::write)
        out.write(key(seed * 10 + 5))
        val ixs = listOf(
            Triple(4, listOf<Int>(), byteArrayOf(3, 1, 0, 0, 0, 0, 0, 0, 0)),
            Triple(5, if (lookups) listOf(0, 1, 2, 3, 6, 7) else listOf(0, 1, 2, 3), ByteArray(dataBytes) { (it + seed).toByte() }),
        )
        out.write(ixs.size)
        ixs.forEach { (p, a, d) -> out.write(p); out.write(a.size); a.forEach(out::write); sv(out, d.size); out.write(d) }
        if (lookups) { out.write(1); out.write(key(seed * 10 + 6)); out.write(1); out.write(0); out.write(1); out.write(1) } else out.write(0)
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    private class Ix(val program: Int, val accounts: List<Int>, val data: ByteArray)
    private class Msg(val header: Triple<Int, Int, Int>, val keys: List<String>, val blockhash: String, val ixs: List<Ix>, val lut: List<Pair<Int, Int>>) {
        /** index → key (static) or "lut#table:writable|readonly:offset" for a loaded account */
        fun resolve(i: Int): String {
            if (i < keys.size) return keys[i]
            var j = i - keys.size
            lut.forEachIndexed { t, (w, _) -> if (j < w) return "lut#$t:w:$j" else j -= w }
            lut.forEachIndexed { t, (_, r) -> if (j < r) return "lut#$t:r:$j" else j -= r }
            return "?"
        }
        fun writable(i: Int): Boolean {
            val (req, roS, roU) = header
            return when {
                i < req -> i < req - roS
                i < keys.size -> i < keys.size - roU
                else -> resolve(i).contains(":w:")
            }
        }
    }

    private fun parse(b64: String): Msg {
        val d = Base64.getDecoder().decode(b64); var p = 0
        fun u8() = d[p++].toInt() and 0xff
        fun sv(): Int { var o = 0; var s = 0; while (true) { val b = u8(); o = o or ((b and 0x7f) shl s); if (b and 0x80 == 0) return o; s += 7 } }
        fun bytes(n: Int) = d.copyOfRange(p, p + n).also { p += n }
        bytes(64 * sv()); check(u8() == 0x80)
        val h = Triple(u8(), u8(), u8())
        val keys = List(sv()) { bytes(32).b58() }
        val bh = bytes(32).b58()
        val ixs = List(sv()) { Ix(u8(), List(sv()) { u8() }, bytes(sv())) }
        val lut = List(sv()) { bytes(32); val w = sv(); bytes(w); val r = sv(); bytes(r); w to r }
        check(p == d.size)
        return Msg(h, keys, bh, ixs, lut)
    }

    private fun key(n: Int) = ByteArray(32) { (n * 31 + it * 7 + 1).toByte() }
    private fun ByteArray.b58() = Base58.base58Encode(this)
    private fun le32(b: ByteArray, o: Int) = (0..3).fold(0) { a, i -> a or ((b[o + i].toInt() and 0xff) shl (8 * i)) }
    private fun le64(b: ByteArray, o: Int) = (0..7).fold(0L) { a, i -> a or ((b[o + i].toLong() and 0xff) shl (8 * i)) }
    private fun put32(b: ByteArray, o: Int, v: Int) { for (i in 0..3) b[o + i] = (v ushr (8 * i)).toByte() }
    private fun sv(out: ByteArrayOutputStream, v0: Int) { var v = v0; while (true) { val b = v and 0x7f; v = v ushr 7; if (v == 0) { out.write(b); return }; out.write(b or 0x80) } }
}
