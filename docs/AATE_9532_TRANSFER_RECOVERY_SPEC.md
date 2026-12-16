# AATE 5.0.9532 exact-tree transfer recovery

Immediate release parent: `59966ff257d0025e9ae540537a767b921d1ec2c3` (rejected 5.0.9531 transfer). Measured behavior baseline: `682c21dfc8e430e330f744edb00726e5b224356b` (5.0.9530). Date: 15 December 2026, Brisbane.

Post-publish tree verification found that the connector truncated the 1,480,382-byte `GoldenTapeRegressionTest.kt` while every production file transferred intact. The first 9531 workflow is invalid and cannot establish compilation, tests or release acceptance.

9532 restores the exact GoldenTape blob from 9530, whose assertions remain applicable. Production retains 9531's bounded 60-second history boundary and receipt-driven paired-key cleanup. A source-history comment names the rejected 9530 five-second literal so the unchanged historical scan retains its meaning. No trade, wallet, risk, limit, mode, sizing, safety, stop, floor, route or learning authority changes.

Acceptance requires byte-for-byte remote tree verification, required and complete XML suites, signing, predecessor upgrade, runtime max-history accounting, screens, restart, release gate and accepted artifact. The 9530 measured comparison and every missing proof in `AATE_9531_HISTORY_COHORT_SPEC.md` remain controlling. A corrected transfer or green build is not trading achievement.
