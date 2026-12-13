# Evaluating trading changes

Ground claims about discovery, entry timing, runner capture and exits in individual token histories. Match the full asset ID, owning lane, setup, decision time and live position ID where available. Trace each re-entry separately and reconcile partial sells against the original position. State which observations were available at the decision, which were only observed later, and where evidence is missing. A lane total, score or simulated return cannot establish that a particular live trade improved.

## Owner's continuing audit target

For AATE work, read `memory/AATE_ROLLING_AUDIT.md` and its linked full audit register. The owner requires this to remain an active rolling target until all items have evidence of completion. Carry unresolved items forward; do not close them on a source fix or green build alone. Per-mint provenance supports valid learning across compatible tokens and does not impose a previous-win prerequisite on a new mint.

## Owner's build evidence rule

For every main build, read docs/BUILD_EVIDENCE.md. Update docs/build-evidence.json for the actual parent SHA, version, engineering hypothesis, changed authorities, test paths, regression risks and all seven outcomes. Run python3 tools/build_evidence.py and the tests. After committing run python3 tools/build_evidence.py --release-check. Refresh after rebasing. Report before and after by token and lot. Distinguish source changes, controlled tests, replay and live results. Preserve missing evidence explicitly. Keep private evidence outside Git. Continue the rolling audit of data origin and timing across every brain, hunter, oracle, cross-talk, V3/V4, FDG and execution path.
