"""Private AATE build evidence. Never attribute pooled logs to a particular trade."""
import argparse
import hashlib
import json
import re
import subprocess
from paired_evidence import paired
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SPEC = ROOT / "docs/build-evidence.json"
SCOPE = ("discovery", "buys", "decision_delay", "buy_delay", "speed", "profit_capture", "net_equity")


def check(plan, version, root=ROOT):
    if plan.get("version") != version or not re.fullmatch(r"[0-9a-f]{40}", plan.get("baseline", "")):
        raise ValueError("Specify this release and the exact reference commit")
    if not plan.get("hypothesis") or not plan.get("regression_risks") or not plan.get("authority"):
        raise ValueError("Missing engineering hypothesis, accountable components or downside")
    for section in SCOPE:
        row = plan.get("metrics", {}).get(section, {})
        for k in ("mechanism", "measure", "acceptance", "missing"):
            if not isinstance(row.get(k), str) or not row[k].strip():
                raise ValueError(f"{section} requires {k}")
    for key in ("sources", "tests"):
        if not plan.get(key):
            raise ValueError(f"No {key} attached")
        for filename in plan[key]:
            target = (root / filename).resolve()
            if not target.is_relative_to(root) or not target.is_file():
                raise ValueError(f"Missing {key} path {filename}")
    return plan


