package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.TradePlan7739
import com.lifecyclebot.engine.truth.TradePlan7739.Bar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** V5.0.9730 (R035) — an older coin is not bought on top of its own spike, at either door, until its chart settles. */
class Aate9730TopBuyTest {
    private val tier = TradePlan7739.tierFor(3_500.0)
    private val t0 = 1_798_197_000_000L
    private fun bars(vararg closes: Double) = closes.mapIndexed { i, c ->
        val o = if (i == 0) c else closes[i - 1]
        Bar(t0 + i * 60_000L, o, maxOf(o, c), minOf(o, c), c)
    }
    private fun stage(b: List<Bar>, past: Boolean?, now: Long = b.last().startMs + 30_000L): String? =
        TradePlan7739.currentStageWait8849(TradePlan7739.analyze(b, tier, false, 5, 1), b, tier, 5, now, past)

    private val steep = bars(1.0, 1.05, 1.2, 1.5, 1.8, 2.1, 2.46)

    @Test fun `a steep run in an older coin waits whatever word the setup reader stopped at`() {
        assertEquals("BASE_TOO_WIDE", TradePlan7739.analyze(steep, tier, false, 5, 1).why)
        assertEquals("UNRETRACED_IMPULSE", stage(steep, true))
        val thin = bars(1.0, 1.48)
        assertEquals("TOO_FEW_BARS", TradePlan7739.analyze(thin, tier, false, 5, 1).why)
        assertEquals("two traded minutes are enough", "UNRETRACED_IMPULSE", stage(thin, true))
        assertEquals("a quiet minute does not make it lower", "UNRETRACED_IMPULSE", stage(thin, true, thin.last().startMs + 200_000L))
    }

    @Test fun `a launch under ten minutes keeps its path and an unread age is asked`() {
        assertNull(stage(steep, false))
        assertNull(stage(bars(1.0, 1.48), false))
        assertEquals("UNRETRACED_IMPULSE_AGE_UNREAD", stage(steep, null))
        assertNull("no spike, nothing to ask", stage(bars(1.0, 1.02, 1.01, 1.03, 1.02, 1.04), null))
    }

    @Test fun `after a top a fresh approval at the same price is still the same top`() {
        val now = steep.last().startMs + 30_000L
        fun ask(mint: String, b: List<Bar>, past: Boolean?, at: Long): String? {
            val read = TradePlan7739.analyze(b, tier, false, 5, 1)
            return TradePlan7739.topStands9730(mint, TradePlan7739.currentStageWait8849(read, b, tier, 5, at, past), read, b, tier, past, at)
        }
        assertEquals("UNRETRACED_IMPULSE", ask("TopMintA", steep, true, now))
        val oneRed = steep + listOf(Bar(t0 + 7 * 60_000L, 2.45, 2.45, 2.40, 2.42), Bar(t0 + 8 * 60_000L, 2.42, 2.43, 2.38, 2.41))
        assertEquals("the chart shows the top itself, asked before or not", "TOP_NOT_SETTLED_UNRETRACED_IMPULSE", ask("TopMintE", oneRed, true, now))
        // three minutes under the high: neither a base (one of its last four minutes still holds the high) nor a pullback
        val shallow = oneRed + Bar(t0 + 9 * 60_000L, 2.41, 2.42, 2.39, 2.40)
        assertNull("the chart alone would pass it", stage(shallow, true))
        assertEquals("TOP_NOT_SETTLED_UNRETRACED_IMPULSE", ask("TopMintA", shallow, true, now + 120_000L))
        assertNull("a coin never refused there is not held", ask("TopMintB", shallow, true, now + 120_000L))
        val reclaim = steep + bars(2.0, 1.85, 2.0, 2.1).mapIndexed { i, b -> b.copy(startMs = t0 + (7 + i) * 60_000L) }
        assertTrue(TradePlan7739.settled9730(reclaim, tier))
        assertNull("pulled back and reclaimed", ask("TopMintA", reclaim, true, now + 240_000L))
        assertNull("and the hold is gone", ask("TopMintA", shallow, true, now + 241_000L))
        assertEquals("UNRETRACED_IMPULSE", ask("TopMintC", steep, true, now))
        assertNull("the spike has left the window", ask("TopMintC", shallow, true, now + 31 * 60_000L))
        assertEquals("a launch's wait does not hold it", null, ask("TopMintD", shallow, false, now))
    }

