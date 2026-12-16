"""Research-only, exact-decision comparison of the production expected-move cost test.

The two source revisions consume the SAME post-spent-move observation, priced at
the SAME decision/size. This is a layer comparison, not a full admission replay.
Reconciled whole-lot outcomes are joined separately, retaining every missing or
excluded observation. Retained cash is a fixed-observed-path sensitivity measure;
it is not attainable portfolio profit, a new forecast, or account-equity growth.

Decision JSONL extends paired_evidence.IDENTITY with mode, arm, decision_ms,
candidate_ms, candidate_version, observed_commit and input_available_ms. It needs
tape/scenario/cost_model/from_ms/until_ms, position_known, move {basis,
expected_gross_pct, uncut_gross_pct, defer_for_history}, proof {state, available_ms,
mint, lane, setup, mode, decision_ms, candidate_version},
and cost {pct, margin, size_sol, available_ms, decision_ms, candidate_version}.
Outcome JSONL follows paired_evidence, additionally retaining mode, decision_ms,
candidate_ms, candidate_version and the identical decision_cost snapshot. Priced
closed outcomes also need closed_at_ms/reconciled_at_ms within the fixed horizon.
Optional stake_sol/equity_before_sol are
actual supplied values; absent values stay unknown. Each closed lot appears once.
An equity denominator also needs equity_observed_at_ms/equity_available_ms no
later than the decision; an ending account balance is never a substitute.
cash_convention="net_sale_proceeds_minus_total_acquisition_cash" means all partial
and final proceeds after sell fees, less acquisition principal and buy fees, once.
stake_convention="total_acquisition_cash_including_buy_fees" is required to quote
a percentage on stake. No logarithm or reconstructed account return is computed.
"""
from pathlib import Path
import argparse
import hashlib
import json
import math
import os
import re
import subprocess
import tempfile

from paired_evidence import IDENTITY, STAGES

ROOT = Path(__file__).resolve().parents[1]
SOURCE = "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine/"
KEY = IDENTITY + ("mode", "decision_ms", "candidate_ms", "candidate_version")
MATCH = ("tape", "scenario", "cost_model", "from_ms", "until_ms")
PROOFS = {"NOT_RECORD_DOOR", "NO_APP", "LANE_NOT_GRADED", "CERTIFIED", "MISSING_CONTEXT", "LIVE_UNGRADED"}


def production_selector(net):
    """Identify the exact final production owner; reject every unrecognised intermediate policy."""
    try:
        owner = section(net, "    private fun spentCutGraded9526(", "    private val moves8153")
    except ValueError:
        return None
    selected = "SpentMoveDecision9527.select9527(read, costPct, margin, positionKnown = true, proof = proof)"
    if selected in owner:
        return "select"
    shadow_only = (
        "val shadowGross = SpentMoveDecision9527.shadowGross9529(read, proof)",
        "shadowGross9529 = shadowGross)",
        "MANDATE_SHADOW_ONLY_9529_",
        "\n            read\n        } catch (_: Throwable) { read }",
    )
    if all(fragment in owner for fragment in shadow_only):
        return "read"
    raise ValueError("Source has an unrecognised production entry selector")


def number(value):
    return type(value) in (int, float) and math.isfinite(value)


def positive_int(value):
    return type(value) is int and value > 0