def read_capture(path, commit):
    raw = Path(path).read_bytes()
    lines = raw.decode("utf-8-sig").splitlines()
    tags = [re.match(r"^\s*Build:\s+(\S+)\s*\|\s*Tag:\s*([^@\s]+)@([0-9a-f]{7,40})\b", x) for x in lines]
    tags = [x for x in tags if x]
    if len(tags) != 1 or tags[0][1] != tags[0][2] or not re.fullmatch("[0-9a-f]{40}", commit) or not commit.startswith(tags[0][3]):
        raise ValueError("Need one capture with a matching unambiguous build tag and full commit")
    result = dict(build=tags[0][1], commit=commit, sha256=hashlib.sha256(raw).hexdigest(),
                  lanes={}, sources={}, legs=[], measured={}, evidence="phone summary only")
    measured = result["measured"]

    def put(k, val, line):
        if k in measured:
            raise ValueError(f"Repeated metric {k} at line {line}")
        measured[k] = {"value": val, "line": line}

    for i, line in enumerate(lines, 1):
        if "heardToDecision9075{ALL " in line:
            for m in re.finditer(r"(ALL |[A-Z_]+\{)n=(\d+) within5s=(\d+)% p50=(\S+) p90=(\S+) never=(\d+) waitingPast5s=(\d+)", line):
                k = m[1].rstrip(" {")
                if k in result["sources"]:
                    raise ValueError("Repeated decision population")
                result["sources"][k] = dict(heard=int(m[2]), within5_pct=int(m[3]), p50=m[4], p90=m[5],
                                             never=int(m[6]), waiting_past5=int(m[7]), line=i)
        m = re.search(r'heardUnder10s9508\{n=(\d+) within10s=(\d+%|-) passed=(\d+) failed=(\d+) '
                      r'lateDecided=(\d+) never=(\d+) waitingPast10s=(\d+) pendingUnder10s=(\d+) '
                      r'overflowUnknown=(\d+) target=each<10s scope=retained_decisions_plus_all_waiting\}', line)
        if m:
            values = dict(zip(("population", "passed", "failed", "late_decided", "never", "waiting_past10",
                               "pending_under10", "overflow_unknown"),
                              [int(m[n]) for n in (1, 3, 4, 5, 6, 7, 8, 9)]))
            if (values["passed"] + values["failed"] + values["pending_under10"] != values["population"] or
                    values["late_decided"] + values["never"] + values["waiting_past10"] != values["failed"]):
                raise ValueError("Inconsistent strict-under-ten-second population")
            values.update(strict_less_than_ms=10000, scope="retained decisions plus all waiting",
                          status=("FAILED" if values["failed"] else "UNPROVEN" if
                                  values["pending_under10"] or values["overflow_unknown"] or not values["population"]
                                  else "OBSERVED_RETAINED_DECISIONS_PASSED"))
            put("heard_under10", values, i)
        m = re.search(r'heardRetry9533\{handoffs=(\d+) first=(\d+) retry=(\d+) '
                      r'fullPass=(\d+) noFullPass=(\d+) inFlight=(\d+) '
                      r'(?:fallbackCap9640=(\d+) fallbackFromHeardMs=(\d+) minAfterFirstMs=(\d+) )?'
                      r'scope=original_heard_episode\}', line)
        if m:
            values = dict(zip(("handoffs", "first", "retry", "full_pass", "no_full_pass", "in_flight"),
                              map(int, m.groups()[:6])))
            if (values["first"] + values["retry"] != values["handoffs"] or
                    values["full_pass"] + values["no_full_pass"] + values["in_flight"] != values["handoffs"]):
                raise ValueError("Inconsistent heard retry population")
            if m[7] is not None:
                values.update(fallback_cap=int(m[7]), fallback_from_heard_ms=int(m[8]), min_after_first_ms=int(m[9]))
                if (values["fallback_cap"] != 1 or values["retry"] > values["first"] or
                        values["fallback_from_heard_ms"] not in range(1, 10_000) or
                        values["min_after_first_ms"] not in range(1, values["fallback_from_heard_ms"] + 1)):
                    raise ValueError("Inconsistent bounded heard fallback")
            values["scope"] = "original heard episode"
            put("heard_retry", values, i)
        if "liveFill9080{" in line:
            m = re.search(r'heard (\d+) .*?decided (\d+) ', line)
            if m:
                put("heard", int(m[1]), i)
                put("decided", int(m[2]), i)
            m = re.search(r'liveFill9080\{n=(\d+) decision->fill p50=(\S+) p90=(\S+) heard->fill p50=(\S+) p90=(\S+) untimed=(\d+)', line)
            if m:
                put("live_fills", int(m[1]), i)
                put("untimed_fills", int(m[6]), i)
                for k, x in zip(("decision_fill_p50", "decision_fill_p90", "heard_fill_p50", "heard_fill_p90"), m.groups()[1:5]):
                    put(k, x, i)
        if "exec5s9115{" in line:
            for m in re.finditer(r'(BUY|SELL)\{n=(\d+) within5s=(\d+) p50=(\S+) p90=(\S+)', line):
                put(m[1].lower()+"_execution_window", dict(n=int(m[2]), within5=int(m[3]), p50=m[4], p90=m[5]), i)
            m = re.search(r'unfilledBuyLegs9201=(\d+)', line)
            if m:
                put("unfilled_buy_legs", int(m[1]), i)
        m = re.match(r'\s*([A-Z0-9_]+) runtimeAlive=\w+ .*candidateN=', line)
        if m:
            if m[1] in result["lanes"]:
                raise ValueError("A repeated lane section needs separate windows")
            result["lanes"][m[1]] = {k:int(v) for k,v in re.findall(r'\b(candidateN|qualifiedN|fdgReachedN|fdgAllowN|ticketN|execN|positionOpenedN)=(\d+)', line)}
            result["lanes"][m[1]]["line"] = i
        m = re.match(r'\s*(BUY|SELL) .*?decided->call ([\d.]+)s call->send ([\d.]+)s send->confirmed ([\d.]+)s .*?total ([\d.]+)s .*?mint=([1-9A-HJ-NP-Za-km-z]{32,44}) confirmMs=(\d+)',line)
        if m:
            result["legs"].append(dict(side=m[1], mint=m[6], confirm_ms=int(m[7]), line=i,
                                       call_s=float(m[2]), route_s=float(m[3]), confirmation_s=float(m[4]), total_s=float(m[5])))
        for k, pattern, cast in (
            ("lane_election_p90_ms",r'LANE_ELECTION_9361\{n=\d+ p50=\d+ms p90=(\d+)ms',int),
            ("gc_blocked_pct",r'gc9246\[blockedSinceStart=(\d+)%',int),
            ("allocation_mb_min",r'gc9246\[.*?allocSinceStart=(\d+)MB/min',int),
            ("today_all_net_sol",r'money9037 today .*?\) net=([-+\d.]+) SOL',str),
            ("today_manual_closes",r'money9037 today .*?finalizedByExit9490\{manual=(\d+)',int),
            ("today_auto_25_200",r'money9037 today .*?eligibleNonManual=finalized9483\{[^}]*wins25to200Inclusive=(\d+)',int),
            ("today_auto_over_200",r'money9037 today .*?eligibleNonManual=finalized9483\{[^}]*winsAbove200=(\d+)',int),
            ("oracle_tier",r'Oracle edge proof .*?liveTier7807=(\w+)',str),
            ("oracle_position_grades",r'Oracle edge proof .*?positionGraded7809=(\d+)',int),
            ("cortex_stamped",r'laneBrainVotes8366\[used=\d+ \(stamped=(\d+)\)',int),
            ("cortex_cold",r'laneBrainVotes8366\[.*?cold=(\d+)',int),
            ("cross_talk_matched",r'crossTalkLots\[bound=\d+ matched=(\d+)',int),
            ("cross_talk_learned",r'crossTalkLots\[.*?learned=(\d+)',int)):
            m = re.search(pattern, line)
            if m and k not in measured:
                put(k, cast(m[1]), i)
    result["unavailable"] = ["net equity adjusted for deposits, withdrawals and open inventory",
                             "whole-position automatic net by entry cohort", "attainable peak capture", "matched counterfactual"]
    return result


