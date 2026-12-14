"""Causal joins and complete populations; production selector control is separately executable below."""
import copy
import json
import os
from pathlib import Path
import tempfile
import unittest

from entry_growth_comparison import compare, decision_errors, production_selector, ProductionEvaluator

PARENT = "023331f027269bbaf4e746bff01945825a9ea57a"


def decision(i=1):
    return {"mint": "3" * 42 + str(i), "birth_ms": 10, "lane": "EXPRESS", "setup": "BREAKOUT_RUNNER",
        "episode": f"lot-{i}", "source": "CHAIN", "mode": "LIVE", "arm": "bot", "decision_ms": 100,
        "candidate_ms": 90, "candidate_version": i, "observed_commit": PARENT, "input_available_ms": 95,
        "tape": "frozen-tape", "scenario": "same-entry-exit-delay", "cost_model": "explicit-all-fees",
        "from_ms": 50, "until_ms": 1000, "position_known": True,
        "move": {"basis": "MANDATE", "expected_gross_pct": .3, "uncut_gross_pct": 30., "defer_for_history": False},
        "proof": {"state": "LIVE_UNGRADED", "available_ms": 99, "mint": "3" * 42 + str(i), "lane": "EXPRESS",
            "setup": "BREAKOUT_RUNNER", "mode": "LIVE", "decision_ms": 100, "candidate_version": i},
        "cost": {"pct": 6., "margin": 1.5, "size_sol": .05, "available_ms": 98, "decision_ms": 100, "candidate_version": i}}


def outcome(d, cash=.02, stake=.05, kind="replay"):
    row = {name: copy.deepcopy(d[name]) for name in ("mint", "birth_ms", "lane", "setup", "episode", "source",
        "mode", "arm", "decision_ms", "candidate_ms", "candidate_version", "tape", "scenario", "cost_model", "from_ms", "until_ms")}
    row.update(kind=kind, commit=d["observed_commit"], heard=60, qualified=80, fdg=100, allowed=110, ticket=120,
        sent=130, confirmed=140, position_id="POSITION:" + d["episode"], closed=True, reconciled=True,
        closed_at_ms=900, reconciled_at_ms=950, net_after_cost_sol=cash, stake_sol=stake, equity_before_sol=.25,
        equity_observed_at_ms=95, equity_available_ms=99,
        cash_convention="net_sale_proceeds_minus_total_acquisition_cash", stake_convention="total_acquisition_cash_including_buy_fees",
        decision_cost=copy.deepcopy(d["cost"]))
    return row


def selected(rows):
    return [{"reference": {"cost_clears": False}, "candidate": {"cost_clears": True}} for _ in rows]


