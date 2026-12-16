package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.EarlyBuyerBook9573
import com.lifecyclebot.engine.truth.EarlyBuyerBook9573.Buy
import com.lifecyclebot.engine.truth.EarlyBuyers9573
import com.lifecyclebot.engine.truth.LaunchReplay8744
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V5.0.9573 — owner, 14 Dec: "Start all four" (the early buyer tracker) and "its still full of badly built code built on
 * misinterpreted and old logic. nithing gets updated in full just passed over". The runner miner reads a runner's true
 * first buyers from the phone's own record, knows when a chain read never reached the coin's start, and keeps every coin
 * a hit wallet bought afterwards, runner or not, one row per flagged coin (R148).
 */
class Aate9573EarlyBuyersTest {
    private fun src(p: String) = File("src/main/kotlin/com/lifecyclebot/$p").readText()

    private val names = listOf("SNIPER", "CREATOR", "SELF", "EARLY1", "EARLY2", "DUST")

    /** A launch printed every 10 s from second 0, all live buys; [wallets] are ids into [names] by print index. */
    private fun path(prices: List<Double>, wallets: Map<Int, Int>, sol: (Int) -> Double = { 0.5 }): LaunchReplay8744.Path8748 {
        val n = prices.size
        return LaunchReplay8744.clean8748(LongArray(n) { it * 10_000L }, prices.toDoubleArray(), BooleanArray(n) { true },
            BooleanArray(n) { true }, DoubleArray(n) { sol(it) }, IntArray(n) { wallets[it] ?: -1 }, 1_800_000_000_000L)
    }
    private val rising = (0..60).map { 1.0e-7 * (1.0 + it * 0.1) }          // 7x over ten minutes
    private val dumping = (0..60).map { 1.0e-7 * Math.pow(0.95, it.toDouble()) }

    @Test fun earlyBuyersAreTheFirstBuyersLessSnipersTheCreatorAndTheBot() {
        val x = path(rising, mapOf(0 to 0, 1 to 1, 2 to 2, 3 to 3, 4 to 5, 5 to 4)) { if (it == 4) 0.01 else 0.5 }
        val buys = EarlyBuyers9573.earlyBuys9573(x, names, creator = "CREATOR", self = "SELF", delayMs = 10_000L, costPct = 3.0, runnerX = 3.9)
        assertEquals("the sniper (second 0), the creator, the bot and the dust buy are not early buyers", listOf("EARLY1", "EARLY2"), buys.map { it.wallet })
        val b = buys[0]
        assertEquals(30, b.sec)
        // bought at print 3, the follower enters 10 s later at print 4 (1.4e-7); the hour's high is 7.0e-7: 5x
        assertEquals(400.0, b.peakPct, 1e-6)
        assertEquals("the follower's entry first stood at 3.9x (5.46e-7) at print 45 (5.5e-7)", 1_800_000_000_000L + 450_000L, b.crossMs)
        assertEquals(1_800_000_000_000L + 30_000L, b.buyMs)
        val down = EarlyBuyers9573.earlyBuys9573(path(dumping, mapOf(3 to 3)), names, "", "", 10_000L, 3.0, 4.0).single()
        assertEquals("a coin that only fell never crossed", 0L, down.crossMs)
        assertEquals(0.0, down.peakPct, 1e-9)
        assertTrue(down.netPct < 0.0)
        assertEquals("the runner bar is the bot's own (RunnerCapture8017: +300 % is 4x)", 4.0, EarlyBuyers9573.runnerX9573(), 1e-12)
    }

    private fun buy(w: String, atMs: Long, crossMs: Long, peak: Double = if (crossMs > 0L) 500.0 else 10.0) =
        Buy(w, 30, atMs, 0.5, peak, if (crossMs > 0L) 80.0 else -33.0, crossMs)

