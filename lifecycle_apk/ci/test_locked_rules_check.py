#!/usr/bin/env python3
"""V5.0.9254 — the locked-rules check catches what it is for: a gone line, a lowered floor, a deleted rule, an
unrecorded change."""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from locked_rules_check import against_base, check_rule  # noqa: E402

DM = "## 1. Section one\n## 2. Section two\n"
SRC = {"a.kt": "const val MAX = 12\nfun keep() = 1\n"}


def rule(**kw):
    r = {"id": "R", "rule": "r", "owner": "o", "evidence": "e", "datamap": "## 1. Section one",
         "checks": [{"file": "a.kt", "contains": "fun keep() = 1"}, {"file": "a.kt", "number": "const val MAX = (\\d+)", "min": 12}],
         "history": [{"version": "1", "change": "locked", "datamap": "## 1. Section one", "approval": "yes"}]}
    r.update(kw)
    return r


def main():
    read = SRC.get
    assert check_rule(rule(), DM, read) == []
    assert any("pinned line gone" in e for e in check_rule(rule(), DM, {"a.kt": "const val MAX = 12\n"}.get))
    assert any("under its locked floor" in e for e in check_rule(rule(), DM, {"a.kt": "const val MAX = 3\nfun keep() = 1\n"}.get))
    assert any("DATA_MAP section not found" in e for e in check_rule(rule(datamap="## 9. Gone"), DM, read))
    for prefix in ["// ", "/* /* retired */ ", "val a = 1 // "]:
        assert check_rule(rule(), DM, {"a.kt": "const val MAX = 12\n" + prefix + "fun keep() = 1 */"}.get)
    assert check_rule(rule(), DM, {"a.kt": "// const val MAX = 12\nconst val MAX = 2\nfun keep() = 1"}.get)
    assert not check_rule(rule(), DM, {"a.kt": 'val url = "https://x/*"; ' + SRC["a.kt"]}.get)
    # V5.0.9903 — a forbidden line in live code fails; the same text in a comment does not; a raised ceiling fails.
    gone = rule(checks=[{"file": "a.kt", "contains": "fun keep() = 1"}, {"file": "a.kt", "absent": "fun old() = 2"}])
    assert check_rule(gone, DM, read) == []
    assert any("removed line is back" in e for e in check_rule(gone, DM, {"a.kt": SRC["a.kt"] + "fun old() = 2\n"}.get))
    assert check_rule(gone, DM, {"a.kt": SRC["a.kt"] + "// fun old() = 2\n"}.get) == []
    capped = rule(checks=[{"file": "a.kt", "number": "const val MAX = ([0-9_]+)", "max": 12}])
    assert check_rule(capped, DM, read) == []
    assert any("over its locked ceiling" in e for e in check_rule(capped, DM, {"a.kt": "const val MAX = 4_096\n"}.get))
    base = {"rules": [rule()]}
    assert against_base({"rules": [rule()]}, base, DM) == []
    assert any("deleted" in e for e in against_base({"rules": []}, base, DM))
    weakened = rule(checks=[{"file": "a.kt", "contains": "fun keep() = 1"}])
    assert any("without a new history entry" in e for e in against_base({"rules": [weakened]}, base, DM))
    recorded = rule(checks=weakened["checks"], history=rule()["history"] + [{"version": "2", "change": "c", "datamap": "## 2. Section two", "approval": "owner said so"}])
    assert against_base({"rules": [recorded]}, base, DM) == []
    unapproved = rule(checks=weakened["checks"], history=rule()["history"] + [{"version": "2", "change": "c", "datamap": "## 2. Section two", "approval": ""}])
    assert any("no owner approval" in e for e in against_base({"rules": [unapproved]}, base, DM))
    print("test_locked_rules_check: ok")


if __name__ == "__main__":
    main()
