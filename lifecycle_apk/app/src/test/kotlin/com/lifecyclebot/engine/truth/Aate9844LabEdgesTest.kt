package com.lifecyclebot.engine.truth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * V5.0.9844 (R305, R306, R307) — the lab's three finds, built in Rust (native/aate_core/src/fuel.rs, copies.rs), replayed coin by
 * coin on his 27-29 Dec reports. Every fixture is one coin's own chart path or launch rows as the report printed them.
 */
class Aate9844LabEdgesTest {
    @Before fun native() { assertTrue("the Rust core is the only implementation", NativeCore9765.loaded()); CopyLaunch9844.resetForTest9844() }

    /** A report path ("5s:x1.05:1b ..." reduced to end second, close, buys). */
    private fun path(vararg b: Triple<Int, Double, Int>) = b.map { FuelFade9844.Bucket9844(it.first, it.second, it.third) }
    private fun t(s: Int, x: Double, b: Int) = Triple(s, x, b)

    private val castro = path(t(5, 1.05, 1), t(15, 1.91, 29), t(30, 1.61, 33), t(60, 2.26, 73), t(120, 3.81, 100), t(300, 4.91, 317), t(600, 28.4, 144), t(1200, 11.7, 1))
    private val bonnie = path(t(5, 1.02, 16), t(15, 1.02, 0), t(30, 1.02, 0), t(60, 1.02, 0), t(120, 1.02, 0), t(300, 1.02, 0), t(600, 1.02, 0),
        t(1200, 1.31, 218), t(1800, 1.33, 97), t(3600, 0.81, 296), t(7200, 2.48, 1277), t(14400, 4.78, 299), t(28800, 4.53, 4), t(43200, 2.39, 198), t(86400, 1.44, 988))
    private val ecash = path(t(5, 0.6, 32), t(15, 0.8, 49), t(30, 0.8, 43), t(60, 0.73, 19), t(120, 0.66, 56), t(300, 1.04, 307), t(600, 1.14, 130), t(1200, 1.75, 355), t(1800, 0.38, 1))
    private val sixSd = path(t(5, 1.47, 24), t(15, 2.15, 24), t(30, 2.58, 30), t(60, 3.47, 42), t(120, 3.03, 30), t(300, 2.28, 70), t(600, 2.36, 40), t(1200, 1.67, 18),
        t(1800, 3.26, 56), t(3600, 3.58, 67), t(7200, 2.34, 14), t(14400, 4.78, 98), t(28800, 15.3, 141), t(43200, 18.7, 27))
    private val perc = path(t(5, 1.0, 1), t(15, 1.0, 0), t(30, 0.88, 3), t(60, 0.88, 4), t(120, 0.94, 4), t(300, 1.05, 26), t(600, 1.01, 24), t(1200, 0.78, 129),
        t(1800, 0.78, 0), t(3600, 0.78, 0), t(7200, 1.86, 25), t(14400, 2.94, 11), t(28800, 2.26, 21), t(43200, 2.26, 0), t(86400, 1.84, 156))
    private val w8LfGm2V7 = path(t(5, 1.02, 2), t(15, 1.02, 0), t(30, 1.02, 1), t(60, 0.99, 29), t(120, 1.05, 59), t(300, 1.42, 183), t(600, 1.5, 307), t(1200, 1.75, 0),
        t(1800, 3.13, 1), t(3600, 3.59, 18), t(7200, 5.28, 94), t(14400, 7.35, 2), t(28800, 3.86, 1), t(43200, 6.24, 83))
    private val w613w3AVZ = path(t(5, 0.97, 3), t(15, 0.97, 0), t(30, 0.97, 0), t(60, 0.97, 0), t(120, 0.97, 0), t(300, 0.97, 0), t(600, 0.97, 0), t(1200, 1.23, 5),
        t(1800, 1.23, 0), t(3600, 1.08, 1), t(7200, 1.08, 0), t(14400, 1.08, 0), t(28800, 0.99, 5))
    private val wCM8HcX49 = path(t(5, 1.0, 0), t(15, 1.0, 0), t(30, 1.0, 0), t(60, 1.0, 0), t(120, 0.97, 0), t(300, 0.97, 0), t(600, 1.01, 1), t(1200, 1.02, 2),
        t(1800, 1.19, 2), t(3600, 0.79, 1), t(7200, 0.79, 0), t(14400, 0.79, 0), t(28800, 0.38, 0))

