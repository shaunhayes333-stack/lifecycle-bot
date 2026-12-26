package com.lifecyclebot.engine

import com.lifecyclebot.network.RaydiumSellSource
import com.lifecyclebot.network.SellSourceUnavailable
import com.lifecyclebot.network.TxRead9742
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class AateRaydiumSellSourceTest {
    private fun account(name: String, amount: String, owner: String = "owner", mint: String = "coin",
                        state: String = "initialized"): JSONObject {
        val info = JSONObject().put("owner", owner).put("mint", mint).put("state", state)
            .put("tokenAmount", JSONObject().put("amount", amount))
        return JSONObject().put("pubkey", name).put("account", JSONObject().put("data",
            JSONObject().put("parsed", JSONObject().put("info", info))))
    }

    private fun reply(vararg rows: JSONObject) = JSONObject().put("value", JSONArray(rows.toList()))

    @Test fun firstProvenSourceStopsTheRest() {
        val started = mutableListOf<Int>()
        val stopped = mutableListOf<Int>()
        val address = RaydiumSellSource.resolve("owner", "coin", 100L, 6) { i, done ->
            started.add(i)
            done(when (i) {
                0 -> null
                1 -> reply()
                2 -> reply(account("small", "99"), account("other", "100", owner = "old"))
                else -> reply(account("this", "100"), account("wrong", "900", mint = "else"))
            })
            TxRead9742.Started { stopped.add(i) }
        }
        assertEquals("this", address)
        assertEquals(listOf(0, 1, 2, 3), started)
        assertEquals(started, stopped)
    }

    private fun resolve(vararg rows: JSONObject) = RaydiumSellSource.resolve("owner", "coin", 100L, 1) { _, done ->
        done(reply(*rows))
        TxRead9742.Started {}
    }

    @Test fun preserveLargestSingleAccountAndOrderOnTie() {
        assertEquals("a", resolve(account("a", "102"), account("b", "102"), account("c", "101")))
        assertEquals("b", resolve(account("a", "102"), account("b", "18446744073709551615")))
    }

    @Test fun cannotSpendASumAcrossAccountsOrUnusableBalances() {
        assertThrows(SellSourceUnavailable::class.java) {
            resolve(account("first", "60"), account("second", "40"), account("frozen", "120", state = "frozen"),
                account("negative", "-1"), account("malformed", "1.1"), account("", "500"),
                account("overflow", "18446744073709551616"), JSONObject())
        }
    }

    @Test fun failedStartLeavesLaterProviderAvailable() {
        assertEquals("one", RaydiumSellSource.resolve("owner", "coin", 100L, 2) { i, done ->
            if (i == 0) throw IllegalArgumentException("provider")
            done(reply(account("one", "100")))
            TxRead9742.Started {}
        })
    }

    @Test fun allSilentProvidersShareOneDeadline() {
        val stopped = AtomicInteger()
        var late: ((JSONObject?) -> Unit)? = null
        val before = System.nanoTime()
        assertThrows(SellSourceUnavailable::class.java) {
            RaydiumSellSource.resolve("owner", "coin", 100L, 5) { _, done ->
                late = done
                TxRead9742.Started { stopped.incrementAndGet() }
            }
        }
        val elapsed = (System.nanoTime() - before) / 1_000_000
        assertEquals(5, stopped.get())
        assertTrue("one four-second budget, elapsed=$elapsed", elapsed in 3_850L..6_500L)
        late!!(reply(account("stale", "500")))
        assertEquals("new", resolve(account("new", "100")))
    }
}