def identity_errors(row):
    reasons = []
    if any(not isinstance(row.get(name), str) or not row[name].strip() for name in IDENTITY if name != "birth_ms"):
        reasons.append("missing_full_identity")
    if not re.fullmatch(r"[1-9A-HJ-NP-Za-km-z]{32,44}", str(row.get("mint", ""))):
        reasons.append("invalid_or_truncated_mint")
    if row.get("mode") not in ("LIVE", "PAPER"):
        reasons.append("unknown_mode")
    if row.get("arm") not in ("bot", "manual", "mixed", "paper"):
        reasons.append("unknown_action_owner")
    if any(not positive_int(row.get(name)) for name in ("birth_ms", "decision_ms", "candidate_ms", "candidate_version")):
        reasons.append("missing_decision_identity")
    if not reasons and not row["birth_ms"] <= row["candidate_ms"] <= row["decision_ms"]:
        reasons.append("invalid_original_clock")
    if not positive_int(row.get("from_ms")) or not positive_int(row.get("until_ms")) or row.get("from_ms", 0) >= row.get("until_ms", 0):
        reasons.append("invalid_observation_window")
    elif positive_int(row.get("decision_ms")) and not row["from_ms"] <= row["decision_ms"] <= row["until_ms"]:
        reasons.append("decision_outside_window")
    if any(not isinstance(row.get(name), str) or not row[name].strip() for name in MATCH[:3]):
        reasons.append("missing_tape_scenario_or_cost_model")
    return reasons


def decision_errors(row):
    reasons = identity_errors(row)
    if not re.fullmatch(r"[0-9a-f]{40}", str(row.get("observed_commit", ""))):
        reasons.append("missing_observed_source_commit")
    at = row.get("decision_ms")
    if not positive_int(row.get("input_available_ms")) or not positive_int(at) or row["input_available_ms"] > at:
        reasons.append("input_missing_or_available_after_decision")
    move, cost, proof = (row.get(name) for name in ("move", "cost", "proof"))
    if not isinstance(move, dict) or not isinstance(move.get("basis"), str) or not move["basis"].strip() or type(move.get("defer_for_history")) is not bool or any(
            name not in move or (move[name] is not None and not number(move[name]))
            for name in ("expected_gross_pct", "uncut_gross_pct")):
        reasons.append("missing_or_invalid_move_read")
    if type(row.get("position_known")) is not bool:
        reasons.append("missing_hour_position_state")
    if not isinstance(cost, dict) or any(not number(cost.get(name)) for name in ("pct", "margin", "size_sol")):
        reasons.append("missing_or_invalid_priced_cost")
    else:
        if cost["pct"] < 0 or cost["margin"] < 1 or cost["size_sol"] <= 0:
            reasons.append("invalid_cost_or_size")
        if any(not positive_int(cost.get(name)) for name in ("decision_ms", "candidate_version")) or cost.get("decision_ms") != at or cost.get("candidate_version") != row.get("candidate_version"):
            reasons.append("cost_belongs_to_another_decision")
        if not positive_int(cost.get("available_ms")) or not positive_int(at) or cost["available_ms"] > at:
            reasons.append("cost_available_after_decision")
    if not isinstance(proof, dict) or not isinstance(proof.get("state"), str) or proof["state"] not in PROOFS:
        reasons.append("missing_actual_proof_state")
    elif not positive_int(proof.get("available_ms")) or not positive_int(at) or proof["available_ms"] > at:
        reasons.append("proof_available_after_decision")
    elif any(not positive_int(proof.get(name)) for name in ("decision_ms", "candidate_version")) or any(
            proof.get(name) != row.get(name) for name in ("mint", "lane", "setup", "mode", "decision_ms", "candidate_version")):
        reasons.append("proof_belongs_to_another_decision_context")
    return reasons


