#!/usr/bin/env python3
"""V5.0.9254 — AATE's locked rules (ci/locked_rules.json, docs/LOCKED_RULES.md).

Owner, 4 Dec 18:33: "lock in things as rules and standards as you go ... theres been too many attempts at improvements
that have ended up as regressions". Fails the build when:
  1. a pinned source line of a locked rule is gone (`contains`), or a pinned number is under its floor (`number` + `min`);
  2. a rule's `datamap` section (its measured evidence) is missing from docs/DATA_MAP.md;
  3. compared with the base commit (argv[1], default HEAD~1): a rule was deleted, or a rule's checks changed without a new
     `history` entry whose `datamap` section exists and whose `approval` quotes the owner.
Run from lifecycle_apk/: python3 ci/locked_rules_check.py [BASE_REF]
"""
import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
APK = os.path.dirname(HERE)
MANIFEST = os.path.join(HERE, "locked_rules.json")
DATA_MAP = os.path.join(APK, "..", "docs", "DATA_MAP.md")


# Keep string literals (several rules explicitly pin reason strings), but never
# count retired code in line or nested block comments as a live source match.
_TOKEN = re.compile(r'//|/\*|"""|"(?:[^"\\\n]|\\.)*"|\'(?:[^\'\\\n]|\\.)\'')
_BLOCK = re.compile(r'/\*|\*/')


def kotlin_source(text):
    out = []
    pos = start = 0
    while (token := _TOKEN.search(text, pos)):
        kind = token.group()
        pos = token.end()
        if kind == '"""':
            end = text.find('"""', pos)
            pos = len(text) if end < 0 else end + 3
            continue
        if kind not in ('//', '/*'):
            continue
        out.append(text[start:token.start()])
        if kind == '//':
            end = text.find('\n', pos)
            pos = len(text) if end < 0 else end
        else:
            depth = 1
            while depth:
                part = _BLOCK.search(text, pos)
                if part is None:
                    pos = len(text)
                    break
                pos = part.end()
                depth += 1 if part.group() == '/*' else -1
        out.append(' ')
        start = pos
    return ''.join(out) + text[start:]


def check_rule(rule, data_map, read):
    errs = []
    rid = rule.get("id", "?")
    for key in ("id", "rule", "owner", "evidence", "datamap", "checks", "history"):
        if not rule.get(key):
            errs.append(f"{rid}: missing '{key}'")
    if rule.get("datamap") and rule["datamap"] not in data_map:
        errs.append(f"{rid}: DATA_MAP section not found: {rule['datamap']}")
    for c in rule.get("checks", []):
        text = read(c.get("file", ""))
        if text is None:
            errs.append(f"{rid}: file not found: {c.get('file')}")
            continue
        raw = text
        pin = c.get("contains", "")
        if c["file"].endswith((".kt", ".kts")):
            text = kotlin_source(raw)
            pin = kotlin_source(pin).rstrip()
        # Preserve exact annotations where a rule includes one. Require live code as well.
        if "contains" in c and (c["contains"] not in raw or not pin or pin not in text):
            errs.append(f"{rid}: pinned line gone from {c['file']}: {c['contains']}")
        # V5.0.9903 — a check can also forbid a line in live code (an old Kotlin path coming back beside its replacement).
        if "absent" in c:
            gone = kotlin_source(c["absent"]).rstrip() if c["file"].endswith((".kt", ".kts")) else c["absent"]
            if not gone or gone in text:
                errs.append(f"{rid}: a removed line is back in {c['file']}: {c['absent']}")
        if "number" in c:
            m = re.search(c["number"], text)
            if not m:
                errs.append(f"{rid}: pinned number not found in {c['file']}: {c['number']}")
            else:
                v = float(m.group(1).replace("_", ""))
                # V5.0.9903 — a floor ("min"), a ceiling ("max") or both: a memory bound cannot be raised silently.
                if "min" in c and v < float(c["min"]):
                    errs.append(f"{rid}: {c['file']} {m.group(0)} is under its locked floor {c['min']}")
                if "max" in c and v > float(c["max"]):
                    errs.append(f"{rid}: {c['file']} {m.group(0)} is over its locked ceiling {c['max']}")
    return errs


def against_base(now, base, data_map):
    errs = []
    base_rules = {r["id"]: r for r in base.get("rules", [])}
    now_rules = {r["id"]: r for r in now.get("rules", [])}
    for rid, old in base_rules.items():
        new = now_rules.get(rid)
        if new is None:
            errs.append(f"{rid}: a locked rule was deleted (rules are superseded with a history entry, never removed)")
            continue
        if new.get("checks") != old.get("checks") or new.get("rule") != old.get("rule"):
            hist_old, hist_new = old.get("history", []), new.get("history", [])
            if len(hist_new) <= len(hist_old) or hist_new[: len(hist_old)] != hist_old:
                errs.append(f"{rid}: checks or wording changed without a new history entry")
                continue
            last = hist_new[-1]
            if not last.get("datamap") or last["datamap"] not in data_map:
                errs.append(f"{rid}: the change's history entry cites no DATA_MAP section with its backtest")
            if not last.get("approval"):
                errs.append(f"{rid}: the change's history entry carries no owner approval")
    return errs


def git_show(ref, path):
    try:
        return subprocess.run(["git", "show", f"{ref}:{path}"], cwd=APK, capture_output=True, text=True, check=True).stdout
    except Exception:
        return None


def main():
    base_ref = sys.argv[1] if len(sys.argv) > 1 else "HEAD~1"
    with open(MANIFEST) as f:
        now = json.load(f)
    with open(DATA_MAP) as f:
        data_map = f.read()

    def read(rel):
        p = os.path.join(APK, rel)
        if not os.path.isfile(p):
            return None
        with open(p, encoding="utf-8") as f:
            return f.read()

    errs = []
    ids = [r.get("id") for r in now.get("rules", [])]
    if len(ids) != len(set(ids)):
        errs.append("duplicate rule ids")
    for r in now.get("rules", []):
        errs += check_rule(r, data_map, read)
    base_text = git_show(base_ref, "lifecycle_apk/ci/locked_rules.json")
    if base_text:
        errs += against_base(now, json.loads(base_text), data_map)
    for e in errs:
        print("LOCKED RULE BROKEN:", e)
    print(f"locked_rules_check: {len(now.get('rules', []))} rules, {len(errs)} broken (base {base_ref}: {'read' if base_text else 'none'})")
    sys.exit(1 if errs else 0)


if __name__ == "__main__":
    main()