    @Test fun `a new base under the high settles it and a coin still climbing does not`() {
        val base = steep + (0..4).map { Bar(t0 + (7 + it) * 60_000L, 2.2, 2.28, 2.12, 2.2) }
        assertTrue(TradePlan7739.settled9730(base, tier))
        assertFalse(TradePlan7739.settled9730(steep, tier))
        assertFalse(TradePlan7739.settled9730(bars(1.0, 1.48), tier))
    }

    @Test fun `the send door holds a top with no new price and nothing else`() {
        for (w in listOf("UNRETRACED_IMPULSE", "EXTENDED_PAST_BASE", "CHASING_THE_HIGH", "UNRETRACED_IMPULSE_AGE_UNREAD", "TOP_NOT_SETTLED_EXTENDED_PAST_BASE"))
            assertTrue(w, TradePlan7739.standsUnmoved9730(w))
        for (w in listOf("STILL_FALLING", "NOT_TURNING_UP", "NO_RECLAIM", "PULLBACK_TOO_DEEP", "SELL_DOMINANT_TAPE"))
            assertFalse(w, TradePlan7739.standsUnmoved9730(w))
        val src = listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/com/lifecyclebot/engine/truth/TradePlan7739.kt") }.first { it.isFile }.readText()
        val door = src.substring(src.indexOf("fun preBroadcastStageRefusal8850(")).let { it.substring(0, it.indexOf("\n    }\n")) }
        assertTrue(door.contains("if (!moved && !standsUnmoved9730(danger)) return null"))
        assertFalse(door.contains("nowMs)) return null\n        val bars"))
        assertEquals("both doors ask the same question", 2, Regex("""topStands9730\(ts\.mint, """).findAll(src).count())
    }