def outcome_errors(row):
    reasons = identity_errors(row)
    if row.get("kind") not in ("replay", "live_observation"):
        reasons.append("unknown_outcome_kind")
    if not re.fullmatch(r"[0-9a-f]{40}", str(row.get("commit", ""))):
        reasons.append("missing_outcome_commit")
    if any(name not in row for name in STAGES):
        reasons.append("missing_stage_instrumentation")
    elif positive_int(row.get("from_ms")) and positive_int(row.get("until_ms")):
        last = row["from_ms"]
        absent = False
        for name in STAGES:
            time = row[name]
            if time is None:
                absent = True
            elif absent or type(time) is not int or not last <= time <= row["until_ms"]:
                reasons.append("broken_or_future_stage_path")
                break
            else:
                last = time
    if row.get("fdg") != row.get("decision_ms"):
        reasons.append("outcome_names_another_decision")
    if row.get("confirmed") is not None and (not isinstance(row.get("position_id"), str) or not row["position_id"].strip()):
        reasons.append("confirmed_lot_id_missing")
    if "net_after_cost_sol" not in row:
        reasons.append("after_cost_status_missing")
    elif row["net_after_cost_sol"] is not None and (not number(row["net_after_cost_sol"]) or
            row.get("confirmed") is None or row.get("closed") is not True or row.get("reconciled") is not True):
        reasons.append("whole_lot_after_cost_cash_not_reconciled")
    elif row.get("net_after_cost_sol") is not None and (any(not positive_int(row.get(name)) for name in
            ("closed_at_ms", "reconciled_at_ms", "confirmed", "until_ms")) or not
            row["confirmed"] <= row["closed_at_ms"] <= row["reconciled_at_ms"] <= row["until_ms"]):
        reasons.append("whole_lot_cash_outside_frozen_horizon")
    if row.get("net_after_cost_sol") is not None and row.get("cash_convention") != "net_sale_proceeds_minus_total_acquisition_cash":
        reasons.append("whole_lot_fee_convention_unproved")
    for field in ("stake_sol", "equity_before_sol"):
        if row.get(field) is not None and (not number(row[field]) or row[field] <= 0):
            reasons.append("invalid_" + field)
    return reasons


def key(row):
    # Malformed JSON field types still become excluded rows rather than crashing the inventory pass.
    return tuple(json.dumps(row.get(field), sort_keys=True) for field in KEY)


def lot_key(row):
    return json.dumps([row.get("kind"), row.get("mode"), row.get("position_id")], sort_keys=True)


def read_rows(path):
    data = Path(path).read_bytes()
    rows = []
    for line, value in enumerate(data.decode("utf-8-sig").splitlines(), 1):
        try:
            row = json.loads(value)
            if not isinstance(row, dict):
                raise ValueError("object required")
            rows.append(row)
        except (ValueError, TypeError):
            rows.append({"invalid_json_line": line, "raw": value})
    return rows, hashlib.sha256(data).hexdigest()


def bucket(value):
    if value is None:
        return "unknown_stake"
    for upper, label in ((0, "loss"), (25, "0_to_25"), (50, "25_to_50"), (100, "50_to_100"),
                         (200, "100_to_200"), (500, "200_to_500"), (1000, "500_to_1000")):
        if value < upper:
            return label
    return "1000_plus"