class EntryGrowthComparisonTest(unittest.TestCase):
    def test_production_selector_recognises_only_exact_live_owners(self):
        old = '''    private fun spentCutGraded9526(
            SpentMoveDecision9527.select9527(read, costPct, margin, positionKnown = true, proof = proof)
    private val moves8153'''
        current = '''    private fun spentCutGraded9526(
            val shadowGross = SpentMoveDecision9527.shadowGross9529(read, proof)
                shadowGross9529 = shadowGross)
                PipelineHealthCollector.labelInc("MANDATE_SHADOW_ONLY_9529_${l}")
            read
        } catch (_: Throwable) { read }
    private val moves8153'''
        unknown = '''    private fun spentCutGraded9526(
            chooseSomethingElse(read)
    private val moves8153'''
        self.assertEqual("select", production_selector(old))
        self.assertEqual("read", production_selector(current))
        with self.assertRaisesRegex(ValueError, "unrecognised"):
            production_selector(unknown)

    def test_keeps_large_runners_and_full_losses_without_clipping(self):
        a, b = decision(1), decision(2)
        result = compare([a, b], [outcome(a, .5), outcome(b, -.05)], selected)
        self.assertEqual([1000., -100.], [row["return_on_supplied_stake_pct"] for row in result["rows"]])
        group = result["separate_fixed_path_groups"]["replay|bot|LIVE"]
        self.assertAlmostEqual(.45, group["known_cash_delta_sol"])
        self.assertEqual({"candidate_only|1000_plus": 1, "candidate_only|loss": 1}, group["returns"])
        self.assertIsNone(result["account_equity_growth"])

    def test_manual_mixed_paper_and_live_observations_never_pool_with_bot_replay(self):
        decisions = [decision(i) for i in range(1, 6)]
        decisions[1]["arm"] = "manual"
        decisions[2]["arm"] = "mixed"
        decisions[3].update(arm="paper", mode="PAPER")
        decisions[3]["proof"]["mode"] = "PAPER"
        outcomes = [outcome(d) for d in decisions]
        outcomes[-1]["kind"] = "live_observation"
        result = compare(decisions, outcomes, selected)
        self.assertEqual(5, len(result["separate_fixed_path_groups"]))
        self.assertEqual(1, result["separate_fixed_path_groups"]["replay|bot|LIVE"]["matched_closed_lots"])

    def test_missing_stake_and_equity_remain_unknown_despite_known_cash(self):
        d = decision()
        o = outcome(d, stake=None)
        o.pop("equity_before_sol")
        row = compare([d], [o], selected)["rows"][0]
        self.assertIsNone(row["return_on_supplied_stake_pct"])
        self.assertIsNone(row["cash_contribution_to_supplied_equity_pct"])
        self.assertEqual("unknown_stake", row["return_bucket"])

    def test_no_fill_open_and_unjoined_are_preserved_without_zero_cash_invention(self):
        a, b, c = [decision(i) for i in (1, 2, 3)]
        nofill, openlot = outcome(a, cash=None), outcome(b, cash=None)
        nofill.update(allowed=None, ticket=None, sent=None, confirmed=None, position_id=None, closed=False, reconciled=False)
        openlot.update(closed=False, reconciled=False)
        result = compare([a, b, c], [nofill, openlot], selected)
        self.assertEqual(["no_fill", "cash_unknown", "unjoined"], [r["financial_status"] for r in result["rows"]])
        self.assertEqual({}, result["separate_fixed_path_groups"])

    def test_future_input_cost_or_proof_cannot_enter_policy_or_money_comparison(self):
        for field in ("input", "cost", "proof"):
            d = decision()
            if field == "input":
                d["input_available_ms"] = 101
            else:
                d[field]["available_ms"] = 101
            result = compare([d], [outcome(d)], lambda _: self.fail("must not evaluate leaked inputs"))
            self.assertEqual([], result["rows"])
            self.assertEqual(2, len(result["excluded"]))

    def test_same_mint_different_setup_episode_mode_or_candidate_never_joins(self):
        for field, value in (("setup", "RECLAIM"), ("episode", "later-entry"), ("mode", "PAPER"), ("candidate_version", 2)):
            d = decision()
            o = outcome(d)
            o[field] = value
            result = compare([d], [o], selected)
            self.assertEqual("unjoined", result["rows"][0]["financial_status"])
            self.assertEqual(1, len(result["excluded"]))

    def test_different_cost_snapshot_horizon_or_action_owner_is_not_a_financial_pair(self):
        for field in ("decision_cost", "until_ms", "arm"):
            d = decision()
            o = outcome(d)
            if field == "decision_cost": o[field]["pct"] = 7.
            elif field == "until_ms": o[field] = 2000
            else: o[field] = "manual"
            row = compare([d], [o], selected)["rows"][0]
            self.assertEqual("incomparable", row["financial_status"])
            self.assertTrue(row["reasons"])

    def test_duplicate_decisions_and_whole_lots_cannot_double_count(self):
        d = decision()
        result = compare([d, copy.deepcopy(d)], [outcome(d)], lambda _: self.fail("duplicate input"))
        self.assertEqual(3, len(result["excluded"]))
        a, b = decision(1), decision(2)
        x, y = outcome(a), outcome(b)
        y["position_id"] = x["position_id"]
        result = compare([a, b], [x, y], selected)
        self.assertEqual({}, result["separate_fixed_path_groups"])
        self.assertEqual(2, sum("duplicate_whole_lot" in row["reasons"] for row in result["excluded"]))

    def test_gross_receipts_unreconciled_cash_and_future_closes_do_not_become_net_profit(self):
        for field in ("reconciled", "closed", "closed_at_ms", "net_after_cost_sol"):
            d = decision()
            o = outcome(d)
            if field in ("reconciled", "closed"): o[field] = False
            elif field == "closed_at_ms": o[field] = 2000
            else: o.pop(field); o["gross_proceeds_sol"] = .07
            result = compare([d], [o], selected)
            self.assertEqual("unjoined", result["rows"][0]["financial_status"])
            self.assertEqual({}, result["separate_fixed_path_groups"])

    def test_original_record_is_not_mutated_and_malformed_identity_stays_visible(self):
        d = decision()
        before = copy.deepcopy(d)
        malformed = {"mint": ["truncated"], "setup": {"later": True}}
        result = compare([d, malformed], [outcome(d)], selected)
        self.assertEqual(before, d)
        self.assertEqual(malformed, result["excluded"][0]["row"])
        self.assertTrue(decision_errors(malformed))

    def test_proof_from_another_setup_or_episode_cannot_authorize_the_comparison(self):
        for field, value in (("setup", "RECLAIM"), ("candidate_version", 2), ("decision_ms", 99)):
            d = decision()
            d["proof"][field] = value
            result = compare([d], [outcome(d)], lambda _: self.fail("foreign proof"))
            self.assertIn("proof_belongs_to_another_decision_context", result["excluded"][0]["reasons"])

    def test_unknown_fee_convention_cannot_create_a_net_or_return_claim(self):
        d = decision()
        o = outcome(d)
        o.pop("cash_convention")
        result = compare([d], [o], selected)
        self.assertEqual({}, result["separate_fixed_path_groups"])
        o = outcome(d)
        o.pop("stake_convention")
        row = compare([d], [o], selected)["rows"][0]
        self.assertEqual("closed_reconciled", row["financial_status"])
        self.assertIsNone(row["return_on_supplied_stake_pct"])
        self.assertIn("stake_fee_convention_unknown", row["reasons"])

    def test_malformed_nested_proof_and_lot_types_are_excluded_without_losing_the_inventory(self):
        d = decision()
        d["proof"]["state"] = ["CERTIFIED"]
        o = outcome(d)
        o["position_id"] = {"truncated": True}
        result = compare([d], [o], lambda _: self.fail("malformed proof"))
        self.assertEqual(2, len(result["excluded"]))
        self.assertEqual([], result["rows"])

    def test_ending_equity_cannot_be_used_as_the_decision_denominator(self):
        d = decision()
        o = outcome(d)
        o["equity_observed_at_ms"] = 950
        row = compare([d], [o], selected)["rows"][0]
        self.assertIsNone(row["cash_contribution_to_supplied_equity_pct"])
        self.assertIn("decision_time_equity_unknown", row["reasons"])


