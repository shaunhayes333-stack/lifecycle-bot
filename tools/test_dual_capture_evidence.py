import unittest
from dual_capture_evidence import score


def lot(before, after, basis=.01):
    entered = [before is not None, after is not None]
    return {"reached": {"confirmed": entered, "ticket": entered.copy()},
            "net_after_cost_sol": [before, after],
            "entry_cost_sol": [basis if e else None for e in entered]}


class CaptureTests(unittest.TestCase):
    def check(self, *rows):
        return score({"paired": list(rows), "excluded": []})

    def test_both_tiers_and_positive_after_cost_improvement(self):
        r = self.check(lot(.004, .006), lot(.026, .032), lot(-.009, -.005))
        self.assertTrue(r["passed"])
        self.assertEqual([1, 1], r["runner_count"])
        self.assertEqual([1, 1], r["ordinary_count"])

    def test_small_wins_are_in_the_denominator_exactly_200_is_ordinary(self):
        r = self.check(lot(.002, .002), lot(.002, .002), lot(.002, .002),
                       lot(.002, .002), lot(.002, .002), lot(.010, .020))
        self.assertEqual([6, 6], r["ordinary_count"])
        self.assertEqual([0, 0], r["runner_count"])
        self.assertFalse(r["passed"])
        self.assertFalse(self.check(lot(.002, .002), lot(.002, .002), lot(.007, .003), lot(.005, .002), lot(.02, .031))["passed"])

    def test_runner_replacement_does_not_hide_lost_existing_runner(self):
        r = self.check(lot(.03, .02), lot(.002, .04))
        self.assertEqual(1, r["missed_baseline_runner_count"])
        self.assertFalse(r["passed"])

    def test_profitable_winners_do_not_hide_negative_total(self):
        self.assertFalse(self.check(lot(.004, .006), lot(.026, .035), lot(-.20, -.10))["passed"])

    def test_missing_buy_basis_or_pending_ticket_fails_closed(self):
        with self.assertRaisesRegex(ValueError, "exact all-in"):
            self.check(lot(.001, .003, None))
        pending = lot(None, None)
        pending["reached"]["ticket"][1] = True
        with self.assertRaisesRegex(ValueError, "Unresolved"):
            self.check(pending)

    def test_excluded_manual_or_missing_rows_fail_closed(self):
        with self.assertRaisesRegex(ValueError, "complete matched"):
            score({"paired": [lot(.004, .006)], "excluded": [["identity", "non-automatic"]]})


if __name__ == "__main__":
    unittest.main()