    @Test fun theFadeSellsWhereTheLabGradedItCoinByCoin() {
        // AATE's own buys (report second, close at the buy) and where the fade sells, as a multiple of the first print
        assertEquals(FuelFade9844.Bucket9844(600, 28.4, 144), FuelFade9844.fade9844(castro, 135, 5.68))   // CASTRO paper sold 1.04x; fade 5.00x
        assertEquals(FuelFade9844.Bucket9844(600, 28.4, 144), FuelFade9844.fade9844(castro, 200, 5.78))   // CASTRO paper sold 1.05x; fade 4.91x
        assertEquals(FuelFade9844.Bucket9844(14400, 4.78, 299), FuelFade9844.fade9844(bonnie, 5849, 1.94))   // BONNIE live sold 1.25x; fade 2.46x
        assertEquals(FuelFade9844.Bucket9844(43200, 18.7, 27), FuelFade9844.fade9844(sixSd, 17520, 8.9))   // 6SdCKc4H live sold 0.94x; fade 2.10x
        assertEquals(FuelFade9844.Bucket9844(14400, 2.94, 11), FuelFade9844.fade9844(perc, 4028, 1.86))   // PERC live sold 1.00x; fade 1.58x
        // the one trade it does worse on: eCash BWJM5M paper sold 1.72x, the fade sells at 1.34x
        assertEquals(FuelFade9844.Bucket9844(600, 1.14, 130), FuelFade9844.fade9844(ecash, 563, 0.85))
        assertNull("eCash's later buys: no fade", FuelFade9844.fade9844(ecash, 740, 1.92))
    }

    @Test fun theProtectedWinnersAreNeverSoldBeforeTheirOwnSells() {
        assertNull("8LfGm2V7 (live +45.6 %)", FuelFade9844.fade9844(w8LfGm2V7, 5, 1.02))
        assertNull("613w3AVZ", FuelFade9844.fade9844(w613w3AVZ, 307, 0.97))
        assertNull("CM8HcX49", FuelFade9844.fade9844(wCM8HcX49, 1367, 1.02))
        // CBXQ4kVP (BONNIE) sold itself at +6158 s; the fade's first bucket is the 4 h close
        assertTrue(FuelFade9844.fade9844(bonnie, 5849, 1.94)!!.endSec > 6158)
    }

    @Test fun aNewHighWithBuyersStillComingDoesNotSell() {
        // the rate must fall under half; 1.3x of the entry close is the arm
        assertNull(FuelFade9844.fade9844(path(t(60, 1.0, 60), t(120, 1.5, 61), t(300, 2.0, 200)), 30, 1.0))
        assertNull("under 1.3x of the entry", FuelFade9844.fade9844(path(t(60, 1.0, 60), t(120, 1.25, 5)), 30, 1.0))
        assertNull("fewer than 3 buys", FuelFade9844.fade9844(path(t(60, 1.0, 60), t(120, 1.5, 2)), 30, 1.0))
        assertNull("not a new high", FuelFade9844.fade9844(path(t(60, 1.0, 60), t(120, 2.0, 60), t(300, 1.9, 4)), 30, 1.0))
        assertNotNull(FuelFade9844.fade9844(path(t(60, 1.0, 60), t(120, 1.5, 4)), 30, 1.0))
    }

