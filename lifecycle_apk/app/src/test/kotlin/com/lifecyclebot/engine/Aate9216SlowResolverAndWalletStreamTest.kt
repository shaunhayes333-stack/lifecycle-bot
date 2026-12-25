package com.lifecyclebot.engine

import com.lifecyclebot.network.CachedDns9157
import com.lifecyclebot.network.TokenAccountsStream9216
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9216 — 3 Dec 10:11 on 5.0.9215, 27.8 min, 0 trades: one thread inside the system resolver the whole session
 * (refreshBehind9182 31.5 % of running stacks, android_getaddrinfo 43.3 %), 4 providers failing, 774 buys refused
 * WALLET_BLIND_8074; 667 s of 1,666 s in blocking GC with a 7.5 MB wallet response the largest body read.
 */
class Aate9216SlowResolverAndWalletStreamTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aSlowOrFailedSystemLookupSendsRefreshesToDnsOverHttpsFirst() {
        assertFalse(CachedDns9157.slowLookup9216(40L, false))
        assertFalse(CachedDns9157.slowLookup9216(CachedDns9157.SYS_SLOW_MS_9216 - 1, false))
        assertTrue(CachedDns9157.slowLookup9216(CachedDns9157.SYS_SLOW_MS_9216, false))
        assertTrue("a lookup that names nothing", CachedDns9157.slowLookup9216(5L, true))
        assertTrue(CachedDns9157.dohFirst9216(sysSlowUntilMs = 10_000L, nowMs = 9_999L))
        assertFalse("the hold has lapsed: the system resolver is asked again", CachedDns9157.dohFirst9216(10_000L, 10_000L))
        assertFalse(CachedDns9157.dohFirst9216(0L, 1L))
        assertTrue("slow is held long enough for a refresh round, short enough to try the system resolver again", CachedDns9157.SYS_SLOW_HOLD_MS_9216 in 30_000L..CachedDns9157.TTL_MS_9157)
    }

    @Test fun aHeldAnswerIsAlwaysServedAndOnlyTheRefreshThreadAsksDnsOverHttps() {
        val dns = src("network/CachedDns9157.kt")
        val lookup = dns.substringAfter("override fun lookup(hostname: String): List<InetAddress> {").substringBefore("private val missLocks9197")
        val stale = lookup.indexOf("if (e != null && serveStale9182(e.atMs, now)) {")
        val held = lookup.indexOf("if (e != null) {   // V5.0.9216")
        assertTrue(stale in 0 until held)
        assertTrue("before the resolver is ever asked", held < lookup.indexOf("synchronized(missLock9197(hostname)) {"))
        assertFalse("the caller's thread never asks DNS over HTTPS (7528)", lookup.contains("doh9216("))
        assertTrue(lookup.contains("refreshBehind9182(hostname)\n                throw t"))
        val once = dns.substringAfter("private fun refreshOnce9216(hostname: String) {").substringBefore("\n    }\n")
        assertTrue(once.contains("doh9216(hostname) ?: system9216(hostname)"))
        assertTrue(once.contains("else system9216(hostname) ?: doh9216(hostname)"))
        assertTrue(once.contains("retryAtMs9216[hostname] = now + RETRY_MS_9216"))
        assertTrue(dns.contains("if ((retryAtMs9216[hostname] ?: 0L) > System.currentTimeMillis()) return"))
        assertTrue(dns.contains("IdleThreads9728.fixed(REFRESH_THREADS_9216)"))
        val doh = src("network/CloudflareDns.kt").substringAfter("fun doh9216(hostname: String): List<InetAddress> {").substringBefore("\n    }\n")
        assertTrue(doh.contains("listOf(cloudflareDns, googleDns, quad9Dns)"))
        assertFalse("no system fallback inside it", doh.contains("Dns.SYSTEM"))
        assertTrue(CachedDns9157.line9157().contains("refresh9216{ok=") && CachedDns9157.line9157().contains("oldestServedS="))
        assertTrue(src("network/JupiterApi.kt").contains(".dns(if (observationOnly7397) CachedDns9157 else CloudflareDns.INSTANCE)"))
    }

    private fun account(mint: String, ui: String, dec: Int, ext: String = "") =
        """{"account":{"data":{"parsed":{"info":{$ext"isNative":false,"mint":"$mint","owner":"Own3r","state":"initialized","tokenAmount":{"amount":"1","decimals":$dec,"uiAmount":$ui,"uiAmountString":"x"}},"type":"account"},"program":"spl-token","space":165},"executable":false,"lamports":2039280,"owner":"TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA","rentEpoch":18446744073709551615,"space":165},"pubkey":"Acc$mint"}"""

    private fun response(vararg items: String) =
        """{"jsonrpc":"2.0","result":{"context":{"apiVersion":"2.3.6","slot":381000000},"value":[${items.joinToString(",")}]},"id":1}"""

    @Test fun theWalletResponseIsReducedToItsBalancesAsItIsRead() {
        val unparsed = """{"account":{"data":["AQIDBAUG","base64"],"executable":false,"lamports":2039280,"owner":"X","rentEpoch":0,"space":165},"pubkey":"AccRaw"}"""
        val body = response(
            account("MintA", "12.5", 6),
            account("MintZero", "0.0", 6),
            account("MintNull", "null", 9),
            unparsed,
            account("MintT22", "3", 9, ext = """"extensions":[{"extension":"immutableOwner"},{"extension":"transferFeeAmount","state":{"withheldAmount":0}}],"""),
            account("", "7", 6),
        )
        val got = TokenAccountsStream9216.read9216(body.byteInputStream())
        assertEquals(listOf("MintA", "MintT22"), got.map { it.mint })
        assertEquals(12.5, got[0].uiAmount, 0.0); assertEquals(6, got[0].decimals)
        assertEquals(3.0, got[1].uiAmount, 0.0); assertEquals(9, got[1].decimals)
        assertTrue(TokenAccountsStream9216.read9216("""{"jsonrpc":"2.0","error":{"code":-32005,"message":"Too many requests"},"id":1}""".byteInputStream()).isEmpty())
        assertTrue(TokenAccountsStream9216.read9216(response().byteInputStream()).isEmpty())
        // a whale: 6,000 accounts, 40 with a balance
        val whale = response(*Array(6_000) { i -> account("M$i", if (i % 150 == 0) "1.0" else "0", 6) })
        assertTrue(whale.length > 2_000_000)
        assertEquals(40, TokenAccountsStream9216.read9216(whale.byteInputStream()).size)
        assertTrue(TokenAccountsStream9216.line9216().contains("largestWallet=6000 accounts"))
    }

    @Test fun theInsiderScanReadsTheStreamAndTheMapIsWritten() {
        val t = src("perps/InsiderWalletTracker.kt")
        val rpc = t.substringAfter("private suspend fun rpcGetTokenAccounts(").substringBefore("// PRICE + SYMBOL RESOLUTION")
        assertTrue(rpc.contains("response.body?.byteStream()"))
        // V5.0.9734 — 5.0.9732 reads the same stream through the reader that tells a refusal from an empty wallet
        assertTrue(rpc.contains("com.lifecyclebot.network.TokenAccountsStream9216.readAnswered9732(stream)"))
        fun read(body: String) = com.lifecyclebot.network.TokenAccountsStream9216.readAnswered9732(body.byteInputStream())
        org.junit.Assert.assertNull("a refusal is not an empty wallet", read("""{"jsonrpc":"2.0","error":{"code":429,"message":"Too many requests"},"id":1}"""))
        org.junit.Assert.assertEquals(0, read("""{"jsonrpc":"2.0","result":{"value":[]},"id":1}""")!!.size)
        assertFalse("the body is not taken as text", rpc.contains("body?.string()"))
        assertTrue(t.contains("val mint = account.mint       // V5.0.9216"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("## 322. A slow resolver and a 7.5 MB wallet response (9216)"))
    }
}
