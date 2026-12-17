import gzip, json, os, tempfile, unittest
import pocket_backtest as pb

DAY = 1797300000000
def row(mint, cap, liq, peak, low, gross, t=DAY, cost=2.9):
    return {"mint": mint, "t": t, "horizonMs": pb.HOUR_MS, "mcap": cap, "liq": liq, "peakPct": peak, "minPct": low, "gross": gross, "cost": cost, "lane": "CORE", "setup": "NONE"}

class PocketBacktest(unittest.TestCase):
    def test_grade_matches_the_kotlin_object(self):
        p, o, hit = pb.grade(300.0, -10.0, 5.0, 2.9)
        self.assertAlmostEqual(p, 0.5 * 50 + 0.5 * 5 - 2.9); self.assertAlmostEqual(o, p); self.assertFalse(hit)
        p, o, hit = pb.grade(200.0, -20.0, 30.0, 2.9)
        self.assertTrue(hit); self.assertAlmostEqual(p, -17.9); self.assertGreater(o, p)
        self.assertIsNone(pb.grade(None, 0, 0, 1))

    def test_wins_are_not_capped(self):
        p, _, _ = pb.grade(1100.0, -5.0, 900.0, 2.9)
        self.assertGreater(p, 400.0)

    def test_pocket_membership_is_the_coins_own_readings(self):
        self.assertTrue(pb.in_off_pump_pocket(row("MintOff", 18000, 24000, 0, 0, 0)))
        self.assertFalse(pb.in_off_pump_pocket(row("Abcpump", 18000, 24000, 0, 0, 0)))
        self.assertFalse(pb.in_off_pump_pocket(row("MintOff", 9000, 24000, 0, 0, 0)))
        self.assertFalse(pb.in_off_pump_pocket(row("MintOff", 18000, 60000, 0, 0, 0)))

    def test_gate_passes_a_winning_pocket_and_fails_a_losing_one(self):
        good = [(row("M%d" % i, 18000, 24000, 80, -3, 40), pb.grade(80, -3, 40, 2.9)) for i in range(8)]
        self.assertTrue(pb.gate(good)[0])
        bad = [(row("B%d" % i, 18000, 24000, 5, -30, -25), pb.grade(5, -30, -25, 2.9)) for i in range(8)]
        ok, why, _ = pb.gate(bad)
        self.assertFalse(ok); self.assertTrue(why)

    def test_a_day_that_fails_fails_the_gate(self):
        a = [(row("A%d" % i, 18000, 24000, 80, -3, 40, t=DAY), pb.grade(80, -3, 40, 2.9)) for i in range(8)]
        b = [(row("C%d" % i, 18000, 24000, 5, -30, -25, t=DAY + 86400000), pb.grade(5, -30, -25, 2.9)) for i in range(6)]
        ok, why, _ = pb.gate(a + b)
        self.assertFalse(ok); self.assertTrue(any("day" in w for w in why))

    def test_the_first_decision_per_coin_is_the_one_graded(self):
        d = tempfile.mkdtemp(); p = os.path.join(d, "h.jsonl.gz")
        with gzip.open(p, "wt") as f:
            f.write(json.dumps(row("MintOff", 18000, 24000, 80, -3, 40, t=DAY + 5000)) + "\n")
            f.write(json.dumps(row("MintOff", 18000, 24000, -50, -60, -55, t=DAY)) + "\n")
            f.write(json.dumps(dict(row("MintOff", 18000, 24000, 80, -3, 40), horizonMs=900000)) + "\n")
        rows = pb.load_first_decisions([p])
        self.assertEqual(len(rows), 1); self.assertEqual(rows[0]["t"], DAY)

    def test_a_stale_reference_is_listed_and_never_counted_as_a_runner(self):
        stale = row("MintOff", 18000, 24000, 900, 40, 900)       # the price never came back to the decision price
        unread = row("MintOff2", 0, 24000, 900, -3, 900)          # decision cap never read
        self.assertTrue(pb.stale_reference(stale)); self.assertTrue(pb.stale_reference(unread))
        graded = [(r, pb.grade(r["peakPct"], r["minPct"], r["gross"], 2.9)) for r in (stale, unread)]
        self.assertEqual(pb.summarise(graded)["n"], 0)

    def test_the_ledger_has_one_row_per_token(self):
        d = tempfile.mkdtemp(); path = os.path.join(d, "l.csv")
        graded = [(row("M%d" % i, 18000, 24000, 80, -3, 40), pb.grade(80, -3, 40, 2.9)) for i in range(3)]
        pb.write_ledger(graded, path)
        lines = open(path).read().strip().splitlines()
        self.assertEqual(len(lines), 4); self.assertTrue(lines[0].startswith("mint,day"))


if __name__ == "__main__":
    unittest.main()
