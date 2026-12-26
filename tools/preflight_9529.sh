#!/usr/bin/env bash
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
[[ -z "$(git status --porcelain)" ]] || { echo 'Commit the candidate locally before preflight' >&2; exit 1; }
[[ "$(git rev-parse HEAD^1)" == "$(git rev-parse origin/main)" ]] || { echo 'Recompare with origin/main' >&2; exit 1; }
python3 tools/build_evidence.py --release-check
python3 lifecycle_apk/ci/test_publication_integrity_9541.py
(cd lifecycle_apk && python3 ci/oversized_method_budget_7809.py)
python3 -m unittest discover -s tools -p 'test_*.py'
(cd lifecycle_apk && python3 ci/test_locked_rules_check.py && python3 ci/locked_rules_check.py HEAD~1)
bash lifecycle_apk/ci/cortex-jvm/run.sh --deps-dir "${CORTEX_JVM_DEPENDENCIES:?set the Kotlin dependencies directory}"