    // ── the coins themselves: public one-minute candles up to the decision, prices as a multiple of the decision price ──
    private class Chart(val mint: String, val ageMin: Double, val capUsd: Double, val askedAtSec: Int, text: String) {
        val bars = text.split(' ').map { row ->
            val v = row.substringAfter(':').split(',').map(String::toDouble)
            Bar(T0 + row.substringBefore(':').toLong() * 60_000L, v[0], v[1], v[2], v[3])
        }
        val tier = TradePlan7739.tierFor(capUsd)
        val now = T0 + askedAtSec * 1_000L
        val read = TradePlan7739.analyze(bars, tier, false, 5, 1)
        fun before() = TradePlan7739.currentStageWait8849(read, bars, tier, 5, now, false)
        fun answer(at: Long = now): String? { val past = ageMin > 10.0
            return TradePlan7739.topStands9730(mint, TradePlan7739.currentStageWait8849(read, bars, tier, 5, at, past), read, bars, tier, past, at) }
    }
    /** Bought on 24 and 25 December and lost, each on its own chart (Bw4GRK: the 13 minutes since the phone first heard it). */
    private val lost = listOf(
        Chart("GEsWXD", 46.1, 8527.0, 1743, "0:0.4661,0.4804,0.4659,0.4804 1:0.4804,0.4805,0.4581,0.4581 2:0.4581,0.4581,0.458,0.458 4:0.458,0.458,0.4579,0.4579 6:0.4579,0.4967,0.4579,0.4929 7:0.4929,0.5197,0.4929,0.5109 8:0.5109,0.6151,0.5049,0.6151 9:0.6151,0.6211,0.6063,0.6063 10:0.6063,0.61,0.5901,0.6013 11:0.6013,0.6013,0.5706,0.5706 12:0.5706,0.6023,0.5589,0.5785 13:0.5785,0.5861,0.5279,0.5635 14:0.5635,0.5635,0.554,0.554 15:0.554,0.554,0.4769,0.5034 16:0.5034,0.6428,0.5034,0.6428 17:0.6428,0.7223,0.6428,0.706 18:0.706,0.7568,0.7056,0.754 19:0.754,0.7846,0.7493,0.7846 20:0.7846,0.7996,0.7825,0.7882 21:0.7882,0.7995,0.7882,0.7961 22:0.7961,0.7997,0.7942,0.7997 23:0.7997,0.8267,0.7997,0.8267 24:0.8267,0.9038,0.8267,0.9038 25:0.9038,0.9178,0.9038,0.9039 26:0.9039,0.9039,0.8355,0.8946 27:0.8946,1.212,0.8946,1.116 28:1.116,1.136,1,1 29:1,1,1,1"),
        Chart("Chtv1P", 71.1, 3850.0, 1745, "0:0.7023,0.8404,0.7023,0.8342 1:0.8342,0.9693,0.8342,0.9434 2:0.9434,0.9434,0.9315,0.9315 3:0.9315,0.9315,0.7172,0.8183 4:0.8183,0.8183,0.8006,0.8006 5:0.8006,0.8006,0.7902,0.7902 6:0.7902,0.8851,0.7902,0.885 7:0.885,0.885,0.816,0.825 9:0.825,0.8284,0.8233,0.8233 10:0.8233,0.8493,0.8135,0.8374 12:0.8374,0.9733,0.8374,0.9348 13:0.9348,0.9348,0.9194,0.9194 18:0.9194,0.9194,0.8973,0.8973 20:0.8973,0.8973,0.8807,0.8807 21:0.8807,0.8807,0.8573,0.8573 28:0.8573,0.9591,0.8573,0.9095 29:0.9095,1,0.9095,1"),
        Chart("4zNvaR", 702.6, 2124000.0, 1776, "0:0.7359,0.7385,0.6742,0.688 1:0.688,0.7666,0.6836,0.743 2:0.743,0.7763,0.6814,0.6893 3:0.6893,0.7007,0.6679,0.6714 4:0.6714,0.6919,0.6213,0.6345 5:0.6345,0.6718,0.6275,0.658 6:0.658,0.6767,0.658,0.6763 7:0.6763,0.6895,0.6457,0.6543 8:0.6543,0.6687,0.6241,0.6329 9:0.6329,0.6436,0.6018,0.6082 10:0.6082,0.6159,0.6014,0.6093 11:0.6093,0.6158,0.5751,0.5889 12:0.5889,0.5992,0.5825,0.5992 13:0.5992,0.603,0.5158,0.5196 14:0.5196,0.5349,0.519,0.5349 15:0.5349,0.5757,0.53,0.5633 16:0.5633,0.5638,0.5492,0.5593 17:0.5593,0.5621,0.5532,0.5618 18:0.5618,0.5693,0.5552,0.5687 19:0.5687,0.6124,0.5618,0.6119 20:0.6119,0.6123,0.5864,0.5934 21:0.5934,0.6006,0.5872,0.6003 22:0.6003,0.6077,0.5943,0.6077 23:0.6077,0.6126,0.6012,0.6125 24:0.6125,0.6192,0.606,0.6192 25:0.6192,0.6277,0.6129,0.6277 26:0.6277,0.7515,0.621,0.7515 27:0.7515,0.8721,0.6088,0.8721 28:0.8721,0.9952,0.8656,0.975 29:0.975,1,0.975,1"),
        Chart("Byds8S", 253.6, 3226.0, 816, "0:0.7323,0.7323,0.7299,0.7299 10:0.7299,0.8634,0.7299,0.8528 11:0.8528,0.8528,0.8456,0.8456 12:0.8456,1.097,0.8249,1 13:1,1,1,1"),
        Chart("Bw4GRK", 23.5, 6476.0, 748, "0:0.5416,0.6213,0.539,0.6034 1:0.6034,0.6034,0.5446,0.5446 2:0.5446,0.5446,0.4078,0.4458 3:0.4458,0.514,0.4458,0.5095 4:0.5095,0.5095,0.5022,0.5056 5:0.5056,0.6506,0.5056,0.6506 6:0.6506,0.7758,0.6506,0.7758 7:0.7758,0.8588,0.7415,0.8588 8:0.8588,0.89,0.801,0.801 9:0.801,0.8735,0.801,0.8397 10:0.8397,0.9061,0.8305,0.8398 11:0.8398,0.8591,0.804,0.8262 12:0.8262,1,0.8262,1"),
        Chart("AHX65M", 224.2, 3457.0, 1571, "0:0.6952,0.6952,0.6772,0.6772 6:0.6772,0.7584,0.6772,0.7584 7:0.7584,0.7592,0.7148,0.7148 8:0.7148,0.7148,0.6745,0.6745 10:0.6745,0.687,0.6745,0.687 15:0.687,0.687,0.6808,0.6808 23:0.6808,0.7678,0.6808,0.7678 24:0.7678,0.8665,0.7678,0.8665 25:0.8665,1.027,0.8665,1.004 26:1.004,1.004,1,1"),
        Chart("8siAMY", 249.1, 3374.0, 1383, "0:0.6944,0.6944,0.6877,0.6877 10:0.6877,0.6877,0.6763,0.6763 14:0.6763,0.704,0.6763,0.6783 16:0.6783,0.7002,0.6783,0.7002 20:0.7002,0.8994,0.7002,0.8391 21:0.8391,0.8813,0.8391,0.8813 22:0.8813,1.059,0.8813,1.004 23:1.004,1.004,1,1"),
        Chart("3g431E", 164.8, 3094.0, 1246, "0:0.7117,0.7144,0.7117,0.7144 9:0.7144,0.7144,0.7042,0.7042 10:0.7042,0.7042,0.6962,0.6962 11:0.6962,0.6962,0.688,0.688 19:0.688,0.9228,0.688,0.9083 20:0.9083,1,0.9083,1"),
    )
    /** 4Ry24R, E6RL8m, CBDKuM (its first buy), HQZKYH and Depxqk must see no new refusal; BwKdUC and rRwu79 are the rule's known misses. */
    private val others = listOf(
        Chart("4Ry24R", 6.6, 59900.0, 397, "0:0.4112,0.4858,0.4069,0.4836 1:0.4836,0.5883,0.4471,0.5659 2:0.5659,0.7033,0.5066,0.6524 3:0.6524,1.063,0.618,0.99 4:0.99,1.364,0.99,1.122 5:1.122,1.199,0.9542,1.118 6:1.118,1.118,1,1"),
        Chart("E6RL8m", 3.7, 2353.0, 222, "0:0.8665,0.8992,0.7784,0.8992 1:0.8992,0.8992,0.8834,0.8834 2:0.8834,1.008,0.8834,0.9697 3:0.9697,1,0.9697,1"),
        Chart("CBDKuM", 7.5, 3525.0, 451, "0:0.5751,0.652,0.5751,0.652 1:0.652,0.8604,0.652,0.82 2:0.82,0.8829,0.7993,0.8305 3:0.8305,0.8594,0.8294,0.8594 5:0.8594,0.8594,0.8144,0.8248 6:0.8248,1.096,0.8248,0.9948 7:0.9948,1,0.9948,1"),
        Chart("HQZKYH", 161.9, 4156.0, 1736, "0:0.9816,0.9871,0.9748,0.9748 1:0.9748,0.9748,0.9468,0.9468 3:0.9468,0.955,0.9241,0.955 4:0.955,0.9628,0.9546,0.9628 5:0.9628,0.9628,0.8921,0.8921 6:0.8921,0.8921,0.8782,0.8782 9:0.8782,0.9159,0.8782,0.9104 11:0.9104,0.9309,0.9104,0.9309 12:0.9309,1.149,0.9309,1.056 13:1.056,1.056,1.041,1.041 14:1.041,1.041,1.029,1.035 15:1.035,1.035,1.027,1.027 16:1.027,1.027,0.9584,0.9918 19:0.9918,0.9918,0.8441,0.8441 20:0.8441,0.8441,0.8387,0.8387 21:0.8387,0.8387,0.7857,0.7857 22:0.7857,0.8672,0.7857,0.8545 23:0.8545,0.8664,0.8538,0.8664 24:0.8664,0.9456,0.8664,0.9456 25:0.9456,1.013,0.9395,1.013 26:1.013,1.013,0.989,0.989 28:0.989,1,0.989,1"),
        Chart("Depxqk", 87.8, 103955.0, 1743, "0:1.498,1.54,1.329,1.347 1:1.347,1.395,1.324,1.343 2:1.343,1.597,1.305,1.597 3:1.597,1.635,1.084,1.189 4:1.189,1.336,1.144,1.308 5:1.308,1.387,1.228,1.228 6:1.228,1.318,1.142,1.163 7:1.163,1.315,1.136,1.239 8:1.239,1.244,1.109,1.216 9:1.216,1.254,1.043,1.085 10:1.085,1.324,1.022,1.287 11:1.287,1.287,1.062,1.078 12:1.078,1.137,0.8903,0.9892 13:0.9892,0.9892,0.8089,0.8756 14:0.8756,1.12,0.8662,0.9886 15:0.9886,1.027,0.9236,0.9927 16:0.9927,1.098,0.9053,1.025 17:1.025,1.127,1.016,1.046 18:1.046,1.219,1.04,1.147 19:1.147,1.206,1.041,1.142 20:1.142,1.15,0.8864,1.063 21:1.063,1.078,0.9436,0.9938 22:0.9938,1.06,0.9398,1 23:1,1.035,0.9473,0.9981 24:0.9981,1.055,0.9545,0.9724 25:0.9724,1.129,0.9693,1.004 26:1.004,1.035,0.963,1.006 27:1.006,1.049,0.8854,0.9132 28:0.9132,1.12,0.8763,0.9912 29:0.9912,1,0.9912,1"),
        Chart("BwKdUC", 30.8, 77325.0, 1785, "0:0.3317,0.5797,0.3317,0.5656 1:0.5656,0.5902,0.5527,0.5659 2:0.5659,0.583,0.5575,0.5752 3:0.5752,0.6449,0.5514,0.6346 4:0.6346,0.6579,0.6223,0.6541 5:0.6541,0.6776,0.6337,0.6571 6:0.6571,0.6739,0.6148,0.6479 7:0.6479,0.6536,0.6263,0.6321 8:0.6321,0.6786,0.6306,0.666 9:0.666,0.7003,0.6544,0.6674 10:0.6674,0.7144,0.6458,0.7134 11:0.7134,0.7227,0.6936,0.7145 12:0.7145,0.8266,0.7028,0.7394 13:0.7394,0.7655,0.7346,0.7581 14:0.7581,0.7973,0.7356,0.7963 15:0.7963,0.8283,0.7843,0.8181 16:0.8181,0.8451,0.8038,0.8377 17:0.8377,0.8839,0.825,0.8819 18:0.8819,0.9161,0.8633,0.9052 19:0.9052,0.9565,0.8946,0.9555 20:0.9555,0.9986,0.9477,0.9866 21:0.9866,1.018,0.9728,1.017 22:1.017,1.044,1,1.039 23:1.039,1.074,1.024,1.074 24:1.074,1.08,0.9334,0.9376 25:0.9376,0.9725,0.9335,0.9652 26:0.9652,0.9798,0.947,0.9682 27:0.9682,0.9837,0.9423,0.9649 28:0.9649,0.991,0.96,0.9882 29:0.9882,1,0.9882,1"),
        Chart("rRwu79", 8136.5, 37874.0, 1711, "0:0.7755,0.7755,0.7629,0.7629 2:0.7629,0.7629,0.6749,0.7264 3:0.7264,0.7264,0.726,0.726 4:0.726,0.726,0.7184,0.7202 10:0.7202,0.7202,0.7061,0.7061 12:0.7061,0.7244,0.7061,0.7244 20:0.7244,0.7244,0.7236,0.7236 21:0.7236,0.7236,0.7077,0.7109 23:0.7109,0.7134,0.7109,0.7134 24:0.7134,0.7134,0.7042,0.7042 26:0.7042,0.9464,0.6757,0.923 27:0.923,1.064,0.9127,1.002 28:1.002,1.002,1,1"),
    )

