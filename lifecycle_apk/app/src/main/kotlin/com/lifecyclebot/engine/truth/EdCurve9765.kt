package com.lifecyclebot.engine.truth

import java.math.BigInteger

/**
 * V5.0.9765 §IS_THIS_KEY_A_WALLET — the one test of "is this 32-byte key a point of ed25519" (a wallet) or not (a program's derived
 * address). It stood twice, in PumpCurveKeys7269 and OnChainHolderConcentration7379, both with BigInteger: an inverse and a
 * 254-step power, thousands of short-lived objects a key, for every derived address on the buy route and every holder. The Rust
 * core answers it with ten machine words. The BigInteger rule stays as the reference: the phone asks both until [PROVE_N] answers
 * agreed, then still compares every [RECHECK_EVERY]th; one disagreement puts the BigInteger back for good and is counted.
 */
internal object EdCurve9765 {
    const val PROVE_N = 200
    private const val RECHECK_EVERY = 64L
    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val HALF: BigInteger = P.subtract(BigInteger.ONE).shiftRight(1)
    private val D: BigInteger = BigInteger.valueOf(-121665).mod(P).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)

    private val asked = java.util.concurrent.atomic.AtomicLong()
    private val same = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var mismatches = 0L

    fun isOnCurve(key: ByteArray): Boolean {
        if (key.size != 32) return true
        if (mismatches > 0L || !NativeCore9765.loaded()) return reference(key)
        val n = asked.incrementAndGet()
        val rust = native(key)
        if (same.get() >= PROVE_N && n % RECHECK_EVERY != 0L) return rust
        val k = reference(key)
        if (k == rust) same.incrementAndGet() else synchronized(this) { mismatches++ }
        return k
    }

    internal fun native(key: ByteArray): Boolean {
        val b = java.nio.ByteBuffer.wrap(key).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return NativeCore9765.onCurve(b.getLong(0), b.getLong(8), b.getLong(16), b.getLong(24)) == 1
    }

    /** ed25519 point decompression: y >= p is off; else x^2 = (y^2 - 1) / (d y^2 + 1) must be zero or a square (Euler). */
    internal fun reference(key: ByteArray): Boolean {
        val le = key.copyOf()
        le[31] = (le[31].toInt() and 0x7f).toByte()
        val y = BigInteger(1, le.reversedArray())
        if (y >= P) return false
        val y2 = y.multiply(y).mod(P)
        val x2 = y2.subtract(BigInteger.ONE).mod(P).multiply(D.multiply(y2).add(BigInteger.ONE).mod(P).modInverse(P)).mod(P)
        return x2.signum() == 0 || x2.modPow(HALF, P) == BigInteger.ONE
    }

    fun line(): String = "edCurve9765{${if (mismatches > 0L) "KOTLIN_AFTER_MISMATCH" else if (!NativeCore9765.loaded()) "KOTLIN_NO_LIBRARY" else if (same.get() >= PROVE_N) "RUST" else "PROVING ${same.get()}/$PROVE_N"} " +
        "asked=${asked.get()} mismatches=$mismatches}"

    internal fun resetForTest() { asked.set(0); same.set(0); mismatches = 0 }
}