def production_control(deps, output):
    """Run explicitly: no Android/session fallback can conceal the live branch."""
    rows = [decision(i) for i in range(1, 8)]
    rows[1]["proof"]["state"] = "CERTIFIED"
    rows[2]["proof"]["state"] = "NO_APP"
    rows[3]["proof"]["state"] = "MISSING_CONTEXT"
    rows[4]["move"]["basis"] = "RANGE"
    rows[5]["cost"]["pct"] = 104.1
    rows[6]["move"].update(basis="STRATEGY", expected_gross_pct=25., uncut_gross_pct=25.)
    parent = ProductionEvaluator(PARENT, "WORKTREE", deps, Path(output) / "parent")
    actual = parent(rows)
    assert all(r["reference"] == r["candidate"] for r in actual), "Frozen parent behavior changed"
    assert [r["candidate"]["cost_clears"] for r in actual] == [False, False, False, False, False, False, True]
    historical = ProductionEvaluator("ed4820a9237e9361805907e6cfddd881181e22dc", "WORKTREE", deps, Path(output) / "historical")
    prior = historical(rows)
    assert [r["reference"]["cost_clears"] for r in prior] == [False, False, False, False, False, False, True]
    result = compare(rows, [outcome(row, .5 if i == 0 else -.05) for i, row in enumerate(rows)], lambda _: actual)
    assert all(g["known_cash_delta_sol"] == 0.0 for g in result["separate_fixed_path_groups"].values())
    result["production"] = parent.manifest
    result["historical_control"] = historical.manifest
    result["controlled_rows"] = prior
    result["scope"] = "Synthetic full-identity cases. Actual production source comparison, not observed market returns."
    Path(output).mkdir(parents=True, exist_ok=True)
    (Path(output) / "entry-growth-production-control.json").write_text(json.dumps(result, indent=2) + "\n")
    print("Production control passed: 7 frozen-parent equalities and 7 historical/live-state controls.")


if __name__ == "__main__":
    import argparse
    parser = argparse.ArgumentParser()
    parser.add_argument("--production", action="store_true")
    parser.add_argument("--deps-dir", type=Path)
    parser.add_argument("--output-dir", type=Path)
    args, remaining = parser.parse_known_args()
    if args.production:
        if not args.deps_dir or not args.output_dir:
            parser.error("--production requires --deps-dir and --output-dir")
        production_control(args.deps_dir, args.output_dir)
    else:
        unittest.main(argv=[__file__, *remaining])
