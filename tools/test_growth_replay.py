#!/usr/bin/env python3
"""Tests for tools/growth_replay.py (R150). Synthetic 1-minute paths with known answers; no network."""
import math
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import growth_replay as gr  # noqa: E402

T0 = 1_797_240_000  # seconds
APK = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "lifecycle_apk")


def path(closes, dex="pump-fun", start=T0):
    """Bars whose open is the previous close and whose high/low are the two ends."""
    bars, prev = [], closes[0]
    for i, c in enumerate(closes):
        bars.append([start + 60 * i, prev, max(prev, c), min(prev, c), c, 1000.0, dex])
        prev = c
    return bars


class DoctrineFromSource(unittest.TestCase):
    def test_reads_this_builds_constants(self):
        d, prov = gr.read_doctrine(APK)
        self.assertEqual(prov["ladder"], gr.LADDER_SOURCE[0], "ladder must come from RunnerGrab7967.kt")
        self.assertEqual(d["ladder"][0], (100.0, 0.25))
        self.assertEqual(prov["stop_pct"], gr.DOCTRINE_SOURCES["stop_pct"][0])
        self.assertGreater(d["stop_pct"], 0)

    def test_hash_changes_with_exit(self):
        d, _ = gr.read_doctrine(APK)
        e = dict(d, stop_pct=d["stop_pct"] + 1)
        self.assertNotEqual(gr.doctrine_hash(d), gr.doctrine_hash(e))


class Exits(unittest.TestCase):
    def setUp(self):
        self.d, _ = gr.read_doctrine(None)  # fallbacks: stop 15, ladder 100/400/..., keep .55, arm 25

    def test_doctrine_stop_takes_minus_stop(self):
        bars = path([1.0, 0.95, 0.80, 0.70])
        g, _, tags = gr.simulate_exit(bars, 0, 1.0, self.d, "MOONSHOT")
        self.assertAlmostEqual(g, 0.85, places=6)
        self.assertEqual(tags[-1], "STOP")

    def test_ladder_banks_rungs_then_trail(self):
        bars = path([1.0, 1.5, 2.2, 5.5, 3.0])
        g, _, tags = gr.simulate_exit(bars, 0, 1.0, self.d, "MOONSHOT")
        self.assertIn("RUNG+100", tags)
        self.assertIn("RUNG+400", tags)
        self.assertEqual(tags[-1], "TRAIL")
        # 25 % at 2.0x, 18 % of the rest at 5.0x, each less 5 % slip; rest at the line 5.5*0.55
        held = 1.0
        bank = 0.25 * 2.0 * 0.95
        held -= 0.25
        bank += held * 0.18 * 5.0 * 0.95
        held -= held * 0.18
        bank += held * 5.5 * 0.55
        self.assertAlmostEqual(g, bank, places=6)

    def test_non_doctrine_lane_r_units(self):
        # R 12: +24 % takes half, then a fall to 0 gain floors at max(0, pk - max(R, .3 pk))
        bars = path([1.0, 1.24, 1.30, 1.0])
        g, _, tags = gr.simulate_exit(bars, 0, 1.0, self.d, "QUALITY")
        self.assertIn("TAKE2R", tags)
        self.assertAlmostEqual(g, 0.5 * 1.24 + 0.5 * 1.18, places=6)

    def test_worst_case_takes_the_stop_inside_a_wide_bar(self):
        bars = [[T0, 1.0, 1.0, 1.0, 1.0, 1, "x"], [T0 + 60, 1.0, 2.5, 0.7, 1.0, 1, "x"]]
        worst, _, _ = gr.simulate_exit(bars, 0, 1.0, self.d, "MOONSHOT", worst_case=True)
        best, _, _ = gr.simulate_exit(bars, 0, 1.0, self.d, "MOONSHOT", worst_case=False)
        self.assertAlmostEqual(worst, 0.85, places=6)
        self.assertGreater(best, worst)


class Costs(unittest.TestCase):
    def test_flat_path_costs_fixed_fees_and_venue(self):
        d, _ = gr.read_doctrine(None)
        bars = path([1.0] * 40)
        r = gr.replay_trade(bars, (T0 + 5) * 1000 - gr.DEFAULT_LATENCY_MS, d, "MOONSHOT", liq_usd=None)
        stake = gr.START_USD * gr.STAKE_FRACTION
        fixed = gr.FIXED_ROUND_TRIP_SOL * gr.SOL_USD / stake
        want = (1 - 0.0125) / ((1 + 0.0125) * (1 + gr.APP_FEE)) - 1 - fixed
        self.assertAlmostEqual(r["net_pct"] / 100, want, places=6)
        self.assertLess(r["net_pct"], -3.0)

    def test_impact_grows_with_stake_over_liquidity(self):
        self.assertLess(gr.impact(3, 100_000), gr.impact(3, 5_000))
        self.assertEqual(gr.impact(3, None), 0.0)

    def test_not_buyable_when_no_print_near_landing(self):
        d, _ = gr.read_doctrine(None)
        bars = path([1, 1, 1], start=T0 + 3600)
        r = gr.replay_trade(bars, T0 * 1000, d, "MOONSHOT")
        self.assertFalse(r["buyable"])


class Growth(unittest.TestCase):
    def test_r135_average_lies(self):
        # One +300 % and four -60 % closes average +12 % and still shrink the balance at f = 0.5
        s = gr.growth_stats([300, -60, -60, -60, -60], f=0.5)
        self.assertAlmostEqual(s["mean_pct"], 12.0)
        self.assertLess(s["log_growth_per_trade"], 0)
        self.assertNotIn("trades_per_doubling", s)

    def test_trades_per_doubling(self):
        s = gr.growth_stats([100.0] * 4, f=1.0)
        self.assertAlmostEqual(s["trades_per_doubling"], 1.0)
        self.assertAlmostEqual(s["balance_after_usd"], 25 * 16)

    def test_chronological_compounding(self):
        t = [{"entry_ts": 0, "exit_ts": 10, "net_pct": 100.0}, {"entry_ts": 20, "exit_ts": 30, "net_pct": -50.0}]
        self.assertAlmostEqual(gr.compound_chronological(t, f=1.0, start=25), 25.0)
        self.assertAlmostEqual(gr.compound_chronological(t, f=0.5, start=25), 25 * 1.5 * 0.75)


class Reports(unittest.TestCase):
    def test_kv_keeps_brackets(self):
        kv = gr._kv("seen=3minAgo natives=[A:Y:1:x; B:N:2:y] liq=$12 entryMs=1797249259997")
        self.assertEqual(kv["natives"], "A:Y:1:x; B:N:2:y")
        self.assertEqual(kv["liq"], "$12")
        self.assertEqual(gr._ms(kv["entryMs"]), 1797249259997)

    def test_runner_row(self):
        line = ("  6LfDExcrN6Z64AXnwYzgmC3HLofpXxx7iavaUT6bpump 6LfDEx +5644% lane=SHITCOIN stage=GATE_REFUSED "
                "gate=NATIVE_THRESHOLD_FAIL_SCORE downstream=- | seen=10minAgo firstDecisionMs9479=1797219885514")
        m = gr.RUNNER_ROW.match(line)
        self.assertIsNotNone(m)
        self.assertEqual(m.group(3), "+5644")


if __name__ == "__main__":
    unittest.main(verbosity=1)
