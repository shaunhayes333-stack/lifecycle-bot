"""Release scope and strict paired evidence checks. Fail closed on lost or incomparable observations."""
from pathlib import Path
import hashlib
import math
import subprocess

ROOT = Path(__file__).resolve().parents[1]
BASE = "lifecycle_apk/app/src/main/"
SUITE = ("lifecycle_apk/ci/EntryReplay9529.kt.inc", "lifecycle_apk/ci/entry_guard_9529.py",
         "lifecycle_apk/ci/test_spent_move_9527.py","tools/no_regression.py","tools/test_no_regression.py",
         "tools/build_evidence.py","tools/paired_evidence.py","lifecycle_apk/ci/cortex-jvm/run.sh")
EXPECTED = "bbab0854f9dc794516c8a13bb2800a6c15cbf8a198814d99631b040c32ea58db"


def source_stamp(parent, tree='HEAD'):
    # Read committed bytes. A plan from a different production change cannot be reused.
    def git(*args):
        return subprocess.check_output(["git",*args],cwd=ROOT)
    files = sorted(x for x in git("diff","--no-renames","--name-only","-z",parent,tree,"--",BASE).decode().split("\0") if x)
    digest = hashlib.sha256((parent+"\n").encode())
    for path in sorted(set(files) | set(SUITE)):
        digest.update(path.encode()+b"\0"+git("ls-tree","-z",tree,"--",path))
    return files, digest.hexdigest()


def release_scope(plan, changed, stamp):
    guard = plan.get("non_regression",{})
    if guard.get("tested_change") != stamp or guard.get("controls_sha256") != EXPECTED:
        raise ValueError("No current regression receipt for this parent, production scope and test harness")
    if guard.get("phone_status") not in ("unproven","failed","matched"):
        raise ValueError("Missing phone outcome status")
    if guard["phone_status"] == "failed":
        raise ValueError("Reported candidate regression blocks the release")
    if guard["phone_status"] == "matched":
        raise ValueError("Matched phone claims require independent verification outside the source gate")
    if set(guard.get("coverage",{})) != set(changed):
        raise ValueError("Every changed production path needs explicit regression coverage")
    for path in changed:
        test = guard["coverage"][path]
        if not test or test not in plan["tests"] or not (ROOT/test).is_file():
            raise ValueError("Uncovered changed production path "+path)
    if guard.get("unexplained_changes") != []:
        raise ValueError("Unresolved regression in submitted comparison")
    if guard.get("controls") != 144 or guard.get("historical_failure_flips") != 36:
        raise ValueError("Missing reference or known-bad control cases")
    if not set(SUITE).issubset(set(plan["tests"])):
        raise ValueError("Missing mandatory replay files")


def strict_pairs(result):
    if result["excluded"] or not result["paired"]:
        raise ValueError("Missing, mismatched or mixed replay identities")
    for row in result["paired"]:
        for stage,(old,new) in row["reached"].items():
            if old and not new:
                raise ValueError("Lost stage "+stage)
        for name,(old,new,delta) in row["timing_ms"].items():
            if old is not None and (new is None or delta>0):
                raise ValueError("Slower or incomplete "+name)
            if name == "decision_buy" and new is not None and new>=5000:
                raise ValueError("Five-second decision-to-landing target missed")
            if new is not None and new>=10000:
                raise ValueError("Ten-second ceiling missed "+name)
        if not all(row["reached"][k][1] for k in ("heard","fdg")):
            raise ValueError("Unknown decision")
        if row["reached"]["ticket"][1] and not row["reached"]["confirmed"][1]:
            raise ValueError("Unfilled ticket")
        before,after=row["net_after_cost_sol"]
        if any(row["reached"]["confirmed"]):
            if after is None or not math.isfinite(after) or (row["reached"]["confirmed"][0] and before is None):
                raise ValueError("Unreconciled cash")
            if after < (0.0 if before is None else before):
                raise ValueError("Automatic net cash regressed")