    @Test fun theBucketsAreTheReportsPathFromTheCoinsOwnPrints() {
        val t0 = 1_798_465_113_000L
        val prints = ArrayList<RunnerChart9521.Print>()
        for (s in 0 until 290) prints += RunnerChart9521.Print(t0 + s * 1000L, 1.0 + s / 100.0, buy = s % 3 != 0, sol = 0.5)
        val c = RunnerChart9521.fold("M", prints, 0L, t0 + 400_000L)!!
        val b = FuelFade9844.buckets9844(c, 400)
        assertEquals(listOf(5, 15, 30, 60, 120, 300), b.map { it.endSec })
        val row = RunnerChart9521.row(c).substringAfter("| path ").split(' ')
        for (i in b.indices) {
            val p = row[i].split(':')
            assertEquals(RunnerChart9521.span(b[i].endSec), p[0])
            assertEquals(p[2].substringBefore('b').toInt(), b[i].buys)
        }
        assertEquals("a bucket still open is not read", listOf(5, 15, 30, 60), FuelFade9844.buckets9844(c, 119).map { it.endSec })
        assertEquals(c.closeAt(120), FuelFade9844.entryX9844(c, 120), 0.0)
    }

    @Test fun theFuelReadSeesBuysFeedingBuys() {
        val now = 1_000_000L + 120_000L
        val burst = LongArray(40) { 1_000_000L + (it / 10) * 1_000L + 60_000L * (it / 20) }
        val even = LongArray(40) { 1_000_000L + it * 3_000L }
        val flags = ByteArray(40) { 1 }
        fun read(at: LongArray): DoubleArray { val o = DoubleArray(4); assertEquals(1, NativeCore9765.fuelRead(at, flags, at.size, now, 120_000L, IntArray(120), o)); return o }
        assertTrue("clustered buys read a high branching ratio", read(burst)[0] > 0.5)
        assertEquals("evenly spaced buys read none", 0.0, read(even)[0], 0.0)
        assertEquals(40.0, read(even)[3], 0.0)
    }

    private fun launch(mint: String, sym: String, born: Long, cap: Double, buyers: Int?) {
        CopyLaunch9844.onCreate9844(mint, sym, born)
        CopyLaunch9844.noteBorn9844(mint, born)
        if (cap > 0) CopyLaunch9844.noteCap9844(mint, cap)
        if (buyers != null) CopyLaunch9844.noteBuyers9844(mint, buyers)
    }
    private val day28 = 1_798_416_000_000L   // 28 Dec 2026 00:00 UTC
    private fun at(h: Int, m: Int, s: Int) = day28 + ((h * 60 + m) * 60 + s) * 1000L

    @Test fun theCastroWarKeepsItsLeaderAndRefusesTheCopiesAfterIt() {
        launch("9VA9RHfv", "CASTRO", at(13, 37, 53), 30.0, 2)
        launch("6FHoeW7c", "CASTRO", at(13, 38, 33), 57.0, 25)
        launch("DNzaKWuL", "CASTRO", at(13, 39, 55), 47.0, 16)
        launch("491RnNr1", "CASTRO", at(13, 41, 13), 28.0, 1)
        assertEquals("the first copy is no wave yet", CopyLaunch9844.NONE, CopyLaunch9844.verdict9844("9VA9RHfv"))
        assertEquals("CASTRO 6FHoeW (x8.6)", CopyLaunch9844.LEADER, CopyLaunch9844.verdict9844("6FHoeW7c"))
        assertEquals(CopyLaunch9844.FOLLOWER, CopyLaunch9844.verdict9844("DNzaKWuL"))
        assertEquals(CopyLaunch9844.FOLLOWER, CopyLaunch9844.verdict9844("491RnNr1"))
    }

