import unittest
from runner_tail_attribution import scan

HEADER = "===== RUNNERS, COIN BY COIN (§9395) =====\n"
FOOTER = "===== PRE-READY RUNNER WATCH =====\n"

class TailAttributionTest(unittest.TestCase):
    def test_exact_threshold_no_future_basis_or_peak_promoted_to_fill(self):
        text = (HEADER
                + "  One ONE +4899% lane=EXPRESS stage=ADMITTED gate=- | comparison9498=TIME_AND_LANE_ONLY\n"
                + "  Two TWO NAME +4900% lane=QUALITY stage=GATE_REFUSED gate=DATA | exitDepth=$0 expectedNet=+31% hardSafetyPassed=true"
                  " firstDecisionMs9479=100 labelBasisMs9498=101 comparison9498=PRICE_AFTER_READ\n"
                + FOOTER)
        r = scan(text)
        self.assertEqual(1, r["chart_hits"])
        c = r["cases"][0]
        self.assertEqual(50, c["chart_multiple"])
        self.assertEqual(0, c["window_depth_usd"])
        self.assertTrue(c["label_basis_after_first_decision"])
        self.assertEqual(0, r["confirmed_executable_at_multiple"])

    def test_missing_and_cross_lane_stay_distinct(self):
        text = (HEADER + "  Two TWO +5000% lane=CORE stage=DEFER gate=DATA | exitDepth=$- comparison9498=DIFFERENT_LANES\n"
                + "  Two TWO +5100% lane=QUALITY stage=HELD gate=- positionId=LIVE:Two:1 banked=+7.4% | trace=none\n" + FOOTER)
        r = scan(text)
        self.assertEqual(2, r["chart_hits"])
        self.assertEqual(1, r["distinct_hit_mints"])
        self.assertEqual(1, r["reported_positions"])
        self.assertEqual(7.4, r["cases"][0]["reported_banked_pct"])
        self.assertIsNone(r["cases"][1]["window_depth_usd"])

    def test_truncated_or_nonparseable_export_is_not_zero_candidates(self):
        for d in (HEADER, HEADER + "truncated row\n" + FOOTER, FOOTER):
            with self.subTest(d=d), self.assertRaises(ValueError):
                scan(d)

if __name__ == "__main__":
    unittest.main()
