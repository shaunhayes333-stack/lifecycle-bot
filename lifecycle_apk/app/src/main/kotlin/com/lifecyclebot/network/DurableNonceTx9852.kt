package com.lifecyclebot.network

import io.github.novacrypto.base58.Base58
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * V5.0.9854 (R500) — the durable nonce's transactions, pure bytes (DurableNonce9852 holds the account and the reads):
 * the seeded address, the account's data, the one open transaction, the AdvanceNonceAccount rewrite of a sell, and the
 * check that two sells carry the same account and stored value (so that one at most can land).
 */
object DurableNonceTx9852 {
    const val SEED_9852 = "aate-sell-nonce"
    const val NONCE_SPACE_9852 = 80L
    /** The owner's yes was for about 0.0015 SOL; the chain's minimum for 80 bytes is 1,447,680 lamports (0.00144768 SOL). */
    const val MAX_RENT_LAMPORTS_9852 = 1_600_000L
    const val SYSTEM_9852 = "11111111111111111111111111111111"
    const val RECENT_BLOCKHASHES_9852 = "SysvarRecentB1ockHashes11111111111111111111"
    const val RENT_SYSVAR_9852 = "SysvarRent111111111111111111111111111111111"
    private const val MAX_TX_BYTES = 1_232
    private const val V0 = 0x80
    private const val IX_CREATE_WITH_SEED = 3
    private const val IX_ADVANCE_NONCE = 4
    private const val IX_INITIALIZE_NONCE = 6

    /** Pubkey::create_with_seed: sha256(base ‖ seed ‖ owner). */
    fun seedAddress9852(baseB58: String, seed: String = SEED_9852, ownerB58: String = SYSTEM_9852): String {
        val base = Base58.base58Decode(baseB58); val owner = Base58.base58Decode(ownerB58)
        require(base.size == 32 && owner.size == 32 && seed.toByteArray().size <= 32)
        val d = MessageDigest.getInstance("SHA-256")
        d.update(base); d.update(seed.toByteArray()); d.update(owner)
        return Base58.base58Encode(d.digest())
    }

    /** A nonce account's data: (authority, stored value) when initialized (version 1, state 1, 80 bytes), else null. */
    fun decodeAccount9852(data: ByteArray): Pair<String, String>? {
        if (data.size != NONCE_SPACE_9852.toInt()) return null
        if (le32(data, 0) != 1 || le32(data, 4) != 1) return null
        return Base58.base58Encode(data.copyOfRange(8, 40)) to Base58.base58Encode(data.copyOfRange(40, 72))
    }