    @Test fun aWalletThatBuysEverythingIsShownCoinByCoinNotAsARunnerPicker() {
        val book = EarlyBuyerBook9573()
        // runner A: PICKER and SPRAY both bought it early; it crossed 4x at t=1000
        book.onLaunch("RUNNERAaaaaa", 0L, listOf(buy("PICKER", 30L, 1_000L), buy("SPRAY", 40L, 1_000L)))
        assertTrue("nobody had a hit before the first runner", book.flagRows().isEmpty())
        assertEquals(2, book.wallets())
        // coin B was bought by SPRAY before A had run: not a flag (the hit was not known yet)
        book.onLaunch("COINBbbbbbbb", 500L, listOf(buy("SPRAY", 600L, 0L)))
        assertTrue(book.flagRows().isEmpty())
        // three duds SPRAY bought after A ran: each is one flagged coin, each graded
        for ((i, m) in listOf("DUDCcccccccc", "DUDDdddddddd", "DUDEeeeeeeee").withIndex())
            book.onLaunch(m, 2_000L + i * 1_000L, listOf(buy("SPRAY", 2_100L + i * 1_000L, 0L)))
        // runner F: PICKER bought it after A ran: flagged, and it ran
        book.onLaunch("RUNNERFfffff", 9_000L, listOf(buy("PICKER", 9_100L, 9_900L), buy("NEWBIE00FULLADDRESS", 9_200L, 9_900L)))
        assertEquals(4L, book.flaggedCoins); assertEquals(1L, book.flaggedRan)
        val flags = book.flagRows()
        assertEquals("one row per flagged coin, newest first", 4, flags.size)
        assertTrue(flags[0], flags[0].startsWith("EARLY_BUYER_FLAG_9573 mint=RUNNERFfffff") && flags[0].contains("wallet=PICKER") && flags[0].contains("runnersBefore=1"))
        assertTrue("the third dud shows what SPRAY had done since its hit: 0 ran of 2 bought", flags[1].contains("mint=DUDEeeeeeeee") && flags[1].contains("sinceThen=0ran/2bought"))
        val rows = book.walletRows()
        val picker = rows.single { it.contains("wallet=PICKER") }; val spray = rows.single { it.contains("wallet=SPRAY") }
        assertTrue(picker, picker.contains("runners=2(botObserved=0)") && picker.contains("thenBought=1 ran=1"))
        assertTrue(spray, spray.contains("runners=1(botObserved=0)") && spray.contains("thenBought=3 ran=0") && spray.contains("DUDCcc:peak+10%/net-33%"))
        assertTrue("the picker ranks above the wallet that buys everything", rows.indexOf(picker) < rows.indexOf(spray))
        assertTrue(book.runnerRows()[0].startsWith("EARLY_BUYERS_RUNNER_9573 mint=RUNNERFfffff") && book.runnerRows()[0].contains("PICKER@30s 0.50sol +500% had1"))
        assertTrue(book.runnerRows()[0].contains("NEWBIE00@30s") && rows.any { it.contains("wallet=NEWBIE00 ") })
        assertFalse("a wallet prints as its first 8 characters only", (rows + flags + book.runnerRows()).any { it.contains("FULLADDRESS") })
    }

    @Test fun onlyRunnersTheBotObservedCountTowardTheCopyList() {
        val book = EarlyBuyerBook9573()
        book.onLaunch("RUNNERAaaaaa", 0L, listOf(buy("TAPEONLY", 30L, 1_000L)))
        book.onLaunch("RUNNERBbbbbb", 5_000L, listOf(buy("TAPEONLY", 5_100L, 6_000L)))
        assertEquals(1, book.repeatWallets())
        assertTrue("two runners found by the pass alone do not promote (shadow until the owner says yes)", book.observedRepeat(2).isEmpty())
        book.onObservedRunner("RUNNERAaaaaa", listOf("TAPEONLY", "BOTH"), 7_000L)
        book.onObservedRunner("RUNNERCccccc", listOf("BOTH"), 8_000L)
        assertEquals(listOf("BOTH" to 2), book.observedRepeat(2))
        assertTrue(book.walletRows().single { it.contains("wallet=TAPEONLY") }.contains("runners=2(botObserved=1)"))
    }

    @Test fun theBookSurvivesARestartAndStaysBounded() {
        val book = EarlyBuyerBook9573(maxWallets = 10)
        book.onLaunch("RUNNERAaaaaa", 0L, listOf(buy("KEEP", 30L, 1_000L)))
        book.onLaunch("RUNNERBbbbbb", 5_000L, listOf(buy("KEEP", 5_100L, 6_000L)) + (1..30).map { buy("ONCE$it", 5_200L + it, 6_000L) })
        assertTrue("over the cap the one-hit wallets go first", book.wallets() <= 10 && book.walletRows().any { it.contains("wallet=KEEP") })
        val sb = StringBuilder(); book.write(sb)
        val back = EarlyBuyerBook9573(maxWallets = 10); back.read(sb.lineSequence())
        assertEquals(book.walletRows(), back.walletRows()); assertEquals(book.flagRows(), back.flagRows()); assertEquals(book.runnerRows(), back.runnerRows())
        assertEquals(book.launches, back.launches); assertEquals(book.flaggedCoins, back.flaggedCoins)
        back.read(sequenceOf("W", "garbage line", "H x notanumber 1 1"))
        assertEquals("an unreadable line loses a fact, never the run", 0, back.wallets())
    }

