package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.FullHolderRead9410 as F
import com.lifecyclebot.engine.truth.OnChainHolderConcentration7379 as H
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/** V5.0.9410 — the buy door reads a fresh list, and an unanswered read is answered from the coin's whole holder list. */
class Aate9410FullHolderListTest {
    private fun slice(ownerByte: Int, amount: Long): String {
        val b = ByteArray(40)
        for (i in 0 until 32) b[i] = ownerByte.toByte()
        for (i in 0 until 8) b[32 + i] = ((amount ushr (8 * i)) and 0xff).toByte()
        return java.util.Base64.getEncoder().encodeToString(b)
    }

    @Test fun aPageParses() {
        val acc = { s: String -> JSONObject().put("pubkey", "x").put("account", JSONObject().put("data", JSONArray().put(s).put("base64"))) }
        val result = JSONObject().put("context", JSONObject().put("slot", 5L)).put("value",
            JSONObject().put("accounts", JSONArray().put(acc(slice(7, 1_000_000L))).put(acc(slice(7, 5L)))).put("paginationKey", "Next1"))
        val page = F.parsePage9410(result)!!
        assertEquals(2, page.first.size)
        assertEquals(BigInteger.valueOf(1_000_000L), page.first[0].second)
        assertEquals("Next1", page.second)
        val end = JSONObject().put("value", JSONObject().put("accounts", JSONArray()).put("paginationKey", JSONObject.NULL))
        assertNull("an empty page ends the read", F.parsePage9410(end)!!.second)
        assertNull("a slice of the wrong size is not read", F.parsePage9410(JSONObject().put("value",
            JSONObject().put("accounts", JSONArray().put(acc("AAAA"))))))
    }

    @Test fun theU64AndTheMint() {
        val b = ByteArray(8) { if (it == 0) 0x01 else if (it == 7) 0x80.toByte() else 0 }
        assertEquals(BigInteger.ONE.shiftLeft(63).add(BigInteger.ONE), F.u64le9410(b, 0))
        val supply = ByteArray(8).also { it[0] = 0x00; it[1] = 0x10 }   // 4096
        val r = JSONObject().put("context", JSONObject().put("slot", 9L)).put("value", JSONObject()
            .put("owner", "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb")
            .put("data", JSONArray().put(java.util.Base64.getEncoder().encodeToString(supply)).put("base64")))
        val m = F.parseMint9410(r, 1L)!!
        assertEquals(BigInteger.valueOf(4096L), m.supply)
        assertEquals(9L, m.slot)
    }

    @Test fun ownersSumAndTheGap() {
        val s = F.sumByOwner9410(listOf("a" to BigInteger.TEN, "a" to BigInteger.ONE, "b" to BigInteger.ZERO))
        assertEquals(BigInteger.valueOf(11L), s["a"])
        assertFalse("zero balances dropped", s.containsKey("b"))
        assertTrue(F.due9410(null, 0L))
        assertFalse(F.due9410(0L, 29_999L))
        assertTrue(F.due9410(0L, 30_000L))
        val das = JSONObject().put("token_accounts", JSONArray().put(JSONObject().put("owner", "o").put("amount", 12L)))
        assertEquals(BigInteger.valueOf(12L), F.parseDas9410(das)!![0].second)
    }

    @Test fun unknownCases() {
        val v = H.Verdict8418(pct = 10.0, complete = false, holders = 4, venueExcluded = 3, unclassified = 0, unread = 1)
        assertEquals("accountMissing", H.unknownWhy9410(v, 1))
        assertEquals("programUnread", H.unknownWhy9410(v, 0))
        assertEquals("cappedFewOwners", H.unknownWhy9410(v.copy(unread = 0), 0))
    }

    @Test fun theWiring() {
        val s = File("src/main/kotlin/com/lifecyclebot/engine/truth/OnChainHolderConcentration7379.kt").readText()
        assertTrue(s.contains("val got = observation8522(mint, ageMs, fresh9410 = true)"))
        assertTrue(s.contains("FullHolderRead9410.ask9410(mint)"))
        assertTrue(s.contains("rpc(\"getTokenLargestAccounts\", JSONArray().put(mint), cached = !fresh9410)"))
        assertTrue(H.statusLine9401().contains("lastUnknown9410["))
        assertTrue(F.line9410().startsWith("fullHolders9410{"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 5.0.9410."))
    }
}