    /** The unsigned v0 open transaction: CreateAccountWithSeed (funder = base = wallet) then InitializeNonceAccount (authority = wallet). */
    fun openTx9852(walletB58: String, rentLamports: Long, blockhashB58: String): String {
        require(rentLamports in 1..MAX_RENT_LAMPORTS_9852) { "nonce rent $rentLamports outside 1..$MAX_RENT_LAMPORTS_9852" }
        val wallet = key(walletB58); val nonce = key(seedAddress9852(walletB58)); val system = key(SYSTEM_9852)
        val recent = key(RECENT_BLOCKHASHES_9852); val rent = key(RENT_SYSVAR_9852)
        // keys: [wallet s,w] [nonce w] [system r] [recent r] [rent r]
        val keys = listOf(wallet, nonce, system, recent, rent)
        val seed = SEED_9852.toByteArray()
        val create = ByteArrayOutputStream().apply {
            write(u32(IX_CREATE_WITH_SEED)); write(wallet); write(u64(seed.size.toLong())); write(seed)
            write(u64(rentLamports)); write(u64(NONCE_SPACE_9852)); write(system)
        }.toByteArray()
        val init = ByteArrayOutputStream().apply { write(u32(IX_INITIALIZE_NONCE)); write(wallet) }.toByteArray()
        val out = ByteArrayOutputStream()
        shortVec(out, 1); out.write(ByteArray(64))
        out.write(V0); out.write(1); out.write(0); out.write(3)
        shortVec(out, keys.size); keys.forEach(out::write)
        out.write(key(blockhashB58))
        shortVec(out, 2)
        out.write(2); shortVec(out, 2); out.write(0); out.write(1); shortVec(out, create.size); out.write(create)
        out.write(2); shortVec(out, 3); out.write(1); out.write(3); out.write(4); shortVec(out, init.size); out.write(init)
        shortVec(out, 0)
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    /**
     * Pure: [unsignedB64] (a v0 transaction with one writable signer, the wallet) rewritten to sign on the nonce: AdvanceNonceAccount
     * [nonce w, RecentBlockhashes r, wallet s] put first, the nonce account inserted as a writable unsigned static key, the sysvar
     * and the System Program appended read-only when absent, every compiled index remapped (lookup-table accounts included, as
     * HeliusSenderEnvelope7250 does), and the blockhash replaced by [valueB58]. Null when the transaction is not of that shape,
     * already signs on a nonce, or would pass the 1,232-byte packet limit: that sell goes out as before, on its blockhash.
     */
    fun inject9852(unsignedB64: String, walletB58: String, nonceB58: String, valueB58: String): String? = try {
        val tx = Base64.getDecoder().decode(unsignedB64)
        val r = Reader(tx)
        val sigs = r.shortVec()
        if (sigs != 1) null else {
            r.bytes(64)
            if (r.u8() != V0) null else {
                val required = r.u8(); val roSigned = r.u8(); val roUnsigned = r.u8()
                val n = r.shortVec()
                val keys = MutableList(n) { r.bytes(32) }
                r.bytes(32)
                val ixs = MutableList(r.shortVec()) { Ix(r.u8(), IntArray(r.shortVec()) { r.u8() }, r.bytes(r.shortVec())) }
                val lookups = MutableList(r.shortVec()) { Lookup(r.bytes(32), r.bytes(r.shortVec()), r.bytes(r.shortVec())) }
                val wallet = key(walletB58); val nonce = key(nonceB58); val value = key(valueB58)
                val system = key(SYSTEM_9852); val recent = key(RECENT_BLOCKHASHES_9852)
                val sysIdx = keys.indexOfFirst { it.contentEquals(system) }
                when {
                    r.remaining() != 0 || required != 1 || roSigned != 0 || n !in 1..250 || !keys[0].contentEquals(wallet) -> null
                    keys.any { it.contentEquals(nonce) || it.contentEquals(recent) } -> null
                    ixs.firstOrNull()?.let { sysIdx >= 0 && it.program == sysIdx && it.data.size >= 4 && le32(it.data, 0) == IX_ADVANCE_NONCE } == true -> null
                    else -> {
                        val writableInsert = n - roUnsigned
                        val appendSystem = sysIdx < 0
                        val added = 2 + (if (appendSystem) 1 else 0)
                        fun remap(i: Int): Int = when { i < writableInsert -> i; i < n -> i + 1; else -> i + added }
                        val newKeys = ArrayList<ByteArray>(n + added).apply {
                            addAll(keys.subList(0, writableInsert)); add(nonce); addAll(keys.subList(writableInsert, n))
                            add(recent); if (appendSystem) add(system)
                        }
                        val nonceIdx = writableInsert
                        val recentIdx = n + 1
                        val systemIdx = if (appendSystem) n + 2 else remap(sysIdx)
                        val moved = ixs.map { Ix(remap(it.program), it.accounts.map(::remap).toIntArray(), it.data) }
                        if (moved.any { ix -> ix.program > 255 || ix.accounts.any { it > 255 } } || newKeys.size > 255) null else {
                            val out = ByteArrayOutputStream(tx.size + 128)
                            shortVec(out, 1); out.write(ByteArray(64))
                            out.write(V0); out.write(1); out.write(0); out.write(roUnsigned + 1 + (if (appendSystem) 1 else 0))
                            shortVec(out, newKeys.size); newKeys.forEach(out::write)
                            out.write(value)
                            shortVec(out, moved.size + 1)
                            out.write(systemIdx); shortVec(out, 3); out.write(nonceIdx); out.write(recentIdx); out.write(0)
                            shortVec(out, 4); out.write(u32(IX_ADVANCE_NONCE))
                            moved.forEach { ix -> out.write(ix.program); shortVec(out, ix.accounts.size); ix.accounts.forEach(out::write); shortVec(out, ix.data.size); out.write(ix.data) }
                            shortVec(out, lookups.size)
                            lookups.forEach { l -> out.write(l.account); shortVec(out, l.writable.size); out.write(l.writable); shortVec(out, l.readonly.size); out.write(l.readonly) }
                            out.toByteArray().takeIf { it.size <= MAX_TX_BYTES }?.let { Base64.getEncoder().encodeToString(it) }
                        }
                    }
                }
            }
        }
    } catch (_: Throwable) { null }

    /** Pure: (nonce account, signed value) when [txB64]'s first instruction is AdvanceNonceAccount (v0 or legacy), else null. */
    fun nonceOf9852(txB64: String): Pair<String, String>? = try {
        val tx = Base64.getDecoder().decode(txB64)
        val r = Reader(tx)
        r.bytes(64 * r.shortVec())
        val head = r.u8()
        if (head and 0x80 != 0) { require(head == V0) { "version" }; r.u8() }   // v0: the header follows; legacy: this was its first byte
        r.u8(); r.u8()
        val keys = List(r.shortVec()) { r.bytes(32) }
        val value = r.bytes(32)
        if (r.shortVec() < 1) null else {
            val program = r.u8(); val accts = IntArray(r.shortVec()) { r.u8() }; val data = r.bytes(r.shortVec())
            if (program < keys.size && keys[program].contentEquals(key(SYSTEM_9852)) && data.size >= 4 && le32(data, 0) == IX_ADVANCE_NONCE &&
                accts.size >= 3 && accts[0] < keys.size) Base58.base58Encode(keys[accts[0]]) to Base58.base58Encode(value) else null
        }
    } catch (_: Throwable) { null }

    /** Pure: two signed sells may be in flight together only when both carry the same nonce account and the same value. */
    fun sameNonce9852(aB64: String, bB64: String): Boolean {
        val a = nonceOf9852(aB64) ?: return false
        return a == nonceOf9852(bB64)
    }

    /** Pure: a nonce-signed transaction can still land while the account's finalized value is its own; null = no proof either way. */
    fun validFrom9852(signed: Pair<String, String>, accountValue: String?): Boolean? = when {
        accountValue.isNullOrBlank() -> null
        else -> accountValue == signed.second
    }

    // ── bytes ───────────────────────────────────────────────────────────────

    private class Ix(val program: Int, val accounts: IntArray, val data: ByteArray)
    private class Lookup(val account: ByteArray, val writable: ByteArray, val readonly: ByteArray)
    private fun key(b58: String): ByteArray = Base58.base58Decode(b58).also { require(it.size == 32) { "bad key" } }
    private fun u32(v: Int) = ByteArray(4) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun u64(v: Long) = ByteArray(8) { ((v ushr (8 * it)) and 0xff).toByte() }
    private fun le32(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or ((b[o + 3].toInt() and 0xff) shl 24)
    private fun shortVec(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while (true) { val b = v and 0x7f; v = v ushr 7; if (v == 0) { out.write(b); return }; out.write(b or 0x80) }
    }
    private class Reader(private val d: ByteArray) {
        private var p = 0
        fun remaining() = d.size - p
        fun u8(): Int { require(p < d.size); return d[p++].toInt() and 0xff }
        fun bytes(n: Int): ByteArray { require(n >= 0 && p + n <= d.size); return d.copyOfRange(p, p + n).also { p += n } }
        fun shortVec(): Int { var out = 0; var s = 0; while (true) { val b = u8(); out = out or ((b and 0x7f) shl s); if (b and 0x80 == 0) return out; s += 7; require(s <= 14) } }
    }
}
