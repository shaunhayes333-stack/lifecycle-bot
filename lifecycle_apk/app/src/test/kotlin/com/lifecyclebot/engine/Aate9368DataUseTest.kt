package com.lifecyclebot.engine

import com.lifecyclebot.network.NetBytes9368
import com.lifecyclebot.network.SharedHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9368 — every byte the app takes is metered by owner; failed whale transactions are not downloaded. */
class Aate9368DataUseTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    @Test fun aHostKeyAndARate() {
        assertEquals("http:api.helius.xyz", NetBytes9368.httpKey9368("API.helius.xyz"))
        assertEquals("http:dexscreener.com", NetBytes9368.httpKey9368("www.dexscreener.com"))
        assertEquals(60.0, NetBytes9368.mbPerHour9368(1_048_576L * 60, 3_600_000L), 1e-9)
        assertTrue(NetBytes9368.mbPerHour9368(5L, 0L).isNaN())
    }

    @Test fun theWireInterceptorChargesTheBytesReadToTheHost() {
        val payload = "x".repeat(4321)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(payload.toResponseBody("text/plain".toMediaType())).build()
        }.build()
        // the counted body is what a network interceptor returns; read it the way a caller does
        val chain = object : okhttp3.Interceptor.Chain {
            val req = Request.Builder().url("https://meter9368.example/a").build()
            override fun request() = req
            override fun proceed(request: Request) = client.newCall(request).execute()
            override fun connection() = null
            override fun call() = client.newCall(req)
            override fun connectTimeoutMillis() = 0
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun readTimeoutMillis() = 0
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
            override fun writeTimeoutMillis() = 0
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit) = this
        }
        val r = NetBytes9368.Wire.intercept(chain)
        assertEquals(payload, r.body!!.string())
        assertEquals(4321L to 1L, NetBytes9368.row9368("http:meter9368.example"))
        assertTrue(NetBytes9368.statusLine9368().startsWith("netBytes9368[upS="))
    }

    @Test fun theWiring() {
        assertTrue(SharedHttpClient.base.networkInterceptors.contains(NetBytes9368.Wire))
        assertTrue(src("engine/truth/HeliusCreditEconomy7881.kt").contains("com.lifecyclebot.network.NetBytes9368.ws(stream, bytes)"))
        for ((f, n) in listOf("PumpFunWS" to "PUMPPORTAL_WS", "PumpFunWebSocket" to "PUMPFUN_WS", "DexScreenerWebSocket" to "DEXSCREENER_WS",
                "DexExtras9016" to "DEX_EXTRAS_WS", "PythHermesStream" to "PYTH_SSE"))
            assertTrue(f, src("network/$f.kt").contains("NetBytes9368.ws(\"$n\""))
        assertTrue(src("network/HeliusEnhancedWS.kt").contains(
            "put(JSONObject().put(\"accountInclude\", JSONArray(watchedAccounts)).put(\"vote\", false).put(\"failed\", false))"))
        assertTrue(src("engine/TradePath9074.kt").contains("com.lifecyclebot.network.NetBytes9368.statusLine9368()"))
        assertTrue(File("../../docs/DATA_MAP.md").readText().contains("Every byte the app takes has an owner (9368)"))
    }
}
