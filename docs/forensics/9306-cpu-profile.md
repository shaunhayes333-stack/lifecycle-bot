# 9306 isolated ART CPU diagnostic

This branch adds one CPU profile after the heap check to the existing runtime workflow. It
exists to recover joined method stacks from the severe GC/allocation workload;
the earlier report's separate owner and method percentages cannot establish
which owner calls which allocation-heavy method.

The base is `f141fb48e91a007eaad1c4fe04ed587ebb0ee1d8` (5.0.9306). This is a
diagnostic predecessor while subsequent persistence repairs are developed. A
successful diagnostic run does not make 9306 the final clean release.

## Source equivalence and retained checks

The branch changes only CI collection, its tests, and this document. The entire
Android project and version authority are identical to the base:

| Source object | Git object ID at the base and diagnostic branch |
| --- | --- |
| `lifecycle_apk` tree | `fa84c5e8637c2a075dc3106f51080d458ba19d74` |
| `lifecycle_apk/app/src/main` tree | `f7da4123d7e074dd12cc989dfaba6301e9c6a5cb` |
| root `AATE_VERSION` blob | `3f9efb317836617b8d130a4ec3c52242f3ba33c4` |

The collector verifies those objects, an unchanged working Android project, and
the exact SHA-256 of the unchanged runtime script and Python validators. The
device-check shell script contains one diagnostic hook: its actual hash is
recorded, and removing only the exact hook must reconstruct the base script's
bytes and hash. Its placement is also checked. The raw modified shell-script
hash is not described as unchanged.
It records the actual diagnostic commit, debug APK hash, and object/check hashes
in `metadata.json`. The existing workflow builds a **debug APK**; its generated
`BuildConfig.GIT_SHA` identifies the diagnostic commit. This establishes equal
production source, not byte identity with the main release APK.

The existing runtime script, every original device-check command and its order,
execution-spine enforcement, device enforcement, original artifact upload and
release workflow are unchanged. The sole device-script addition is the guarded
post-heap hook. The additional branch trigger applies only to Runtime Smoke Test.
The diagnostic branch does not publish an accepted release APK.

## Collection sequence

After the existing smoke, background, doze, screen, restart and heap-map checks,
and before the separate dashboard-motion test, the collector:

1. Saves the actual emulator's `am help` and checks that sampling profiling is
   advertised. The Android 30 AOSP help specifies
   `am profile start --sampling INTERVAL PROCESS FILE`, with the interval in
   microseconds. Both a process name and PID are supported. The collector uses
   the exact existing PID and a unique owned output path.
2. Reads the PID, `/proc/PID/stat`, `/proc/uptime` and device `getconf CLK_TCK`.
   The process stat is read through `run-as` for the existing debug app's own UID;
   a refusal does not trigger a retry with broader privileges.
   The process start ticks identify the process and calculate its age without
   assuming a clock scale. It refuses capture if that identity/scale cannot be
   established.
3. If the process is younger than three minutes, waits once for at most 60
   seconds. It records the actual process age and explicitly flags a sample
   that remains younger than three minutes. A process replacement during this
   wait is a failed diagnostic, not a reason to restart or retarget the app.
4. Runs non-streaming `am profile start --sampling 20000 PID FILE`, waits 30
   seconds, and stops profiling that same PID before further metadata reads or
   artifact transfer. A capture exception still attempts to stop the profiler.
5. Checks PID/start-tick identity again, bounds the trace transfer to 64 MiB,
   pulls the trace, hashes it, records the ART overflow header, and deletes only
   its unique remote trace. The ordinary ART buffer size is not increased.

The collector performs no app configuration change, app restart, storage query,
authentication action or manual trade. Existing smoke fixture setup is retained
without modification. There is no alternative profiler if the advertised
command is unsupported or refused.

The workflow supplies `AATE_CPU_PROFILE_9306=1` only for the diagnostic branch.
Both the shell hook and collector require that explicit flag and the exact
branch name. The dashboard test still runs after collection even if collection
fails; its own failure still fails the existing device checks.

