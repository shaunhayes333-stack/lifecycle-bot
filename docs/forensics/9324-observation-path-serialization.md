# Pending observation path serialization — 5.0.9324

Source parent: `7b8a2a430eab9afa25577add088fc6ac3dd3a87f` (9323).

## Observed owner and bounded change

The rejected 9321 primary report sampled `ForwardReturnLabeler7731.encodePending7735` at 2.1% of top app running stacks and 0.9% of CPU stacks at `String.getChars`; the restarted report sampled the same owner again. This locates checkpoint serialization as work worth inspecting. It does not attribute all of those samples or allocation to the intermediate collections removed here.

`observationState8521` converted every primitive path row to a boxed list, then made a JSON array from that list. It also copied the two recent-path deques before iterating them under their existing owner monitor. The change passes each primitive array to the JSON array constructor and reads the two deques under that same monitor. JSON owns detached copied values. Intermediate boxed lists and container copies disappear; JSON still boxes values into its own storage.

Every field, path point, number, clock, ordering rule, monitor, snapshot selection, pending limit, compressed transport and restore rule remains present. The change does not alter learner authority, prediction targets or economics.

## Verification

- All **17 actual-owner methods** pass against both frozen 9323 and repaired source: eight retained checkpoint methods, five retained frozen-target methods and four new path contracts. These include 6,000-observation restore, corruption rejection and checkpoint-before-acknowledgement behavior.
- Four new methods exercise all four path arrays, exact number bits and ordering, detached JSON ownership after source mutation, actual pending transport and restore, and acquisition of the existing path monitor.
- Complete actual observation JSON output or failure is identical across **403 cases** on the host JSON implementation. Empty rows, signed zero, finite extremes, subnormals, Unicode, escaping and nonfinite values are included.
- An independent reviewer compiled unmodified AOSP JSON implementations from API 26, 30 and 34 source tags with host annotation stubs. Each implementation passed **10,046 constructor controls** and the same **403 complete actual-owner cases** with exact frozen/repaired parity and detached values.
- Android's compact JSON serialization returns null for the nonfinite path fixtures; the Maven host JSON implementation throws. Each implementation retains its own original behavior. The patch does not change either failure surface.

The host harness uses the exact complete production `Obs` declaration and actual encode, observation-state, restore, checkpoint and cleanup methods. External Android preferences/context and unsupported optional-feature ports are explicit adapters. Optional expert, edge and precursor implementations are unchanged source; no claim of a whole Android build is made by this harness.

## Same-input allocation measurement

These measurements include the complete actual observation JSON serialization on the host JVM, over 1,200 iterations per workload. Frozen and repaired output checksums match. They are not phone GC measurements.

| Points per path | Frozen bytes | Repaired bytes | Reduction |
| ---: | ---: | ---: | ---: |
| 0 | 39,034,904 | 39,110,400 | -0.19% |
| 8 | 103,142,400 | 100,646,496 | 2.42% |
| 64 | 544,051,200 | 525,427,200 | 3.42% |
| 256 | 2,095,257,600 | 2,021,337,600 | 3.53% |

The small empty-path difference is retained in the receipt. No reduction is claimed for that workload. The populated-path reductions are a modest source optimization within the larger release batch.

## Evidence and remaining acceptance

[9324-observation-path-serialization.json](9324-observation-path-serialization.json) records source/test hashes, actual test logs, host results, AOSP source URLs/hashes and independent compatibility controls. Source references include the [API 30 JSON array implementation](https://android.googlesource.com/platform/libcore/+/refs/tags/android-11.0.0_r1/json/src/main/java/org/json/JSONArray.java) and [API 34 implementation](https://android.googlesource.com/platform/libcore/+/refs/tags/android-14.0.0_r1/json/src/main/java/org/json/JSONArray.java).

Exact full Android regression, runtime, signed upgrade and accepted-byte gates remain required. Per-token observation preservation and lower device-wide GC or decision latency are separate operational requirements; this source evidence does not close them.
