import unittest
import pocket_backtest as pb
import rule_backtest as rb

def r(mint, lane, verdict, peak, low, gross, cap=5000, t=1797300000000):
    return {"mint": mint, "t": t, "horizonMs": pb.HOUR_MS, "lane": lane, "setup": "NONE", "verdict9075": verdict,
            "mcap": cap, "liq": 3000, "peakPct": peak, "minPct": low, "gross": gross, "cost": 2.9}

class RuleBacktest(unittest.TestCase):
    def test_a_rule_that_refuses_coins_better_than_its_lane_admits_is_flagged(self):
        rows = []
        for i in range(35):
            rows.append(r("W%d" % i, "CORE", "REFUSE:NATIVE_X", 120, -3, 80))      # refused coins that run
            rows.append(r("L%d" % i, "CORE", "ADMIT:NATIVE_READY", 4, -30, -25))  # admitted coins that lose
        res = rb.analyse(rb.first_rows_from(rows), 30) if hasattr(rb, "first_rows_from") else None
        self.assertIsNotNone(res)
        self.assertTrue(res[0]["flag"])
        self.assertEqual(res[0]["rule"], "NATIVE_X")

    def test_a_rule_that_refuses_losers_is_not_flagged(self):
        rows = []
        for i in range(35):
            rows.append(r("W%d" % i, "CORE", "ADMIT:NATIVE_READY", 120, -3, 80))
            rows.append(r("L%d" % i, "CORE", "REFUSE:NATIVE_Y", 4, -30, -25))
        res = rb.analyse(rb.first_rows_from(rows), 30)
        self.assertFalse(res[0]["flag"])

    def test_stale_reference_coins_are_not_counted(self):
        rows = [r("S%d" % i, "CORE", "REFUSE:NATIVE_Z", 900, 50, 900) for i in range(40)]
        rows += [r("A%d" % i, "CORE", "ADMIT:NATIVE_READY", 10, -3, 5) for i in range(40)]
        self.assertEqual(rb.analyse(rb.first_rows_from(rows), 30), [])

    def test_the_best_coin_is_named_and_never_dropped(self):
        rows = [r("O0", "CORE", "REFUSE:NATIVE_O", 900, -3, 900)]
        rows += [r("R%d" % i, "CORE", "REFUSE:NATIVE_O", 6, -20, -12) for i in range(1, 35)]
        rows += [r("A%d" % i, "CORE", "ADMIT:NATIVE_READY", 8, -10, -5) for i in range(40)]
        res = rb.analyse(rb.first_rows_from(rows), 30)
        self.assertEqual([t["mint"] for t in res[0]["tail"]], ["O0"])
        self.assertEqual(res[0]["tail"][0]["peak"], 900)
        self.assertEqual(res[0]["refused"]["n"], 35)

    def test_every_coin_that_ran_is_listed_by_its_own_readings(self):
        rows = [r("T%d" % i, "CORE", "REFUSE:NATIVE_T", 100 + i * 50, -10, 60) for i in range(4)]
        rows += [r("R%d" % i, "CORE", "REFUSE:NATIVE_T", 6, -20, -12) for i in range(40)]
        rows += [r("A%d" % i, "CORE", "ADMIT:NATIVE_READY", 8, -10, -5) for i in range(40)]
        res = rb.analyse(rb.first_rows_from(rows), 30)
        self.assertEqual([t["mint"] for t in res[0]["tail"]], ["T3", "T2", "T1", "T0"])


if __name__ == "__main__":
    unittest.main()