def compare(decisions, outcomes, evaluate):
    """Keep every row; evaluate only complete as-of inputs. Never infer missing cash or complete the other gates."""
    results, excluded, groups = [], [], {}
    decision_counts, outcome_counts, lot_counts = {}, {}, {}
    for row in decisions:
        k = key(row)
        decision_counts[k] = decision_counts.get(k, 0) + 1
    for row in outcomes:
        k = key(row)
        outcome_counts[k] = outcome_counts.get(k, 0) + 1
        if isinstance(row.get("position_id"), str) and row["position_id"].strip():
            lot = lot_key(row)
            lot_counts[lot] = lot_counts.get(lot, 0) + 1
    valid_outcomes = {}
    for row in outcomes:
        reasons = outcome_errors(row)
        if outcome_counts[key(row)] > 1:
            reasons.append("duplicate_outcome_decision")
        if isinstance(row.get("position_id"), str) and row["position_id"].strip() and lot_counts[lot_key(row)] > 1:
            reasons.append("duplicate_whole_lot")
        if reasons:
            excluded.append({"population": "outcome", "row": row, "reasons": reasons})
        else:
            valid_outcomes[key(row)] = row
    valid = []
    for row in decisions:
        reasons = decision_errors(row)
        if decision_counts[key(row)] > 1:
            reasons.append("duplicate_decision")
        if reasons:
            excluded.append({"population": "decision", "row": row, "reasons": reasons})
        else:
            valid.append(row)
    evaluated = evaluate(valid) if valid else []
    if len(evaluated) != len(valid):
        raise ValueError("Production evaluator omitted an input")
    used = set()
    for row, policies in zip(valid, evaluated):
        record = {"decision": row, "selection": policies, "outcome": None, "reasons": [], "financial_status": "unjoined"}
        outcome = valid_outcomes.get(key(row))
        if outcome is None:
            record["reasons"].append("no_exact_decision_outcome_join")
        else:
            used.add(key(row))
            record["outcome"] = outcome
            if any(row[name] != outcome[name] for name in MATCH) or row["observed_commit"] != outcome["commit"]:
                record["reasons"].append("tape_horizon_cost_or_source_mismatch")
            if row["arm"] != outcome["arm"]:
                record["reasons"].append("action_owner_mismatch")
            if outcome.get("decision_cost") != row["cost"]:
                record["reasons"].append("missing_or_different_decision_cost_snapshot")
            if record["reasons"]:
                record["financial_status"] = "incomparable"
            elif outcome["confirmed"] is None:
                record["financial_status"] = "no_fill"
            elif outcome["net_after_cost_sol"] is None:
                record["financial_status"] = "cash_unknown"
            else:
                record["financial_status"] = "closed_reconciled"
                cash = outcome["net_after_cost_sol"]
                stake = outcome.get("stake_sol") if outcome.get("stake_convention") == "total_acquisition_cash_including_buy_fees" else None
                if outcome.get("stake_sol") is not None and stake is None:
                    record["reasons"].append("stake_fee_convention_unknown")
                equity = outcome.get("equity_before_sol")
                if equity is not None and (any(not positive_int(outcome.get(name)) or outcome[name] > row["decision_ms"]
                        for name in ("equity_observed_at_ms", "equity_available_ms"))):
                    equity = None
                    record["reasons"].append("decision_time_equity_unknown")
                return_pct = 100 * cash / stake if stake is not None else None
                record["return_on_supplied_stake_pct"] = return_pct
                record["cash_contribution_to_supplied_equity_pct"] = 100 * cash / equity if equity is not None else None
                record["return_bucket"] = bucket(return_pct)
                left, right = policies["reference"]["cost_clears"], policies["candidate"]["cost_clears"]
                record["retention"] = "both" if left and right else "candidate_only" if right else "reference_only" if left else "neither"
                # A group is a fixed-path sensitivity; distinct evidence and action owners never pool.
                group_key = "|".join((outcome["kind"], outcome["arm"], outcome["mode"]))
                group = groups.setdefault(group_key, {"matched_closed_lots": 0, "reference_retained_cash_sol": 0.0,
                    "candidate_retained_cash_sol": 0.0, "known_cash_delta_sol": 0.0, "returns": {}})
                group["matched_closed_lots"] += 1
                group["reference_retained_cash_sol"] += cash if left else 0.0
                group["candidate_retained_cash_sol"] += cash if right else 0.0
                group["known_cash_delta_sol"] += (cash if right else 0.0) - (cash if left else 0.0)
                name = record["retention"] + "|" + record["return_bucket"]
                group["returns"][name] = group["returns"].get(name, 0) + 1
        results.append(record)
    for k, row in valid_outcomes.items():
        if k not in used:
            excluded.append({"population": "outcome", "row": row, "reasons": ["no_complete_matching_decision_input"]})
    return {"rows": results, "excluded": excluded, "separate_fixed_path_groups": groups,
        "account_equity_growth": None,
        "limits": "Expected-move cost layer only. Retention of an observed/replayed whole lot does not establish another fill, "
                  "unchanged exits, attainable portfolio profit or account growth. Missing, manual, mixed and paper evidence "
                  "remain visible. No ending-balance reconstruction, compounding forecast, exposure change or live authority."}


