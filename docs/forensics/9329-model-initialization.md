# Decision callers do not wait for model initialization — N91

## Confirmed source boundary

The existing `EdgeModel8537.ensureLoaded` synchronously read the binary, replayed an incompatible/missing model's dataset and seeded seen-label authority while holding the model monitor. `SpecialistBrainBridge7542` reaches it through `quietVerdicts8869`; admission and label snapshots also call the same owner. A decision caller could therefore wait for the complete initialization. The new diagnostic's NATIVE_CORE boundary is broader than this method, so its 48.298-second p90 is not attributed exclusively to this path.

## Repair

The existing IO worker receives one immutable, atomically claimed load attempt. Cold verdict readers return unavailable without acquiring the loading model monitor. A rejected unstarted submission releases its claim; a queued-then-thrown task becomes inert; an already-started task keeps its claim until completion.

Snapshots retain the original full mint, lane, raw feature vector, admitted flag, supplied decision time, horizon, stop and label recipes. The existing prediction path skips only the unavailable ridge read. Independently ready tree, cell and LLM voters are still read and the Mind voter vector is frozen on the original snapshot call. An independently ready voter can retain its contemporaneous prediction and model key; an unavailable ridge does not gain authority. No later restore or label delivery recomputes those frozen voters.

Learning and synchronous saves execute the existing initializer inline before model mutation. They never wait on an initialization job queued behind themselves on the same single IO worker. Labels stay on their original caller, preserving LabelSight and other caller-local evidence, ordering and append behavior. The original decoder, replay filters, seen seeding, numerical thresholds, model format and solve cadence are unchanged.

## Actual-owner controls

The complete production EdgeModel and Mind owners were compiled with Kotlin 1.9.24, together with the actual frozen target, label-recipe and LabelSight owners. Platform/provider boundaries use explicit host adapters. All **11** methods in `Aate9329EdgeModelLoadingTest` passed; JUnit reported **0.565 seconds**. This is a focused host result, not Android or phone timing.

The held-loader control deliberately keeps the actual initialization monitor occupied. The repaired decision returned in **0 ms at millisecond resolution** while that latch remained held. Restoring only the legacy synchronous dispatch policy in the same actual-owner harness made the control fail: the reader waited **1,033 ms**, until test cleanup released the loader. This is a controlled source-semantic counterexample; it is not represented as a complete frozen historical APK run or a measured phone improvement.

The controls also cover concurrent readers, rejected and ambiguously submitted jobs, learning versus active restore, learning/saving ahead of a queued load on the same IO worker, unchanged binary/statistics and negative evidence, full dataset replay/seen seeding, explicit failed-cold fallback, original snapshot round-trip and independently ready Mind voter consumption with lane isolation.

Verified production source SHA-256: `e73d4b15bd3b410e9fd6c2c4662cfa7e84ebe4867c26645eb9c28997af63090d`.

Verified test source SHA-256: `7cc95d7ca2a36848fdf3a2018282ed4db7081238538bcc438deb13712be8defb`.

## Preserved limits and release requirement

The existing prediction-cache clock is unchanged; this repair does not establish historical replay-time model or cache causality. The existing failed-read policy atomically clears to a labeled FAILED_COLD model; a later ordinary learning/save can still replace a failed file. That persistence policy is not claimed repaired here. The existing absent-application-storage boundary also remains; production application context is assigned before service startup, while host/test calls can lack it.

Exact combined Android regression, unchanged original runtime/restart observers and signed release acceptance remain required. Owner-phone early entries, profitable net exits, complete waiting-population decisions and chain landings inside five seconds require their own attributed measurements. Neither this concurrency control nor a source gate establishes those trading outcomes.
