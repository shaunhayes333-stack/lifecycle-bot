package com.lifecyclebot.network

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** V5.0.9723 — the bot's own free feed: real launches and graduations read from the public node, and who carries which socket. */
class Aate9723OwnFeedTest {
    private val recorded = JSONObject(File("src/test/resources/own_feed_9723.json").readText())
    private fun logs(key: String): List<String> = recorded.getJSONArray(key).let { a -> List(a.length()) { a.getString(it) } }
    private fun src(name: String) = File("src/main/kotlin/com/lifecyclebot/$name").readText()

    @Test fun aRecordedLaunchReadsAsPumpPortalsFrame() {
        val line = logs("launch").first { it.startsWith(HeliusCurveTape8354.CREATE_LINE_PREFIX_8840) }
        val ev = ChainLaunchFeed8179.decodeCreateEventLine8840(line)!!
        assertEquals("79BZeJ1MWJP5s5gdp2L4SRvGZt7yyzSB9Z6gpukGpump", ev.mint)
        assertEquals(30.0, ev.virtualSol9723, 0.0)
        assertEquals(1_073_000_000.0, ev.virtualTokens9723, 0.0)
        assertEquals(1_000_000_000.0, ev.supply9723, 0.0)
        val born = OwnFeed9723.createFrame(ev, null, "sig")
        assertEquals("create", born.getString("txType"))
        assertEquals("pump", born.getString("pool"))
        assertEquals("GG", born.getString("symbol"))
        assertEquals(ev.bondingCurve, born.getString("bondingCurveKey"))
        assertEquals(27.96, born.getDouble("marketCapSol"), 0.01)
    }

    @Test fun theCreatorsOwnBuyMovesTheFirstPrice() {
        val ev = ChainLaunchFeed8179.decodeCreateEventLine8840(logs("launch").first { it.startsWith(HeliusCurveTape8354.CREATE_LINE_PREFIX_8840) })!!
        val buy = ChainLaunchFeed8179.TradeEvent8179(ev.mint, 3.0, 97_545_454.0, true, ev.user, ev.timestampSec, 33.0, 975_454_545.0, 3.0, 695_554_545.0)
        val frame = OwnFeed9723.createFrame(ev, buy, "sig")
        assertEquals(33.0, frame.getDouble("vSolInBondingCurve"), 0.0)
        assertEquals(33.83, frame.getDouble("marketCapSol"), 0.01)
    }

    @Test fun aCurveNotQuotedInSolStatesNoPrice() {
        val ev = ChainLaunchFeed8179.decodeCreateEventLine8840(logs("launch").first { it.startsWith(HeliusCurveTape8354.CREATE_LINE_PREFIX_8840) })!!
        val usdc = OwnFeed9723.createFrame(ev.copy(quoteMint8952 = ChainLaunchFeed8179.USDC_8179), null, "sig")
        assertFalse(usdc.has("vSolInBondingCurve")); assertFalse(usdc.has("marketCapSol"))
        val old = OwnFeed9723.createFrame(ev.copy(virtualSol9723 = Double.NaN), null, "sig")
        assertFalse("an event that states no reserves gets none", old.has("vSolInBondingCurve"))
    }

    @Test fun aRecordedGraduationNamesItsCoin() {
        assertEquals(listOf("32L6SC5TcQ9shAsNVsVjvCpfGtHrMtCATuXTop9Apump"), logs("graduation").mapNotNull { OwnFeed9723.graduatedMint(it) })
        assertTrue(logs("launch").mapNotNull { OwnFeed9723.graduatedMint(it) }.isEmpty())
    }

    @Test fun aRefusedKeyMovesTheCoinSocketAndANewKeyIsTriedAtOnce() {
        val now = 1_800_000_000_000L
        assertTrue("no key", OwnFeed9723.useFree("", now))
        assertFalse(OwnFeed9723.useFree("old", now))
        OwnFeed9723.heliusRefused("old", 403, 0L, now)
        assertTrue(OwnFeed9723.useFree("old", now + 9 * 60_000L))
        assertFalse("Helius is tried again", OwnFeed9723.useFree("old", now + 10 * 60_000L))
        assertFalse("a replaced key goes to Helius", OwnFeed9723.useFree("new", now))
        OwnFeed9723.heliusOpened()
        assertFalse(OwnFeed9723.useFree("old", now))
        assertEquals(listOf(10L, 20L, 40L, 60L, 60L), (1..5).map { OwnFeed9723.holdMs(it, 0L) / 60_000L })
        assertEquals("never under the provider's own wait", 90L, OwnFeed9723.holdMs(1, 90 * 60_000L) / 60_000L)
        assertTrue(listOf(401, 403, 429).all(OwnFeed9723::refusesKey)); assertFalse(OwnFeed9723.refusesKey(503))
        assertEquals(listOf(2L, 4L, 8L, 256L, 300L, 300L), listOf(1, 2, 3, 8, 9, 40).map { OwnFeed9723.freeRetryMs(it) / 1000L })
    }

    @Test fun theOldStreamsStayAndEachCoinIsAdmittedOnce() {
        val pump = src("network/PumpFunWS.kt")
        assertTrue(pump.contains("launchFrame9723(j, fromPumpPortal = true)"))
        assertTrue(pump.contains("if (!firstHeard9723(mint)) {"))
        assertTrue(src("network/HeliusWebSocket.kt").contains("if (free) OwnFeed9723.SOCKET_URL else \"wss://mainnet.helius-rpc.com/?api-key=\$apiKey\""))
        val feed = src("network/ChainLaunchFeed8179.kt")
        assertTrue(feed.contains("if (HeliusSocketShare8191.attached8191()) {"))
        assertTrue("Helius still reads a transaction the free node did not", feed.contains("val text: String? = free9723 ?: run {"))
        assertTrue(src("engine/truth/HeliusCreditEconomy7881.kt").contains("if (free9723) return"))
    }
}
