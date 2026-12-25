package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AddressText9729
import com.lifecyclebot.engine.truth.CandidateAdmission8136
import com.lifecyclebot.engine.truth.NetEdge8030
import com.lifecyclebot.engine.truth.ResearchRow9729
import io.github.novacrypto.base58.Base58
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import java.util.Random

/** V5.0.9729: a cheaper reading gives the same answer as the one it replaces. */
class Aate9729RowAndAddressTest {
    private val row = "{\"t\":1798049171182,\"horizonMs\":3600000,\"mint\":\"So1\",\"lane\":\"MOONSHOT\",\"admitted\":false,\"net\":-12.5," +
        "\"gross\":null,\"cost\":1e-05,\"zero\":0,\"neg\":-3,\"big\":12345678901,\"reason\":\"a \\\"quoted\\\" \\u0041\\\\ {,}\"," +
        "\"diag8891\":{\"accepted\":4,\"note\":\"}]\",\"in\":{\"x\":[1,2,{\"y\":null}]}},\"arr\":[1.5,\"s\",true], \"empty\":{} }"

    private fun same(line: String) {
        val plain = JSONObject(line); val read = ResearchRow9729.of(line)
        assertTrue(read is ResearchRow9729)
        for (k in plain.keys().asSequence().toList() + listOf("absent", "note", "x", "")) {
            assertEquals(k, plain.has(k), read.has(k)); assertEquals(k, plain.isNull(k), read.isNull(k))
            assertEquals(k, plain.opt(k)?.toString(), read.opt(k)?.toString()); assertEquals(k, plain.opt(k)?.javaClass, read.opt(k)?.javaClass)
            assertEquals(k, plain.optString(k), read.optString(k)); assertEquals(k, plain.optLong(k, -7L), read.optLong(k, -7L))
            assertEquals(k, plain.optInt(k, -7), read.optInt(k, -7)); assertEquals(k, plain.optBoolean(k), read.optBoolean(k))
            assertEquals(k, plain.optDouble(k, Double.NaN), read.optDouble(k, Double.NaN), 0.0)
            assertEquals(k, plain.optJSONObject(k)?.toString(), read.optJSONObject(k)?.toString())
            assertEquals(k, plain.optJSONArray(k)?.toString(), read.optJSONArray(k)?.toString())
        }
        assertEquals(plain.toString(), read.toString())
        assertEquals(plain.length(), read.length())
    }

    @Test fun `a row read from its own text answers every question as the full parse does`() {
        same(row); same("{ \"a\" : 1 , \"b\" : \"\" }"); same("{\"mint\":\"ünïcode ✓\",\"v\":[]}")
        val read = ResearchRow9729.of(row)
        assertSame(read.optJSONObject("diag8891"), read.optJSONObject("diag8891"))
        assertEquals(4, read.getJSONObject("diag8891").getInt("accepted"))
        assertTrue(runCatching { read.getJSONObject("lane") }.isFailure)
        assertTrue(runCatching { read.getString("absent") }.isFailure)
    }

    @Test fun `a number read from the text is the number the full parse reads`() {
        same("{\"a\":-0.05,\"b\":0.1,\"c\":-56.3361,\"d\":1.34067e+06,\"e\":-1E-9,\"f\":0.0,\"g\":-0.0,\"h\":123456789012345.6,\"i\":0.30000000000000004," +
            "\"j\":9007199254740993,\"k\":\"12.5\",\"l\":true,\"m\":false,\"n\":null,\"o\":-7,\"p\":0,\"q\":0.000000000000000000001234}")
        val random = java.util.Random(9730)
        repeat(20_000) {
            val v = (random.nextLong() % 1_000_000_000L) / 1000.0 * Math.pow(10.0, (random.nextInt(13) - 6).toDouble())
            for (text in listOf(v.toString(), java.math.BigDecimal(v).setScale(5, java.math.RoundingMode.HALF_UP).toPlainString())) {
                val line = "{\"v\":$text}"
                assertEquals(text, JSONObject(line).optDouble("v"), ResearchRow9729.of(line).optDouble("v"), 0.0)
            }
        }
    }

    @Test fun `a written row becomes a plain object that keeps every field`() {
        val read = ResearchRow9729.of(row)
        read.put("lane", "TREASURY").put("added", 2L)
        read.remove("neg")
        val plain = JSONObject(row).put("lane", "TREASURY").put("added", 2L).also { it.remove("neg") }
        assertEquals(plain.toString(), read.toString())
        assertFalse(read.has("neg")); assertNull(read.opt("neg"))
    }

