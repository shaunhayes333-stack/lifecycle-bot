package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.MintSupply8418
import com.lifecyclebot.engine.truth.MintSupply8418.Source8418
import com.lifecyclebot.engine.truth.MintSupply8418.Supply8418
import java.math.BigDecimal
import java.math.BigInteger
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9320MintSupplyMemoTest {
    private fun record(raw: BigInteger, decimals: Int) = Supply8418("FullCaseSensitive9320pump", raw, decimals, 123L, 456L, Source8418.MINT_ACCOUNT)
    private fun exact(s: Supply8418) = BigDecimal(s.rawAmount).movePointLeft(s.decimals).toDouble()

    @Test fun repeated_reads_preserve_exact_conversion_for_tiny_large_negative_zero_and_overflow_values() {
        val raw = listOf(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE.negate(), BigInteger("18446744073709551615"),
            BigInteger("123456789012345678901234567890123456789"), BigInteger.TEN.pow(600))
        for (amount in raw) for (decimals in listOf(-1,0,6,9,18,19)) {
            val s = record(amount, decimals); val bits = exact(s).toRawBits()
            repeat(100) { assertEquals("raw=$amount decimals=$decimals", bits, s.wholeTokens.toRawBits()) }
            assertEquals(amount, s.rawAmount); assertEquals(decimals, s.decimals)
        }
    }
    @Test fun warmed_copy_gets_its_own_conversion_and_does_not_change_record_identity_or_serialization() {
        val original = record(BigInteger("1000000000000000"), 6)
        val equalCold = original.copy()
        val text = MintSupply8418.encodeLine8418(original); val hash = original.hashCode()
        assertEquals(1e9, original.wholeTokens, 0.0)
        assertEquals(equalCold, original); assertEquals(hash, original.hashCode())
        assertEquals(text, MintSupply8418.encodeLine8418(original))
        val changedRaw = original.copy(rawAmount=BigInteger("1234567890123456789"), slot=124L)
        val changedScale = original.copy(decimals=9)
        assertEquals(exact(changedRaw).toRawBits(), changedRaw.wholeTokens.toRawBits())
        assertEquals(1e6, changedScale.wholeTokens, 0.0)
        assertEquals(original, MintSupply8418.decodeLine8418(text))
    }
    @Test fun invalid_and_unknown_supply_remain_invalid_and_unknown() {
        for ((amount,decimals) in listOf("0" to 6, "-1" to 6, "NaN" to 6, "Infinity" to 6,
            "1" to -1, "1" to 19, BigInteger.TEN.pow(600).toString() to 6)) {
            val result = JSONObject().put("context",JSONObject().put("slot",1))
                .put("value",JSONObject().put("amount",amount).put("decimals",decimals))
            assertNull("$amount at $decimals", MintSupply8418.fromTokenSupplyResult8418("Mint9320",result,1L))
        }
        assertTrue(MintSupply8418.capOf8418(Double.NaN,1.0).isNaN())
        assertTrue(MintSupply8418.capOf8418(1.0,Double.NaN).isNaN())
    }
    @Test fun concurrent_first_reads_have_identical_bits_and_keep_all_source_metadata() {
        val s = record(BigInteger("123456789012345678901234567890123456789"),18)
        val expected = exact(s).toRawBits(); val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val jobs=(0 until 32).map { pool.submit<Long> { check(start.await(5,TimeUnit.SECONDS));
                var bits=0L; repeat(1_000) { bits=s.wholeTokens.toRawBits(); check(bits==expected) }; bits } }
            start.countDown(); jobs.forEach { assertEquals(expected,it.get(5,TimeUnit.SECONDS).toLong()) }
            assertEquals(123L,s.slot); assertEquals(456L,s.observedAtMs); assertEquals(Source8418.MINT_ACCOUNT,s.source)
        } finally { pool.shutdownNow(); check(pool.awaitTermination(5,TimeUnit.SECONDS)) }
    }
    @Test fun conversion_errors_stay_lazy_and_are_not_replaced_by_a_fabricated_number() {
        val s = record(BigInteger.TEN,Int.MIN_VALUE) // construction itself never performs conversion
        val expected = try { exact(s); null } catch (error: ArithmeticException) { error.javaClass }
        assertNotNull(expected)
        repeat(2) {
            val actual = try { s.wholeTokens; null } catch (error: ArithmeticException) { error.javaClass }
            assertEquals(expected,actual)
        }
    }
}