Official syntax source:
[AOSP Android 30 ActivityManagerShellCommand.java](https://android.googlesource.com/platform/prebuilts/fullsdk/sources/android-30/+/refs/heads/androidx-activity-release/com/android/server/am/ActivityManagerShellCommand.java).
The runtime's own help is included beside the trace.

### Corrected help-query exit handling

The first diagnostic run, `47671735326` at
`cfaaba594de94c108f78f5dad6cc592fc569f9d7`, passed the existing runtime/device
checks and source-equivalence checks but captured no trace. Its collector
incorrectly rejected `am help` exit 255 even though the saved output explicitly
advertised the required sampling command. No profile start was attempted.

Android 30's
[BasicShellCommandHandler](https://android.googlesource.com/platform/prebuilts/fullsdk/sources/android-30/+/refs/heads/androidx-room-release/android/os/BasicShellCommandHandler.java)
prints help and returns -1; ADB exposes that result as 255. The repair accepts
only help statuses 0 or 255 **and** the required advertised profile/sampling
syntax. Other help-query failures remain explicit, and missing sampling support
still refuses capture. The actual profile start/stop checks continue to reject
every nonzero status, including 255. PID, source, age, transfer and overflow
checks are unchanged. The changed collector is tested with the real failed
run's help output; this is a repaired diagnostic attempt, not a rerun of
unchanged code to obtain a green status.

### Corrected capture placement

The original post-device-script placement also missed an existing cleanup:
`live_dashboard_motion.py` force-stops the app in its `finally` block before
restoring the original configuration. No app process survives that test for a
later sample. The help-only follow-up at
`4580819f5446471473488b8979d025b4b13a6543` still had that incorrect placement.

The collector now runs immediately after the heap-map block, whose existing
check confirms the restarted process is still the same PID, and before the
dashboard test deliberately replaces that process. The latter test and its
cleanup are unmodified and still run afterwards. This avoids starting or
reconfiguring a process just for sampling. The metadata records the new exact
boundary and the device script's actual/normalized hashes.

## Evidence and scope

The separate `cpu-profile-9306-<diagnostic SHA>` artifact contains the raw trace,
command outputs, and `metadata.json` with host timestamps, requested and observed
capture duration, process start/uptime before and after, source identity, trace
size/hash and overflow status. The original runtime artifact remains unchanged.
A separate diagnostic verification step reports unsupported, refused or failed
capture; it cannot convert an existing acceptance failure into success.

After the existing acceptance checks, `analyze_art_cpu_trace9306.py` reads the
non-streaming v2/v3 trace on the host and writes `analysis.json` plus a separate
analysis log. It joins each observed owner, deepest app frame and leaf with the
actual reconstructed stack. Attribution uses only adjacent recorded per-thread
clock deltas. Thread-CPU and wall-only clocks are labeled separately; neither is
reported as allocated bytes. Unknown formats, truncated records and broken
stack identity fail the separate analysis step. Raw trace/metadata upload still
runs after an analysis refusal.

The sampled app has already undergone the existing restart and heap-map checks;
the later dashboard test has not yet replaced or force-stopped it. This
sample therefore observes the restarted process with the existing seeded PAPER
history, not necessarily the same process age or activity as a prior
before-restart report. The sampler adds overhead during its own interval. If the
ART buffer overflows, the saved trace is a partial interval and must be reported
as such even when collection succeeds. No sample from this workflow establishes
real-wallet profitability, a missed per-mint opportunity, or a GC improvement.

## Local validation

`python3 -m unittest discover -s ci -p test_runtime_cpu_profile9306.py -v`
exercises the collector using a controlled ADB boundary. The tests check exact
command order and sampling interval, bounded warmup, unsupported/refused
commands, unknown clock scale, interrupted/ambiguous starts, process replacement,
transfer bound, stop failure, overflow disclosure and byte-hash validation.
These tests validate collection control flow; they do not substitute for the
actual emulator's help, identity and trace evidence.

Integration tests execute the actual post-heap shell tail against controlled
command boundaries. They verify branch/flag gating, profile-before-dashboard
order, dashboard continuation after a profile failure, and retention of a failed
dashboard verdict. The unchanged dashboard `main` is also exercised with
controlled ADB/UI boundaries to prove its normal and exceptional cleanup both
force-stop the process and restore the original configuration. Provenance tests
reject changed original check bytes, missing/duplicated hooks and wrong placement.

`python3 -m unittest discover -s ci -p test_analyze_art_cpu_trace9306.py -v`
checks joined-stack weighting, thread-CPU versus wall clocks, v2 layout, unwind,
overflow disclosure, truncation/count mismatch and rejection of unsupported
formats or broken method identity. The parser's format reference is
[AOSP VmTraceParser.java](https://android.googlesource.com/platform/tools/base/+/studio-master-dev/perflib/src/main/java/com/android/tools/perflib/vmtrace/VmTraceParser.java).
