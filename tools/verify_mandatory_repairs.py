#!/usr/bin/env python3
"""The owner's 45 mandatory repairs (engineering/mandatory-repairs.json), checked against the repository.

  python3 tools/verify_mandatory_repairs.py             every build: the register is whole and claims nothing it cannot show
  python3 tools/verify_mandatory_repairs.py --release   final acceptance: also fails while any repair is not VERIFIED
  --base REF          also fails when a repair id, a regression test or an acceptance record was dropped since REF
  --results DIR       JUnit XML of this commit: every named Kotlin test of a VERIFIED repair must be in it and pass
"""
import argparse, json, pathlib, subprocess, sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
REGISTER = "engineering/mandatory-repairs.json"
IDS = [f"R{i:03d}" for i in range(1, 46)]
STATUSES = {"OPEN", "IN_PROGRESS", "IMPLEMENTED", "VERIFIED", "BLOCKED"}
LISTS = ("affected_files", "implementation_commits", "regression_tests", "acceptance_evidence", "remaining_blockers")
KINDS = {"test_run", "replay", "device_report"}
DOCS = (".md", ".txt", ".json")


def git(root, *args):
    return subprocess.run(["git", "-C", str(root), *args], capture_output=True, text=True)


def results(folder):
    """class name -> passed, from JUnit XML."""
    out = {}
    for f in pathlib.Path(folder).rglob("*.xml"):
        for case in ET.parse(f).getroot().iter("testcase"):
            name = case.get("classname", "").rsplit(".", 1)[-1]
            bad = any(case.find(t) is not None for t in ("failure", "error", "skipped"))
            out[name] = out.get(name, True) and not bad
    return out


def check(data, root=ROOT, release=False, base=None, passed=None):
    errs = []
    rows = data.get("repairs", [])
    ids = [r.get("id") for r in rows]
    errs += [f"{i}: missing from the register" for i in IDS if i not in ids]
    errs += [f"{i}: listed twice" for i in sorted({i for i in ids if ids.count(i) > 1})]
    errs += [f"{i}: unknown id" for i in ids if i not in IDS]
    for r in rows:
        i, s = r.get("id"), r.get("status")
        bad = lambda why: errs.append(f"{i}: {why}")
        if s not in STATUSES:
            bad(f"status {s!r}"); continue
        gone = [k for k in LISTS if not isinstance(r.get(k), list)]
        if gone:
            bad("not a list: " + ", ".join(gone)); continue
        for f in r["affected_files"] + r["regression_tests"]:
            if not (root / f).is_file():
                bad(f"{f} does not exist")
        if s == "BLOCKED" and not r["remaining_blockers"]:
            bad("BLOCKED without its blocker")
        if release and s != "VERIFIED":
            bad(f"{s}, not VERIFIED")
        if s not in ("IMPLEMENTED", "VERIFIED"):
            continue
        for k in ("root_cause", "affected_files", "implementation_commits", "regression_tests"):
            if not r.get(k):
                bad(f"{s} without {k}")
        if r["affected_files"] and all(f.endswith(DOCS) for f in r["affected_files"]):
            bad(f"{s} on documents alone")
        touched = set()
        for c in r["implementation_commits"]:
            if git(root, "merge-base", "--is-ancestor", c, "HEAD").returncode:
                bad(f"commit {c} is not in this history")
            else:
                touched |= set(git(root, "show", "--format=", "--name-only", c).stdout.split("\n"))
        if r["implementation_commits"] and not touched & {f for f in r["affected_files"] if not f.endswith(DOCS)}:
            bad("its commits change none of its source files")
        if s != "VERIFIED":
            continue
        if r["remaining_blockers"]:
            bad("VERIFIED with blockers left")
        ev = r["acceptance_evidence"]
        if not ev or any(not isinstance(e, dict) or e.get("kind") not in KINDS or not e.get("before") or not e.get("after")
                         or not e.get("commit") for e in ev):
            bad("VERIFIED needs evidence with kind, before, after and commit")
        else:
            for e in ev:
                if any(git(root, "merge-base", "--is-ancestor", c, e["commit"]).returncode for c in r["implementation_commits"]):
                    bad(f"evidence at {e['commit']} predates its implementation")
        if passed is not None:
            for t in r["regression_tests"]:
                if t.endswith(".kt") and not passed.get(pathlib.Path(t).stem, False):
                    bad(f"{t} did not pass")
    if base:
        now = {r.get("id"): r for r in rows}
        for old in base.get("repairs", []):
            new = now.get(old["id"])
            if new is None:
                continue
            for k in ("regression_tests", "acceptance_evidence"):
                if any(x not in new.get(k, []) for x in old.get(k, [])):
                    errs.append(f"{old['id']}: {k} dropped since the base")
    return errs


def main(argv=None):
    a = argparse.ArgumentParser(); a.add_argument("--release", action="store_true"); a.add_argument("--base"); a.add_argument("--results")
    a = a.parse_args(argv)
    data = json.loads((ROOT / REGISTER).read_text())
    base = None
    if a.base:
        got = git(ROOT, "show", f"{a.base}:{REGISTER}")
        base = json.loads(got.stdout) if got.returncode == 0 else None
    errs = check(data, release=a.release, base=base, passed=results(a.results) if a.results else None)
    n = {s: sum(r.get("status") == s for r in data["repairs"]) for s in sorted(STATUSES)}
    print("mandatory repairs: " + " ".join(f"{k}={v}" for k, v in n.items()))
    for e in errs:
        print("FAIL " + e)
    return 1 if errs else 0


if __name__ == "__main__":
    sys.exit(main())