    @Test fun theChainReadKnowsWhenItNeverReachedTheCoinsStart() {
        assertFalse("a full page of raw rows: older transactions exist that were not read", SmartMoneyDiscovery7277.reachedStart9573(1000, 1000))
        assertTrue(SmartMoneyDiscovery7277.reachedStart9573(37, 1000))
        assertFalse("no rows is a read that did not answer, not the coin's start", SmartMoneyDiscovery7277.reachedStart9573(0, 1000))
        // newest first: the creating transaction at second 100, two snipes inside 3 s, then the buys
        val ok = listOf("B3" to 109_000L, "B2" to 105_000L, "B1" to 103_000L, "SNIPE2" to 102_999L, "SNIPE1" to 100_000L, "CREATE" to 100_000L)
        assertEquals("the creating transaction, then the first buys after the snipe seconds, oldest first",
            listOf("CREATE", "B1", "B2"), SmartMoneyDiscovery7277.earlySigs9573(ok, 3))
        assertTrue(SmartMoneyDiscovery7277.earlySigs9573(emptyList(), 40).isEmpty())
        val early = SmartMoneyDiscovery7277.earlyOf9573(listOf(
            Triple("CREATOR", 100L, true), Triple("SNIPER", 101L, true), Triple("EARLY1", 104L, true), Triple("SELLER", 105L, false), Triple("EARLY1", 106L, true)))
        assertEquals("the creator and the first three seconds are not early buyers", listOf("EARLY1"), early)
        val miner = src("engine/SmartMoneyDiscovery7277.kt")
        assertFalse("the bare hit map is gone", miner.contains("walletHits.getOrPut"))
        assertFalse("the saved list is no longer an arbitrary 500", miner.contains("minedRunners.take(500)"))
        assertTrue(miner.contains("if (!reached) return Earliest9573(emptyList(), tooDeep = true, parsed = false)"))
        assertFalse("the pager that drops failed rows ended the read on the first page", miner.contains("HeliusCadence8361.signatures8361(http, mint, 1000"))
        assertTrue(miner.contains("HeliusCadence8361.signaturesTimed8541(http, mint, 1000, before, keylessOnly = false, caller = HeliusCadence8361.CALLER_ALPHA_8361)"))
        assertTrue("a read that did not answer is not a mined runner", miner.indexOf("if (found.failed) {") in 0 until miner.indexOf("if (minedRunners.add(mint)) minedOrder9573.add(mint)"))
        assertTrue("the phone's own record is asked first", miner.indexOf("EarlyBuyers9573.observedFromTape9573(mint, EARLY_BUYERS_PER_RUNNER)") in 0 until miner.indexOf("SIGNATURE_PAGES_MAX + 100.0)"))
        assertTrue(miner.contains("EarlyBuyers9573.observedRepeat9573(PROMOTE_AT_RUNNER_HITS)"))
    }

    @Test fun thePassStandsDownForMemoryAndTheWiringIsShadow() {
        assertTrue(EarlyBuyers9573.passDue9573(10L, 10L, "NORMAL"))
        assertFalse(EarlyBuyers9573.passDue9573(9L, 10L, "NORMAL"))
        assertFalse(EarlyBuyers9573.passDue9573(10L, 10L, "HARD")); assertFalse(EarlyBuyers9573.passDue9573(10L, 10L, "critical"))
        EarlyBuyers9573.resetForTest9573()
        EarlyBuyers9573.setFlagWalletsForTest9573(setOf("FLAGWALLET"))
        val t = 1_800_000_000_000L
        EarlyBuyers9573.onPrint9573("Mint9573aaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump", "NOBODY", t, true, 5.0, t + 1_000L)
        EarlyBuyers9573.onPrint9573("Mint9573aaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump", "FLAGWALLET", t, false, 5.0, t + 1_000L)
        EarlyBuyers9573.onPrint9573("Mint9573aaaaaaaaaaaaaaaaaaaaaaaaaaaaaapump", "FLAGWALLET", t, true, 0.01, t + 1_000L)
        assertEquals("another wallet, a sell and a dust buy are not flags", 0L, EarlyBuyers9573.heardLiveForTest9573())
        val line = EarlyBuyers9573.statusLine9573(t)
        assertTrue(line, line.contains("SHADOW") && line.contains("nothing here admits, sizes or promotes (R148)"))
        val reader = src("engine/truth/EarlyBuyers9573.kt")
        for (banned in listOf("addWallet(", "CopyTradeEngine", "FinalDecisionGate", "SmartSizer"))
            assertFalse("the book reaches no decision: $banned", reader.contains(banned))
        assertTrue(src("engine/truth/SmartMoney8756.kt").contains("try { EarlyBuyers9573.onPrint9573(mint, wallet, eventMs, isBuy, sol, recvMs) } catch (_: Throwable) {}"))
        val report = src("engine/PipelineHealthCollector.kt")
        assertTrue(report.contains("Early buyers (§9573): ") && report.contains("EarlyBuyers9573.rows9573()"))
        assertTrue(src("engine/truth/LaunchHour8628.kt").contains("internal fun forEachLaunchAfter9573("))
        assertTrue(src("engine/truth/LaunchReplay8744.kt").contains("val cost = costPct9573(solUsd)"))
    }
}