def section(source, begin, end):
    start = source.index(begin)
    return source[start:source.index(end, start)]


class ProductionEvaluator:
    """Compile actual source revisions; adapt only package names and the Android-free boundary."""
    def __init__(self, reference, candidate, deps, output):
        self.reference, self.candidate, self.deps, self.output = reference, candidate, Path(deps), Path(output)
        self.manifest = {"requested_reference": reference, "requested_candidate": candidate, "executed": False,
                         "original_source_sha256": {}}

    def source(self, ref, path):
        full = SOURCE + path
        value = (ROOT / full).read_text() if ref == "WORKTREE" else subprocess.run(
            ["git", "show", f"{ref}:{full}"], cwd=ROOT, text=True, capture_output=True, check=True).stdout
        self.manifest["original_source_sha256"].setdefault(ref, {})[full] = hashlib.sha256(value.encode()).hexdigest()
        return value

    def prepare(self, name, ref):
        namespace = f"com.lifecyclebot.research.{name}"
        sources = {}
        net = self.source(ref, "truth/NetEdge8030.kt")
        strategy = self.source(ref, "truth/StrategyRunner8153.kt")
        sources["StrategyMove8153.kt"] = "package " + namespace + "\n" + section(strategy, "object StrategyMove8153 {", "/** V5.0.8153 — watch-first")
        sources["NetEdge8030.kt"] = "package " + namespace + "\nobject NetEdge8030 {\n" + re.search(
            r"    const val EDGE_MULT = [^\n]+", net).group(0) + "\n" + section(net, "    fun entryClears8030(", "    fun margin8391(") + section(
            net, "    fun expectedMove8035(", "    /** Pure: the range") + "}\n"
        sources["StrategyRank8153.kt"] = "package " + namespace + "\nobject StrategyRank8153 { " + re.search(
            r"internal const val SUPPORT_MIN_N_8153 = [^\n]+", self.source(ref, "truth/StrategyRank8153.kt")).group(0) + " }\n"
        sources["EntryClock8535.kt"] = self.source(ref, "cortex/EntryClock8535.kt")
        carries_uncut = "val uncutGrossPct" in strategy
        selector_path = "truth/SpentMoveDecision9527.kt"
        try:
            selector = self.source(ref, selector_path)
        except (subprocess.CalledProcessError, FileNotFoundError):
            selector = None
        if selector is not None:
            sources["SpentMoveDecision9527.kt"] = selector
            sources["SpentMove9526.kt"] = self.source(ref, "truth/SpentMove9526.kt")
            sources["PerCoinBind9520.kt"] = self.source(ref, "truth/PerCoinBind9520.kt")
            owner = production_selector(net)
            if owner == "select":
                select = "SpentMoveDecision9527.select9527(read,cost,margin,r.getBoolean(\"position_known\"),SpentMove9526.Proof9527.valueOf(r.getJSONObject(\"proof\").getString(\"state\")))"
            elif owner == "read":
                select = "read"
            else:
                raise ValueError("Final selector is not wired to the production entry read")
        else:
            # Only accept the historical direct-return owner, never silently simulate an unknown intermediate policy.
            entry = section(net, "    fun executableMove8153(", "    private val moves8153")
            if "val m = StrategyMove8153.expected8153(" not in entry or "spentCutGraded9526" in entry:
                raise ValueError("Source lacks a supported executable final-selection boundary")
            select = "read"
        constructor = "n(m,\"expected_gross_pct\"),m.getString(\"basis\"),m.getBoolean(\"defer_for_history\")"
        if carries_uncut:
            constructor += ",n(m,\"uncut_gross_pct\")"
        sources["Evaluate.kt"] = f'''package {namespace}
import org.json.JSONObject
object Evaluate {{
 private fun n(o:JSONObject,k:String)=if(o.isNull(k))Double.NaN else o.getDouble(k)
 fun apply(r:JSONObject):JSONObject {{
  val m=r.getJSONObject("move");val c=r.getJSONObject("cost")
  val cost=c.getDouble("pct");val margin=c.getDouble("margin")
  val read=StrategyMove8153.Move8153({constructor})
  val result={select}
  return JSONObject().put("expected_gross_pct",if(result.expectedGrossPct.isFinite())result.expectedGrossPct else JSONObject.NULL)
    .put("basis",result.basis).put("defer_for_history",result.deferForHistory)
    .put("cost_clears",NetEdge8030.entryClears8030(result.expectedGrossPct,cost,margin))
 }}
}}
'''
        paths = []
        self.manifest[name] = {"revision": ref, "source_sha256": {}}
        for filename, body in sources.items():
            self.manifest[name]["source_sha256"][filename] = hashlib.sha256(body.encode()).hexdigest()
            body = re.sub(r"^package [^\n]+", "package " + namespace, body, count=1)
            body = body.replace("com.lifecyclebot.engine.cortex.EntryClock8535", namespace + ".EntryClock8535")
            path = self.output / (name + "_" + filename)
            path.write_text(body)
            paths.append(path)
        return paths

    def __call__(self, rows):
        self.output.mkdir(parents=True, exist_ok=True)
        sources = self.prepare("reference", self.reference) + self.prepare("candidate", self.candidate)
        driver = self.output / "Driver.kt"
        driver.write_text('''package com.lifecyclebot.research
import java.io.File
import org.json.JSONObject
fun main(args:Array<String>) { File(args[0]).forEachLine { line ->
 val r=JSONObject(line)
 println(JSONObject().put("reference",com.lifecyclebot.research.reference.Evaluate.apply(r))
  .put("candidate",com.lifecyclebot.research.candidate.Evaluate.apply(r)).toString())
} }
''')
        sources.append(driver)
        cp = os.pathsep.join(str(self.deps / name) for name in ("kotlin-stdlib-1.9.24.jar", "annotations-13.0.jar", "json-20250517.jar"))
        jar = self.output / "entry-growth-production.jar"
        built = subprocess.run(["java", "-Xmx768m", "-cp", str(self.deps / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-jvm-target", "17", "-no-stdlib", "-no-reflect", "-classpath", cp, "-d", str(jar), *map(str, sources)], capture_output=True, text=True)
        if built.returncode:
            raise RuntimeError(built.stdout + built.stderr)
        inputs = self.output / "production-inputs.jsonl"
        inputs.write_text("".join(json.dumps(row, allow_nan=False) + "\n" for row in rows))
        ran = subprocess.run(["java", "-cp", str(jar) + os.pathsep + cp, "com.lifecyclebot.research.DriverKt", str(inputs)],
                             check=True, capture_output=True, text=True)
        self.manifest["executed"] = True
        return [json.loads(line) for line in ran.stdout.splitlines()]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("decisions", type=Path)
    parser.add_argument("outcomes", type=Path)
    parser.add_argument("--reference", required=True)
    parser.add_argument("--candidate", default="WORKTREE")
    parser.add_argument("--deps-dir", type=Path, default=Path(os.environ.get("CORTEX_JVM_DEPENDENCIES", "/tmp/aate-cortex-jvm-dependencies-1.9.24")))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    decisions, decision_hash = read_rows(args.decisions)
    outcomes, outcome_hash = read_rows(args.outcomes)
    with tempfile.TemporaryDirectory(prefix="aate-entry-growth-") as temporary:
        evaluator = ProductionEvaluator(args.reference, args.candidate, args.deps_dir, temporary)
        result = compare(decisions, outcomes, evaluator)
        result["production"] = evaluator.manifest
    result["input_sha256"] = {"decisions": decision_hash, "outcomes": outcome_hash}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2, allow_nan=False) + "\n")
    print(f"Compared {len(result['rows'])} complete decision inputs; retained {len(result['excluded'])} excluded rows. {args.output}")


if __name__ == "__main__":
    main()