    @Test fun `each older coin that was bought on its spike and lost is refused at its own buy moment`() {
        for (c in lost) {
            val a = c.answer()
            println("R035 ${c.mint} age=${c.ageMin}m read=${c.read.why} before=${c.before()} now=$a")
            assertTrue("${c.mint} $a", a != null && TradePlan7739.standsUnmoved9730(a))
        }
    }

    @Test fun `AHX65M is still refused 17 s later when no new price has come`() {
        val c = lost.first { it.mint == "AHX65M" }
        val first = c.answer(); val second = c.answer(c.now + 17_000L)
        assertEquals(first, second)
        assertTrue("the send door does not need a new price to see the same top", TradePlan7739.standsUnmoved9730(second!!))
    }

    @Test fun `the coins that must still pass see no refusal they did not see before`() {
        for (c in others.filter { it.mint != "rRwu79" }) assertEquals(c.mint, c.before(), c.answer())
        assertNull("4Ry24R", others.first { it.mint == "4Ry24R" }.answer()); assertNull("E6RL8m", others.first { it.mint == "E6RL8m" }.answer())
    }

    @Test fun `what the rule gets wrong is on record`() {
        // Hammy's first buy closed +7.7 % by hand: an older coin on a spike, refused now like the losers
        assertTrue(TradePlan7739.standsUnmoved9730(others.first { it.mint == "rRwu79" }.answer()!!))
        // BwKdUC (-99.5 %): its high was minutes back on the public chart, so no spike shows there; only the phone's thinner chart had one
        assertNull(others.first { it.mint == "BwKdUC" }.answer())
    }

    private companion object { const val T0 = 1_798_197_000_000L }
}
