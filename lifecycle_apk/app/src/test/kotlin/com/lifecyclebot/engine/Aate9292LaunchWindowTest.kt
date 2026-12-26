package com.lifecyclebot.engine
import com.lifecyclebot.engine.truth.LaunchWindow9292
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9292LaunchWindowTest {
    @Test fun historicCustomPairUsesBuyerQuantityNotTodaysQuote() {
        val base = "HTZMw8Mc9eEPD3xVmqrWgpguoNEmRdAzFVmrZm6Qpump"
        val quote = "3NZ9JMVBmGAqocybic2c7LQCJScmgsAZ6vQqTDzcqmJh"
        val feed = com.lifecyclebot.network.ChainLaunchFeed8179
        val program = com.lifecyclebot.network.HeliusCurveTape8354.PUMP_PROGRAM_8354
        val b = java.nio.ByteBuffer.allocate(355).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put(byteArrayOf(-67,-37,127,-45,78,-26,97,-18)).put(io.github.novacrypto.base58.Base58.base58Decode(base))
        b.position(48); b.putLong(100000000000000L).put(1.toByte()).put(ByteArray(32){7}).putLong(100L)
        b.position(299); b.put(io.github.novacrypto.base58.Base58.base58Decode(quote)).putLong(1).putLong(2).putLong(1)
        fun logs(bytes: ByteArray) = listOf("Program $program invoke [1]", "Program data: " + java.util.Base64.getEncoder().encodeToString(bytes), "Program $program success")
        val tx = logs(b.array()); val buys = HashMap<String, Pair<Long,Double>>()
        assertNull(feed.decodeTradeEventLine8179(tx[1]))
        assertTrue(LaunchWindow9292.collectWindowTrade(base,"creator",false,100,tx,buys))
        assertEquals(100000000.0,buys.values.single().second,0.0)
        assertTrue(LaunchWindow9292.collectWindowTrade(base,buys.keys.first(),false,100,tx,buys))
        assertEquals(100000000.0,buys.values.single().second,0.0)
        assertFalse(LaunchWindow9292.collectWindowTrade(base,"creator",false,100,logs(b.array().copyOf(348)),buys))
        b.put(262,1.toByte()); assertNull(feed.openingTrade(logs(b.array())[1]))
    }

    private fun row(sig: String, t: Long, err: Any = JSONObject.NULL) =
        JSONObject().put("signature", sig).put("blockTime", t).put("err", err)

    @Test fun aLostLaunchNeedsBothEndsAndEverySignatureInOrder() {
        val create = row("create", 100)
        val after = row("after", 103)
        val buy = row("buy", 102)
        val failed = row("failed", 101, JSONObject())
        assertEquals(listOf("create" to 100L, "buy" to 102L), LaunchWindow9292.bracket(JSONArray().put(after).put(buy).put(failed).put(create), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(buy).put(create), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(after).put(buy), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(after).put(buy).put(row("hole", 0)).put(create), "create", 100))
        assertNull(LaunchWindow9292.bracket(JSONArray().put(buy).put(after).put(create), "create", 100))
    }

    /** V5.0.9346 — a busy launch's create is past the newest page: the history is walked back and only the window kept. */
    @Test fun aBusyLaunchIsWalkedBackToItsCreate9346() {
        val newest = JSONArray(); for (k in 0 until 1000) newest.put(row("n$k", 5000L - k))
        val kept = JSONArray()
        assertTrue(LaunchWindow9292.keepWindow9346(newest, 100, kept))
        assertEquals("one row after the window is all a later page leaves", 1, kept.length())
        val older = JSONArray().put(row("after", 103)).put(row("buy", 102)).put(row("failed", 101, JSONObject())).put(row("create", 100))
        assertTrue(LaunchWindow9292.keepWindow9346(older, 100, kept))
        assertEquals(listOf("create" to 100L, "buy" to 102L), LaunchWindow9292.bracket(kept, "create", 100))
        assertFalse(LaunchWindow9292.keepWindow9346(JSONArray().put(row("hole", 0)), 100, JSONArray()))
        assertEquals(1000, LaunchWindow9292.PAGE_9346)
        val src = java.io.File("src/main/kotlin/com/lifecyclebot/engine/truth/LaunchWindow9292.kt").readText()
        assertTrue(src.contains("while (pages9346++ < MAX_PAGES_9346)") && src.contains("opts.put(\"before\", before)"))
        // unread facts do not hold a live runner pick; read facts and a too-young launch still do
        val e = com.lifecyclebot.engine.truth.LaunchEdge9275
        assertTrue(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.UNSEEN, true))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.UNSEEN, false))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.REPEAT_CREATOR, true))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.SNIPERS, true))
        assertFalse(e.unseenStandsAside9346(com.lifecyclebot.engine.truth.LaunchEdge9275.Verdict9275.TOO_YOUNG, true))
    }

    /** V5.0.9728 — the opening is asked for from a signature just past it: one small page however busy the coin became. */
    @Test fun theOpeningIsReadFromJustPastItNotFromToday() {
        val mint = "So11111111111111111111111111111111111111112"; val creator = "Maker9728"
        val asked = ArrayList<String>()
        fun balances(vararg raw: String) = JSONArray().apply { raw.forEach { put(JSONObject().put("mint", mint)
            .put("uiTokenAmount", JSONObject().put("amount", it).put("decimals", 6))) } }
        val create = JSONObject().put("slot", 500L).put("blockTime", 100L)
            .put("meta", JSONObject().put("err", JSONObject.NULL).put("postTokenBalances", balances("999000000000000", "1000000000000")))
        assertEquals(1e9, LaunchWindow9292.createdSupply9728(create, mint), 0.0)
        assertEquals("another coin's balances are not this one's", 0.0, LaunchWindow9292.createdSupply9728(create, "other"), 0.0)
        assertNull("a block inside the window proves nothing", LaunchWindow9292.anchor9728(JSONObject().put("blockTime", 102L).put("signatures", JSONArray().put("a")), 100))
        assertEquals("b", LaunchWindow9292.anchor9728(JSONObject().put("blockTime", 103L).put("signatures", JSONArray().put("a").put("b")), 100))
        val out = LaunchWindow9292.window9728(mint, creator, "create", 100_000L, System.nanoTime() + 5_000_000_000L) { method, params ->
            asked += method + ":" + params.opt(0) + ":" + (params.optJSONObject(1)?.optString("before") ?: "")
            when (method) {
                "getTransaction" -> JSONObject().put("result", create)
                "getBlock" -> if (params.getLong(0) == 516L) null else JSONObject().put("result", JSONObject().put("blockTime", 104L).put("signatures", JSONArray().put("x").put("edge")))
                else -> JSONObject().put("result", JSONArray().put(row("create", 100)))
            }
        }
        assertNull("a create with no readable event is not an answer", out)
        assertEquals("a skipped slot asks the next one", listOf("getTransaction:create:", "getBlock:516:", "getBlock:517:"), asked.take(3))
        assertEquals("one page, asked from the signature past the window", 1, asked.count { it.startsWith("getSignaturesForAddress") })
        assertTrue(asked[3].endsWith(":edge"))
        assertEquals("every read of the version constant", 1, com.lifecyclebot.network.ChainLaunchFeed8179.MARKET_TX_VERSION_9101)
        assertEquals("rows from an anchored page need no row after the window", listOf("create" to 100L, "buy" to 102L),
            LaunchWindow9292.bracket(JSONArray().put(row("buy", 102)).put(row("create", 100)), "create", 100, anchored9728 = true))
        val idle = listOf("Program 11111111111111111111111111111111 invoke [1]", "Program 11111111111111111111111111111111 success")
        assertTrue("no pump program, no trade", LaunchWindow9292.collectWindowTrade(mint, creator, false, 100, idle, HashMap()))
        assertFalse("the create must prove itself", LaunchWindow9292.collectWindowTrade(mint, creator, true, 100, idle, HashMap()))
        assertFalse("cut logs prove nothing", LaunchWindow9292.collectWindowTrade(mint, creator, false, 100, idle + "Log truncated", HashMap()))
        // no chain read of a transaction may ask with version 0: a v1 transaction is refused to it (-32015)
        java.io.File("src/main/kotlin").walk().filter { it.extension == "kt" }.forEach { f ->
            assertFalse(f.path, Regex("maxSupportedTransactionVersion\"\\s*,\\s*0").containsMatchIn(f.readText()))
        }
    }

    @Test fun aPromotionSaysWhatItEndedOn9346() {
        val f = com.lifecyclebot.engine.truth.PromoteFate9346
        f.resetForTest9346()
        assertEquals("HARD_REJECT:INTAKE_SAFETY_HARD_REJECT_41", f.fateOf9346("INTAKE_SAFETY_HARD_REJECT_4199:x", 1.0, 5000.0, 9000.0))
        assertEquals("NO_PRICE", f.fateOf9346(null, 0.0, 0.0, 0.0))
        assertEquals("DUST_OR_UNREAD", f.fateOf9346(null, 1e-8, 0.0, Double.NaN))
        assertEquals("INTAKE_REFUSED_PRICED", f.fateOf9346(null, 1e-8, 4000.0, 6000.0))
        f.note9346("LAUNCH_PRINTS_8942", "NO_PRICE"); f.note9346("HEARD_NUDGE_9079", "FAST_LANE")
        assertTrue(f.line9346().contains("LAUNCH_PRINTS>NO_PRICE=1") && f.line9346().contains("HEARD_NUDGE_9079>FAST_LANE=1"))
        f.resetForTest9346()
    }
}