    @Test fun theNoraAndRadiumLeadersStayBuyable() {
        launch("2eTM2Z5K", "NORA", at(12, 42, 45), 30.0, 0)
        launch("HBmEsQFg", "NORA", at(12, 44, 8), 59.0, 33)
        launch("3gH1Frmq", "RADIUM", at(13, 3, 53), 36.0, 1)
        launch("Bwt9tT8E", "RADIUM", at(13, 4, 20), 52.0, 18)
        assertEquals("NORA 2eTM2Z (x4.1), the first NORA", CopyLaunch9844.NONE, CopyLaunch9844.verdict9844("2eTM2Z5K"))
        assertEquals("NORA HBmEsQ (x17.8)", CopyLaunch9844.LEADER, CopyLaunch9844.verdict9844("HBmEsQFg"))
        assertEquals("RADIUM Bwt9tT (x6.2)", CopyLaunch9844.LEADER, CopyLaunch9844.verdict9844("Bwt9tT8E"))
    }

    @Test fun aCopyInTheWavesFirstMinutesWaitsForItsOwnBuyers() {
        launch("47bdPq55", "NORA", at(13, 31, 35), 312.0, 23)
        launch("GKaiFvu2", "NORA", at(13, 36, 52), 312.0, null)
        assertEquals("GKaiFvu2 before its 15 s cut", CopyLaunch9844.WAIT_BUYERS, CopyLaunch9844.verdict9844("GKaiFvu2"))
        CopyLaunch9844.noteBuyers9844("GKaiFvu2", 28)
        assertEquals("then leads (paper +47.0 %)", CopyLaunch9844.LEADER, CopyLaunch9844.verdict9844("GKaiFvu2"))
    }

    @Test fun theTemplateFarmIsRefusedFromItsThirdCopy() {
        launch("9rR3578P", "2027", at(1, 9, 11), 83.0, null)
        launch("HSt7vpbr", "2027", at(1, 9, 58), 83.0, 20)
        launch("KF2oEgdy", "2027", at(1, 12, 19), 83.0, 34)
        assertEquals("KF2oEgdy: the third 2027 at 83 SOL", CopyLaunch9844.FARM, CopyLaunch9844.verdict9844("KF2oEgdy"))
        launch("FqLCjbgB", "2027", at(1, 14, 27), -1.0, 1)
        assertEquals("a fourth waits for its own opening cap", CopyLaunch9844.WAIT_CAP, CopyLaunch9844.verdict9844("FqLCjbgB"))
        CopyLaunch9844.noteCap9844("FqLCjbgB", 83.2)
        assertEquals(CopyLaunch9844.FARM, CopyLaunch9844.verdict9844("FqLCjbgB"))
    }

    @Test fun theRunnerTheCopyWarCostsIsNamed() {
        // Hedwig 4tEE3K ran x5.6; it was born 17.5 min into a Hedwig wave whose early leader had more buyers. Refused: the rule's known cost.
        launch("bMk8KHjv", "Hedwig", day28 - 86_400_000L + ((9 * 60 + 35) * 60 + 47) * 1000L, 79.0, 19)
        launch("4tEE3Kig", "Hedwig", day28 - 86_400_000L + ((9 * 60 + 53) * 60 + 18) * 1000L, 47.0, 14)
        assertEquals(CopyLaunch9844.FOLLOWER, CopyLaunch9844.verdict9844("4tEE3Kig"))
    }

    @Test fun aLaunchNotHeardFromBirthIsNeverRefused() {
        // 8LfGm2V7 (2027, a protected winner) was first heard an hour after its birth: no row, no verdict
        assertEquals(0L, CopyLaunch9844.bornOf9844("8LfGm2V7n27JRxdNuJsWoWJxHCwtDGZUxU3SU1wpump"))
        assertEquals(CopyLaunch9844.NONE, CopyLaunch9844.verdict9844("8LfGm2V7n27JRxdNuJsWoWJxHCwtDGZUxU3SU1wpump"))
        assertEquals("a nameless launch has no key", 0L, CopyLaunch9844.key9844("-"))
    }
}