    @Test fun `a cut or damaged line is refused as the full parse refuses it`() {
        for (cut in listOf(row.dropLast(1), row.dropLast(30), "", "[]", "{\"a\":}", "{\"a\" 1}", "{\"a\":1", "{\"a\":\"x}", "{\"a\":[1,2}"))
            assertEquals(cut, runCatching { JSONObject(cut) }.isFailure, runCatching { ResearchRow9729.of(cut) }.isFailure)
        // an escaped field name is left to the full parse
        val odd = "{\"a\\u0062\":1}"
        assertFalse(ResearchRow9729.of(odd) is ResearchRow9729); assertEquals(1, ResearchRow9729.of(odd).getInt("ab"))
        same("{}".let { "{\"only\":true}" })
    }

    @Test fun `an address is written as base58 writes it and an address seen before is the same text`() {
        val r = Random(9729)
        val bytes = ByteArray(40 * 1024).also { r.nextBytes(it) }
        for (i in 0 until 1024) for (z in 0 until (i % 34).coerceAtMost(32)) bytes[i * 40 + 3 + z] = 0
        for (i in 0 until 1024) {
            val at = i * 40 + 3
            assertEquals(Base58.base58Encode(bytes.copyOfRange(at, at + 32)), AddressText9729.at(bytes, at))
        }
        assertSame(AddressText9729.at(bytes, 3), AddressText9729.at(bytes.copyOfRange(3, 35), 0))
        assertEquals(Base58.base58Encode(ByteArray(32) { -1 }), AddressText9729.at(ByteArray(32) { -1 }, 0))
        assertTrue(runCatching { AddressText9729.at(ByteArray(33), 2) }.isFailure)
        assertTrue(runCatching { AddressText9729.at(ByteArray(40), -1) }.isFailure)
    }

    @Test fun `a number is printed as the exact decimal rounding prints it`() {
        val r = Random(1)
        val cases = (0 until 200_000).map { (r.nextGaussian() * Math.pow(10.0, r.nextInt(14) - 6.0)) } +
            listOf(0.0, -0.0, 0.05, 0.15, 0.25, 1.005, 2.675, -0.04, -0.05, 9.95, 99.95, 1e9, 1e15, -1e-9, 0.5, 1.5, 0.1 + 0.2, Double.MIN_VALUE)
        for (v in cases) for (places in 0..6)
            assertEquals("$v/$places", BigDecimal.valueOf(v).setScale(places, RoundingMode.HALF_UP).toPlainString(), NetEdge8030.fixed8949(v, places))
        for (v in cases) assertEquals("$v", String.format(Locale.US, "%+.1f", v), CandidateAdmission8136.fmt8136(v))
        assertEquals("-", CandidateAdmission8136.fmt8136(Double.NaN)); assertEquals("NaN", NetEdge8030.fixed8949(Double.NaN, 2))
    }

    @Test fun `a repeated refusal is written once in thirty seconds and every change of verdict at once`() {
        val refuse = CandidateAdmission8136.Terminal8136.REFUSE; val wait = CandidateAdmission8136.Terminal8136.DEFER_DATA
        fun w(lane: String, t: CandidateAdmission8136.Terminal8136, why: String, at: Long) =
            CandidateAdmission8136.writesVerdict9729("Coin9729", lane, "LIVE", t, why, at)
        assertTrue(w("MOONSHOT", refuse, "NO_SUPPORTED_EDGE:-3.1", 1_000_000L))
        assertFalse(w("MOONSHOT", refuse, "NO_SUPPORTED_EDGE:-4.7", 1_002_000L))
        assertTrue(w("EXPRESS", refuse, "NO_SUPPORTED_EDGE:-4.7", 1_002_000L))
        assertTrue(w("MOONSHOT", refuse, "SPENT_MOVE", 1_003_000L))
        assertTrue(w("MOONSHOT", wait, "SPENT_MOVE", 1_004_000L))
        assertFalse(w("MOONSHOT", wait, "SPENT_MOVE", 1_033_000L))
        assertTrue(w("MOONSHOT", wait, "SPENT_MOVE", 1_034_000L))
        repeat(3) { assertTrue(w("MOONSHOT", CandidateAdmission8136.Terminal8136.ADMIT, "", 1_034_000L)) }
    }
}
