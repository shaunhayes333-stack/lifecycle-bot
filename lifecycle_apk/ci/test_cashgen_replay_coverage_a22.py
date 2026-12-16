import json
import unittest

from cashgen_replay_coverage_a22 import inspect_8537


class CashGenReplayCoverage(unittest.TestCase):
    def test_candidate_flags_and_chart_completion_do_not_invent_execution(self):
        result = inspect_8537([json.dumps({
            "lane": "CASHGEN", "mint": "full-mint", "t": 2000, "horizonMs": 300000,
            "fill": True, "witness": True, "admitted": True,
            "tpCompletion9308": "STOP_OR_TRAIL", "net": 50.0,
            "poolLabel": 7, "cost": 3.0,
        })])
        self.assertEqual(1, result["coverage"]["label_fill_true"])
        self.assertEqual(1, result["tape_completion_labels"]["STOP_OR_TRAIL"])
        self.assertEqual(0, result["comparison"]["matched_execution_pairs_established"])
        self.assertIsNone(result["comparison"]["net_sol_per_hour"])

    def test_candidate_keys_are_as_of_time_and_mint_not_symbol_and_duplicates_remain_visible(self):
        base = {"lane": "CASHGEN", "t": 1000, "mint": "mint-a", "symbol": "BTC", "net": 5.0}
        rows = [base, dict(base, net=-2.0), dict(base, t=2000),
                dict(base, mint="mint-b"), dict(base, lane="TREASURY"), dict(base, mint="")]
        result = inspect_8537(map(json.dumps, rows))
        self.assertEqual(6, result["coverage"]["rows"])
        self.assertEqual(5, result["coverage"]["cashgen_rows"])
        self.assertEqual(3, result["candidate_mint_time_keys"])
        self.assertEqual(2, result["candidate_mints"])
        self.assertEqual(1, result["duplicate_mint_time_keys"])
        self.assertEqual(1, result["mint_time_keys_with_different_net_labels"])
        self.assertEqual(1, result["coverage"]["incomplete_candidate_identity"])

    def test_missing_inputs_are_not_zero_returns(self):
        result = inspect_8537([])
        self.assertEqual("NEEDS_INDEPENDENT_EXECUTION_AND_ATTEMPT_JOIN", result["comparison"]["status"])
        self.assertIsNone(result["comparison"]["net_sol_per_hour"])
        self.assertIsNone(result["first_candidate_utc"])
        with self.assertRaises(ValueError):
            inspect_8537(["[]"])
