# AATE 5.0.9535 dead-code guard integrity repair

Immediate baseline: `c6375b5cea4b6d18659fc7fb5b59c8fb4e9517e6` (rejected 5.0.9534 build). Production tree baseline: `1c1a2d5683440e4086f8f5416a41df2e5ccb60f9`, already verified byte-identical between host and remote. Date: 15 December 2026, Brisbane.

## Reproduced failure

9534 correctly restored the exact 9533 production bytes after a truncated transfer. Its build then failed before Android compilation in `New dead-code guard`. The guard requested a zero-context Git diff against the corrupted 9533 parent and asked `subprocess` to decode that diff as UTF-8 text. Binary corruption in the truncated parent raised `UnicodeDecodeError`, so the step failed without a declaration result. This is an actual release-gate failure. 9534 is rejected even though its production tree is exact and its host controls passed.

## Change and causal prediction

9535 keeps the exact 9534 production tree. The guard now captures Git diff bytes, decodes UTF-8 explicitly and distinguishes an unavailable shallow base from corrupt source bytes. A corrupt diff fails closed with a named transfer/source-integrity error. A valid diff continues through the existing declaration and external-reference audit. The workflow runs four guard-integrity unit cases before applying the guard to the candidate diff.

The prediction is narrow: the same corrupted-parent fixture moves from an unclassified Python decode crash to a deterministic fail-closed diagnostic; a valid current-parent diff remains fully audited. No exemption is added, no finding is suppressed and no production protection, financial authority, wallet, live mode, risk, limit, size, route, stop or floor changes.

## Acceptance and limits

Require the committed guard tests, current-parent build evidence, all retained source/host controls, Android required and historical XML, exact runtime accounting/currentness, screens, restart, memory/GC, signing, predecessor upgrade, runtime dependency, release gate and accepted artifact. A successful build is not trading achievement. Automated 25–200% winners, larger runners, strict timing and positive reconciled after-cost equity remain unproven.