def report(plan, head, baseline=None, candidate=None):
    if baseline and candidate and (baseline["sha256"] == candidate["sha256"] or baseline["commit"] == candidate["commit"]):
        raise ValueError("Cannot compare a build to itself")
    if candidate and (candidate["commit"] != head or candidate["build"] != plan["version"]):
        raise ValueError("Candidate must match the release and commit")
    return dict(reference_is_code_baseline=baseline["commit"] == plan["baseline"] if baseline else None,
                spec=plan, candidate_commit=head, baseline_capture=baseline, candidate_capture=candidate,
                conclusion="UNPROVEN", metric_status={k: "needs matched evidence" for k in SCOPE},
                interpretation="Capture windows are independent. Do not add funnels or use daily closed cash as equity. Unseen fields are unknown.")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--reference", nargs=2, metavar=("CAPTURE", "SHA"))
    p.add_argument("--candidate", metavar="CAPTURE")
    p.add_argument("--replays", nargs=2, metavar=("BEFORE_JSONL","AFTER_JSONL"))
    p.add_argument("--release-check", action="store_true")
    p.add_argument("--out", type=Path)
    a = p.parse_args()
    version = (ROOT / "AATE_VERSION").read_text().strip()
    if version != (ROOT/"lifecycle_apk/AATE_VERSION").read_text().strip():
        raise ValueError("Release markers disagree")
    plan = check(json.loads(SPEC.read_text()), version)
    head = subprocess.check_output(["git","rev-parse","HEAD"], cwd=ROOT,text=True).strip()
    if a.release_check:
        parent = subprocess.check_output(["git","rev-parse","HEAD^1"], cwd=ROOT,text=True).strip()
        if parent != plan["baseline"]:
            raise ValueError("Update build-evidence.json for the actual parent and repeat the comparison")
        from no_regression import release_scope, source_stamp
        release_scope(plan, *source_stamp(parent))
    base = read_capture(*a.reference) if a.reference else None
    after = read_capture(a.candidate, head) if a.candidate else None
    data = report(plan, head, base, after)
    if a.replays:
        data["replay"] = paired(*a.replays, plan["baseline"], head)
        if a.release_check:
            from no_regression import strict_pairs
            strict_pairs(data["replay"])
        print("Replayed stage transitions", data["replay"]["receipts"])
    if a.out:
        a.out.write_text(json.dumps(data, ensure_ascii=False, indent=2, allow_nan=False)+"\n")
    print(f"AATE {version} {head} against {plan['baseline']}: specification present. Trading results {data['conclusion']}.")
    for k in SCOPE:
        print(k, plan["metrics"][k]["measure"])


if __name__ == "__main__":
    main()
