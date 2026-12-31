#!/usr/bin/env bash
# V5.0.8418 — device checks that run in the SAME emulator session right after
# ci/runtime-test.sh (which leaves the debug build running its second UI Start
# with 8192 persisted canonical events). Each check records PASS/FAIL with its
# evidence in $WS/device_checks_8418.json; the workflow's enforce step fails the
# run unless every check is PASS. Nothing here grants, fabricates or skips a
# receipt: verdicts come from the app's logcat lines, its UI hierarchy, its
# persisted files and Android's own dumpsys.
#
#   background_home   HOME, >=180 s: same pid, BotService still foreground, loop advancing
#   doze              battery unplug + deviceidle force-idle 60 s: not killed; loop resumes after unforce
#   screens           every app activity (am start; debug overlay exports them) renders its own
#                     layout ids / text, no crash/ANR, process survives
#   report_pre        Pipeline report (UI copy button -> cache file) carries the §8324 store and 8355 lines
#   background_after_copy (9990) after that Copy another app in front 240 s: same pid, still foreground, uid never cached
#   heap_map          (8866, last) memory map on request: read to the end, holders traced, raw dump deleted
#   restart           am force-stop -> relaunch -> UI Start: canonical bootstrap READY with
#                     duplicateMints=0, persisted events not reset, no attemptId dispatched twice,
#                     loop running, report shows the §8324 restore + 8355 shadow restore counters
set -uo pipefail

WS="${GITHUB_WORKSPACE:-$(pwd)}"
PKG=com.lifecyclebot.aate
OUT="$WS/device_checks_8418"
RESULTS="$WS/device_checks_8418.json"
SRC_MAIN="$WS/lifecycle_apk/app/src/main"
HELPER="$WS/ci/runtime_device_checks_8418.py"
LOG="$OUT/device_logcat.txt"
mkdir -p "$OUT"
rm -f "$RESULTS"
LOGCAT_PID=""
FAILED=0

h() { python3 "$HELPER" "$@"; }
record() {
    h record "$RESULTS" "$1" "$2" "$3"
    if [ "$2" = "PASS" ]; then echo "DEVICE_CHECK_8418 PASS $1: $3"; else FAILED=1; echo "::error title=Device check $1::$3"; fi
}
cleanup() {
    adb shell dumpsys deviceidle unforce >/dev/null 2>&1 || true
    adb shell dumpsys battery reset >/dev/null 2>&1 || true
    if [ -n "$LOGCAT_PID" ]; then kill "$LOGCAT_PID" 2>/dev/null || true; wait "$LOGCAT_PID" 2>/dev/null || true; fi
}
trap cleanup EXIT

# -T 1: only records written from now on; the ring buffer's older lines (earlier loop ticks)
# must never count as evidence produced after HOME / doze / force-stop.
# V5.0.9604 — the capture is kept alive. On 5.0.9602 `adb logcat` ended with "Unexpected EOF" 163 s into the
# background check (run 50015543675); nothing restarted it, so doze, report_pre, restart and heap_map all failed on
# "line not captured" while the app was alive (same pid, 23 screens answered). A capture that ends is started again
# with -T 1, so a line from before the gap is never counted as new evidence; each restart is written to the job log.
start_capture() {
    : > "$LOG"
    (
        child=""
        trap '[ -n "$child" ] && kill "$child" 2>/dev/null; exit 0' TERM INT
        while :; do
            adb logcat -v time -T 1 >> "$LOG" 2>> "$OUT/logcat_capture_err.txt" & child=$!
            wait "$child"
            echo "LOGCAT_CAPTURE_RESTARTED_9604 at line $(wc -l < "$LOG" | tr -d ' ')" | tee -a "$OUT/logcat_capture_err.txt"
            sleep 1
        done
    ) & LOGCAT_PID=$!
    sleep 2
}
mark() { wc -l < "$LOG" | tr -d ' '; }
since() { tail -n +"$(( $1 + 1 ))" "$LOG"; }
app_pid() { adb shell pidof "$PKG" 2>/dev/null | tr -d '\r' || true; }
service_fg() {
    adb shell dumpsys activity services "$PKG/com.lifecyclebot.engine.BotService" > "$OUT/services.txt" 2>/dev/null || true
    grep -q 'ServiceRecord' "$OUT/services.txt" && grep -q 'isForeground=true' "$OUT/services.txt"
}
loops_since() { since "$1" > "$OUT/since.txt"; python3 "$WS/ci/runtime_liveness.py" count-loop "$OUT/since.txt"; }
wait_loops_since() {   # mark min timeout
    local deadline=$((SECONDS + $3)) n=0
    while [ "$SECONDS" -lt "$deadline" ]; do
        n=$(loops_since "$1"); [ "$n" -ge "$2" ] && { echo "$n"; return 0; }
        sleep 5
    done
    echo "$n"; return 1
}
wait_marker_since() {  # mark marker timeout
    local deadline=$((SECONDS + $3))
    while [ "$SECONDS" -lt "$deadline" ]; do
        since "$1" | grep -q "$2" && return 0
        sleep 3
    done
    return 1
}
dump_ui() {  # name
    adb shell uiautomator dump "/sdcard/$1" >/dev/null 2>&1 || true
    adb pull "/sdcard/$1" "$OUT/$1" >/dev/null 2>&1 || true
}
dismiss_system_dialogs() {  # dump file: accept Android's own background-run prompt, never an app dialog
    if grep -q 'text="Let app always run in background?"' "$1" 2>/dev/null; then
        local c; c=$(h find "$1" text "Allow") && { set -- $c; adb shell input tap "$1" "$2"; sleep 2; return 0; }
    fi
    return 1
}
crashes_since() { since "$1" > "$OUT/crash_probe.txt"; h crashes "$OUT/crash_probe.txt"; }
# V5.0.8585 — an ANR is diagnosed in the job log itself (the logcat artifact is not always reachable): the
# ActivityManager's reason and CPU lines, then the app's main-thread stack from the newest /data/anr trace.
anr_evidence() {  # crash_probe file
    grep -q "ANR in $PKG" "$1" 2>/dev/null || return 0
    echo "::group::ANR evidence (8585)"
    grep -A 24 "ANR in $PKG" "$1" | head -40
    timeout 10s adb root >/dev/null 2>&1 && sleep 2
    local f
    f=$(adb shell 'ls -t /data/anr/ 2>/dev/null | head -1' | tr -d '\r')
    if [ -n "$f" ]; then
        adb shell "cat /data/anr/$f" > "$OUT/anr_trace.txt" 2>/dev/null || true
        echo "--- main thread ($f) ---"
        awk '/^"main"/{p=1} p{print; n++} p&&/^$/{exit} n>60{exit}' "$OUT/anr_trace.txt"
        # V5.0.8864 — when the main thread is waiting for a lock, print the thread that holds it, whole. 5.0.8863 froze
        # with the main thread "waiting to lock <...> (a ConfigStore)" and the 80-line list below ended before the holder.
        local lock
        lock=$(awk '/^"main"/{p=1} p&&/waiting to lock/{print; exit} p&&/^$/{exit}' "$OUT/anr_trace.txt" | grep -o '<0x[0-9a-f]*>' | head -1)
        if [ -n "$lock" ]; then
            echo "--- holder of $lock (the lock the main thread is waiting for) ---"
            awk -v L="- locked $lock" 'BEGIN{RS=""} index($0, L){print; exit}' "$OUT/anr_trace.txt" | head -70
        fi
        echo "--- threads holding or waiting on monitors ---"
        grep -B2 -A6 "waiting to lock\|- locked" "$OUT/anr_trace.txt" | head -80
    else
        echo "no /data/anr trace readable"
    fi
    echo "::endgroup::"
}

pipeline_report() {  # output-file -> 0 when a generated report carrying the §8324 store line was pulled
    # The 6308 watchdog may first write a bounded emergency snapshot and the full report
    # later; every file the app reports writing is read, newest last.
    local out="$1" attempt m path c deadline
    for attempt in 1 2 3; do
        adb shell am start -W -n "$PKG/com.lifecyclebot.ui.PipelineHealthActivity" >/dev/null 2>&1 || true
        sleep 6
        dump_ui pipeline_report.xml
        dismiss_system_dialogs "$OUT/pipeline_report.xml" && dump_ui pipeline_report.xml
        c=$(h find "$OUT/pipeline_report.xml" id copyButton) || { echo "report attempt $attempt: copyButton not rendered"; sleep 4; continue; }
        m=$(mark)
        set -- $c
        adb shell input tap "$1" "$2"
        deadline=$((SECONDS + 150))
        while [ "$SECONDS" -lt "$deadline" ]; do
            for path in $(since "$m" | grep -o 'PIPELINE_REPORT_FILE_WRITTEN_6401 *path=[^ ]*' | sed 's/.*path=//'); do
                if adb shell run-as "$PKG" cat "$path" > "$out.part" 2>/dev/null && [ -s "$out.part" ]; then
                    mv "$out.part" "$out"
                    # V5.0.8511a — a watchdog PARTIAL (the full builder still running, last line = stalled section) is kept
                    # only as a fallback: the full report the builder writes later is waited for until the deadline.
                    if grep -Eq '§8324 restore without reset|coinGradeStore\[identity=[0-9a-f]{32}\]' "$out" && ! grep -q 'PARTIAL FULL REPORT' "$out"; then adb shell input keyevent KEYCODE_BACK; return 0; fi
                    grep -Eq '§8324 restore without reset|coinGradeStore\[identity=[0-9a-f]{32}\]' "$out" && cp "$out" "$out.partial"
                fi
            done
            sleep 5
        done
        if [ -s "$out.partial" ]; then echo "report attempt $attempt: only a watchdog partial within 150s; retrying for the full report"; fi
        echo "report attempt $attempt: no generated report with the §8324 store line within 150s"
        adb shell input keyevent KEYCODE_BACK
        sleep 5
    done
    [ -s "$out" ]
}

ui_start_if_stopped() {  # tap Start through the real UI when the restored runtime did not auto-resume
    local deadline=$((SECONDS + 60)) c text
    while [ "$SECONDS" -lt "$deadline" ]; do
        dump_ui restart_main.xml
        dismiss_system_dialogs "$OUT/restart_main.xml" && continue
        if c=$(h find "$OUT/restart_main.xml" id btnToggle); then
            text=$(echo "$c" | cut -d' ' -f3- | tr '[:upper:]' '[:lower:]')
            case "$text" in
                *start*) set -- $c; adb shell input tap "$1" "$2"; echo "tapped"; return 0 ;;
                *stop*|*cancel*) echo "auto-resumed"; return 0 ;;
            esac
        fi
        sleep 3
    done
    echo "no-start-control"; return 1
}

# ------------------------------------------------------------------------------
PID0=$(app_pid)
if ! [[ "$PID0" =~ ^[0-9]+$ ]] || ! service_fg; then
    record precondition FAIL "runtime-test.sh did not leave the bot running (pid=${PID0:-none})"
    exit 1
fi
start_capture

echo "::group::V5.0.8418 background: HOME for >=180s"
M=$(mark)
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell dumpsys window | grep -E 'mCurrentFocus' > "$OUT/focus_home.txt" || true
bg_ok=1; bg_detail=""
for i in 1 2 3 4 5 6; do
    sleep 30
    pid=$(app_pid)
    if [ "$pid" != "$PID0" ]; then bg_ok=0; bg_detail="process changed/died at ${i}x30s pid=$PID0->${pid:-none}"; break; fi
    if ! service_fg; then bg_ok=0; bg_detail="BotService not foreground at ${i}x30s"; break; fi
done
if [ "$bg_ok" -eq 1 ]; then
    n=$(wait_loops_since "$M" 2 120) || { bg_ok=0; bg_detail="loop heartbeat stalled in background: $n loop records since HOME"; }
    [ "$bg_ok" -eq 1 ] && bg_detail="pid=$PID0 foreground service held 180s; $n loop records since HOME; focus=$(tr -d '\r' < "$OUT/focus_home.txt" | head -c 120)"
fi
cr=$(crashes_since "$M") || { bg_ok=0; bg_detail="crash/ANR in background: $cr"; }
record background_home "$([ $bg_ok -eq 1 ] && echo PASS || echo FAIL)" "$bg_detail"
echo "::endgroup::"

echo "::group::V5.0.8418 doze: deviceidle force-idle"
dz_mode=deep; dz_fallback=""
adb shell dumpsys battery unplug >/dev/null 2>&1 || true
adb shell dumpsys deviceidle enable deep > "$OUT/doze_enable.txt" 2>&1 || true
adb shell input keyevent KEYCODE_SLEEP >/dev/null 2>&1 || true   # deep idle needs the screen off
sleep 2
adb shell dumpsys deviceidle force-idle > "$OUT/doze_force.txt" 2>&1 || true
if grep -qi 'unable' "$OUT/doze_force.txt"; then
    # Walk the deep state machine (ACTIVE -> INACTIVE -> IDLE_PENDING -> SENSING -> LOCATING -> IDLE) explicitly.
    for _ in 1 2 3 4 5 6 7; do
        st=$(adb shell dumpsys deviceidle step deep 2>/dev/null | tr -d '\r')
        echo "step: $st" >> "$OUT/doze_force.txt"
        case "$st" in *"IDLE"*) case "$st" in *PENDING*) ;; *) break;; esac;; esac
    done
    st=$(adb shell dumpsys deviceidle get deep 2>/dev/null | tr -d '\r')
    if [ "$st" = "IDLE" ]; then
        echo "Now forced in to deep idle mode (stepped)" > "$OUT/doze_force.txt"
    else
        # Emulator images without a motion/location stack stall deep doze at INACTIVE. Light doze applies the
        # same network/job/alarm deferral to the app, so it is the strongest doze this device can show.
        adb shell dumpsys deviceidle force-idle light > "$OUT/doze_light.txt" 2>&1 || true
        lst=$(adb shell dumpsys deviceidle get light 2>/dev/null | tr -d '\r')
        case "$lst" in IDLE*)
            dz_mode=light; dz_fallback=", deep unavailable: $st"
            echo "Now forced in to light idle mode (deep unavailable on this emulator: $st)" > "$OUT/doze_force.txt"
            ;;
        esac
    fi
fi
cat "$OUT/doze_force.txt"
dz_ok=1; dz_detail=""
if ! grep -qi 'idle' "$OUT/doze_force.txt" || grep -qi 'unable' "$OUT/doze_force.txt"; then
    dz_ok=0; dz_detail="device did not enter forced idle: $(tr -d '\r\n' < "$OUT/doze_force.txt" | head -c 200)"
fi
if [ "$dz_ok" -eq 1 ]; then
    sleep 60
    adb shell dumpsys deviceidle get "$dz_mode" > "$OUT/doze_state.txt" 2>&1 || true
    pid=$(app_pid)
    if [ "$pid" != "$PID0" ]; then dz_ok=0; dz_detail="process killed in doze pid=$PID0->${pid:-none}";
    elif ! service_fg; then dz_ok=0; dz_detail="BotService lost foreground in doze"; fi
fi
adb shell dumpsys deviceidle unforce >/dev/null 2>&1 || true
adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true; adb shell wm dismiss-keyguard >/dev/null 2>&1 || true; adb shell dumpsys battery reset >/dev/null 2>&1 || true
adb shell dumpsys battery reset >/dev/null 2>&1 || true
if [ "$dz_ok" -eq 1 ]; then
    M=$(mark)
    n=$(wait_loops_since "$M" 1 150) && dz_detail="survived 60s forced $dz_mode idle (state=$(tr -d '\r\n' < "$OUT/doze_state.txt")$dz_fallback), pid=$PID0, $n loop records after unforce" \
        || { dz_ok=0; dz_detail="loop did not resume within 150s after doze unforce"; }
fi
record doze "$([ $dz_ok -eq 1 ] && echo PASS || echo FAIL)" "$dz_detail"
echo "::endgroup::"

echo "::group::V5.0.8418 screens: open every activity"
# V5.0.9817 — API 35 shows its once-per-app "viewing full screen" confirmation over the first immersive screen and takes the
# focus (9813 to 9816 failed SecurityActivity on mCurrentFocus=ImmersiveModeConfirmation). Mark it confirmed, as a user who
# has seen it once would have.
adb shell settings put secure immersive_mode_confirmations confirmed >/dev/null 2>&1 || true
mapfile -t SCREENS < <(python3 - "$SRC_MAIN/AndroidManifest.xml" <<'PY'
import re, sys
names = re.findall(r'<activity[^>]*?android:name="\.ui\.(\w+)"', open(sys.argv[1]).read(), re.S)
print("\n".join(dict.fromkeys(n for n in names)))
PY
)
sc_ok=1; sc_detail=""
for A in "${SCREENS[@]}"; do
    M=$(mark)
    adb shell am start -W -n "$PKG/com.lifecyclebot.ui.$A" > "$OUT/start_$A.txt" 2>&1 || true
    if grep -qE '^Error|Error type|Exception' "$OUT/start_$A.txt"; then  # not 'Error' inside ErrorLogActivity
        sc_ok=0; sc_detail+="$A: am start failed ($(tr -d '\r\n' < "$OUT/start_$A.txt" | head -c 160)); "; continue
    fi
    verdict="not rendered"; passed=0
    # V5.0.9984 — a screen that never took the focus while the app neither crashed, hung nor changed process is launched once
    # more before it is judged: 9977 failed WatchlistActivity with the launcher focused (no crash, no ANR, same pid), and 9972 /
    # 9973 / 9977 each went red on a different screen while 9974 to 9976 passed. A crash, an ANR or a new pid still fails at once.
    for launch9984 in 1 2; do
        for _ in 1 2 3 4 5 6 7 8; do
            sleep 2
            dump_ui "screen_$A.xml"
            dismiss_system_dialogs "$OUT/screen_$A.xml" && continue
            adb shell dumpsys window | grep -E 'mCurrentFocus' > "$OUT/focus_$A.txt" || true
            if verdict=$(h screen "$OUT/screen_$A.xml" "$OUT/focus_$A.txt" "$A" "$SRC_MAIN"); then passed=1; break; fi
        done
        [ "$passed" -eq 1 ] && break
        crashes_since "$M" >/dev/null || break
        [ "$(app_pid)" = "$PID0" ] || break
        [ "$launch9984" -eq 1 ] || break
        echo "screen $A: no focus on the first launch ($verdict); launching it once more"
        adb shell am start -W -n "$PKG/com.lifecyclebot.ui.$A" > "$OUT/start2_$A.txt" 2>&1 || true
    done
    cr=$(crashes_since "$M") || { passed=0; verdict="crash/ANR: $cr"; anr_evidence "$OUT/crash_probe.txt"; }
    pid=$(app_pid)
    [ "$pid" = "$PID0" ] || { passed=0; verdict="process died pid=$PID0->${pid:-none}"; }
    echo "screen $A: $([ $passed -eq 1 ] && echo PASS || echo FAIL) $verdict"
    if [ "$passed" -ne 1 ]; then sc_ok=0; sc_detail+="$A: $verdict; "; else sc_detail+="$A ok; "; fi
    # Security/Splash hand over asynchronously. BACK here can reach the dashboard they just opened, with its pending
    # input moving the task home after the next am start reports an already-running Main (8870 CI). The next explicit
    # screen launch is the transition for these two screens; ordinary screens still exercise BACK as before.
    case "$A" in
        SecurityActivity|SplashActivity) ;;
        *) adb shell input keyevent KEYCODE_BACK; sleep 1 ;;
    esac
    [ "$pid" = "$PID0" ] || break
done
[ "${#SCREENS[@]}" -ge 10 ] || { sc_ok=0; sc_detail="only ${#SCREENS[@]} activities parsed from the manifest; $sc_detail"; }
record screens "$([ $sc_ok -eq 1 ] && echo PASS || echo FAIL)" "${#SCREENS[@]} screens: $sc_detail"
echo "::endgroup::"

echo "::group::V5.0.8418 pipeline report before restart"
if pipeline_report "$OUT/report_before_restart.txt" && d=$(h report "$OUT/report_before_restart.txt"); then
    record report_pre PASS "$d"
else
    record report_pre FAIL "$(h report "$OUT/report_before_restart.txt" 2>&1 | head -c 400)"
fi
echo "::endgroup::"

echo "::group::V5.0.9990 copy then another app: the foreground service holds (the owner's Copy-and-paste)"
# The owner copies the report, then switches to another app to paste it. On the phone the process later lost its foreground
# service and Android killed it for CPU use as a cached process. Here: after report_pre's Copy, another app comes to the front
# for 240 s; the same process must stay a foreground service, Android's uid state must never read cached, and the loop advances.
M=$(mark)
PIDC=$(app_pid)
adb shell am start -W -a android.settings.SETTINGS >/dev/null 2>&1 || adb shell input keyevent KEYCODE_HOME
sleep 2
UIDC=$(adb shell dumpsys package "$PKG" 2>/dev/null | tr -d '\r' | grep -m1 -o 'userId=[0-9]*' | cut -d= -f2)
cp_ok=1; cp_detail=""; cp_states=""
for i in 1 2 3 4 5 6 7 8; do
    sleep 30
    pid=$(app_pid)
    if [ "$pid" != "$PIDC" ]; then cp_ok=0; cp_detail="process changed/died at ${i}x30s pid=$PIDC->${pid:-none}"; break; fi
    if ! service_fg; then cp_ok=0; cp_detail="BotService not foreground at ${i}x30s"; break; fi
    if [ -n "$UIDC" ]; then
        st=$(adb shell cmd activity get-uid-state "$UIDC" 2>/dev/null | tr -d '\r' | head -c 80)
        cp_states="$cp_states ${i}:${st// /_}"
        case "$st" in *CACHED*|*HOME*|*NONEXISTENT*) cp_ok=0; cp_detail="uid state $st at ${i}x30s"; break;; esac
    fi
done
if [ "$cp_ok" -eq 1 ]; then
    n=$(wait_loops_since "$M" 2 120) || { cp_ok=0; cp_detail="loop stalled with another app in front: $n loop records"; }
    [ "$cp_ok" -eq 1 ] && cp_detail="pid=$PIDC foreground service held 240s behind Settings after the Copy; $n loop records; uid states:$cp_states"
fi
cr=$(crashes_since "$M") || { cp_ok=0; cp_detail="crash/ANR behind another app: $cr"; }
record background_after_copy "$([ $cp_ok -eq 1 ] && echo PASS || echo FAIL)" "$cp_detail"
echo "::endgroup::"

echo "::group::V5.0.8418 restart recovery: force-stop -> relaunch"
EV_BEFORE=$(adb shell run-as "$PKG" grep -o 'name=.event:' shared_prefs/canonical_economic_events_6486.xml 2>/dev/null | wc -l | tr -d '\r ')
LEARN_BEFORE=$(adb shell run-as "$PKG" stat -c %s databases/learning_kv.db 2>/dev/null | tr -d '\r' || true)
adb shell run-as "$PKG" ls -l shared_prefs databases > "$OUT/files_before_restart.txt" 2>&1 || true
cp "$WS/logcat_full.txt" "$OUT/log_before_restart.txt" 2>/dev/null || true
cat "$LOG" >> "$OUT/log_before_restart.txt"
adb shell am force-stop "$PKG"
rs_ok=1; rs_detail=""
for _ in $(seq 1 20); do [ -z "$(app_pid)" ] && break; sleep 1; done
if [ -n "$(app_pid)" ]; then
    # Same-uid kill through run-as; still a real process death, which is what the restart check needs.
    # V5.0.9410 — 9405's smoke failed "process survived force-stop": pidof can name more than one pid and the old line passed
    # them as ONE argument to kill. Each pid is now killed on its own, the death is waited for up to 30 s (a process inside
    # an uninterruptible disk write dies when the write returns), and a survivor's kernel state is recorded so the next
    # failure says why.
    for p in $(app_pid); do adb shell run-as "$PKG" kill -9 "$p" >/dev/null 2>&1 || true; done
    for _ in $(seq 1 30); do [ -z "$(app_pid)" ] && break; sleep 1; done
fi
if [ -n "$(app_pid)" ]; then
    for p in $(app_pid); do
        st=$(adb shell cat "/proc/$p/status" 2>/dev/null | tr -d '\r' | grep -E '^(Name|State|Threads):' | tr '\n' ' ' || true)
        wc9410=$(adb shell cat "/proc/$p/wchan" 2>/dev/null | tr -d '\r' || true)
        rs_detail+="survivor pid=$p $st wchan=$wc9410; "
    done
    rs_ok=0; rs_detail="process survived force-stop; $rs_detail"
fi
M=$(mark)
adb shell am start -n "$PKG/com.lifecyclebot.ui.MainActivity" >/dev/null 2>&1 || true
sleep 5
how=$(ui_start_if_stopped) || { rs_ok=0; rs_detail+="no Start control after relaunch; "; }
# The bootstrap writes READY through ForensicLogger and, just before it, phase=DONE through android.util.Log; either
# line from the relaunched process proves the canonical bootstrap completed.
if wait_marker_since "$M" 'CANONICAL_BOOTSTRAP_READY_6515\|CANONICAL_BOOTSTRAP_PHASE_7438 phase=DONE' 420; then
    since "$M" > "$OUT/log_after_restart.txt"
    boot=$(h bootstrap "$OUT/log_after_restart.txt") || boot=none
else
    boot=none; rs_detail+="CANONICAL_BOOTSTRAP_READY_6515 line not captured in 420s; "
fi
n=$(wait_loops_since "$M" 1 180) || { rs_ok=0; rs_detail+="no bot loop after restart; "; }
# V5.0.8418 — the bot loop is hard-barriered on the canonical bootstrap (BotService: no scanner / executor runs until it
# succeeds), so loop records after the relaunch prove the bootstrap completed even when its log line was not captured
# (the restart check passed and failed on identical builds on that line alone: 8418i/k pass, 00ce4506b/0a21a5159 fail).
bootByLoop8418=0
if [ "$boot" = none ] && [ "${n:-0}" -ge 1 ]; then bootByLoop8418=1; rs_detail+="bootstrap proven by $n loop records (barriered); "; fi
since "$M" > "$OUT/log_after_restart.txt"
grep -q 'SERVICE_BOOTSTRAP_READY_6516' "$OUT/log_after_restart.txt" || { rs_ok=0; rs_detail+="SERVICE_BOOTSTRAP_READY_6516 missing; "; }
EV_AFTER=$(adb shell run-as "$PKG" grep -o 'name=.event:' shared_prefs/canonical_economic_events_6486.xml 2>/dev/null | wc -l | tr -d '\r ')
LEARN_AFTER=$(adb shell run-as "$PKG" stat -c %s databases/learning_kv.db 2>/dev/null | tr -d '\r' || true)
adb shell run-as "$PKG" ls -l shared_prefs databases > "$OUT/files_after_restart.txt" 2>&1 || true
floor=$(( EV_BEFORE < 8192 ? EV_BEFORE : 8192 ))
if [ "$boot" = none ] && [ "$bootByLoop8418" -ne 1 ]; then rs_ok=0; rs_detail+="no bootstrap receipt; "
elif [ "$boot" = none ]; then :
else
    dup=$(echo "$boot" | python3 -c 'import json,sys; print(json.load(sys.stdin)["duplicateMints"])')
    bev=$(echo "$boot" | python3 -c 'import json,sys; print(json.load(sys.stdin)["events"])')
    [ "$dup" = "0" ] || { rs_ok=0; rs_detail+="duplicateMints=$dup after restore; "; }
    [ "$bev" -ge "$floor" ] || { rs_ok=0; rs_detail+="bootstrap restored $bev events < $floor persisted before restart; "; }
fi
[ "${EV_AFTER:-0}" -ge "$floor" ] || { rs_ok=0; rs_detail+="persisted canonical events reset: before=$EV_BEFORE after=$EV_AFTER; "; }
if [[ "${LEARN_BEFORE:-}" =~ ^[0-9]+$ ]]; then
    [[ "${LEARN_AFTER:-}" =~ ^[0-9]+$ ]] || { rs_ok=0; rs_detail+="learning_kv.db vanished after restart; "; }
fi
dd=$(h dup-dispatch "$OUT/log_before_restart.txt" "$OUT/log_after_restart.txt") || { rs_ok=0; rs_detail+="attemptId dispatched again after restart: $dd; "; }
cr=$(crashes_since "$M") || { rs_ok=0; rs_detail+="crash/ANR after restart: $cr; "; }
if pipeline_report "$OUT/report_after_restart.txt" && rd=$(h report "$OUT/report_after_restart.txt" --require-restore --before "$OUT/report_before_restart.txt"); then :; else
    rs_ok=0; rd="$(h report "$OUT/report_after_restart.txt" --require-restore --before "$OUT/report_before_restart.txt" 2>&1 | head -c 300)"; rs_detail+="report: $rd; "
fi
# V5.0.9723 — a death while the report is built counts too (5.0.9722 died there and this check passed)
cr=$(crashes_since "$M") || { rs_ok=0; rs_detail+="crash/ANR while the report was built: $cr; "; }
pd=$(h platform-deaths "$OUT/crash_probe.txt" || true)
[ -z "$pd" ] || { echo "::warning::the emulator's Android 11 compiler queue overflowed and ended the app: $pd"; rs_detail+="platform death (Android 11 compiler queue): ${pd:0:160}; "; }
pid=$(app_pid)
[[ "$pid" =~ ^[0-9]+$ ]] || { rs_ok=0; rs_detail+="process not alive at end; "; }
record restart "$([ $rs_ok -eq 1 ] && echo PASS || echo FAIL)" \
    "${rs_detail}start=$how boot=$boot persistedEvents=$EV_BEFORE->$EV_AFTER learning_kv=${LEARN_BEFORE:-absent}->${LEARN_AFTER:-absent} loops=$n $dd | $rd"
echo "::endgroup::"

# V5.0.8866 — last, so the dump's stop-the-world cannot touch the checks above: the debug build takes a memory map on
# request (PipelineHealthActivity extra), reads it down to names and sizes, and deletes the raw dump.
echo "::group::V5.0.8866 memory map: heap dump -> class names and sizes only"
M=$(mark)
PIDH=$(app_pid)
# V5.0.9723 — a new task (NEW_TASK|MULTIPLE_TASK): with this screen already on top Android refused the launch (INTENT_FAILED)
# and the request never reached the app
adb shell am start -W -f 0x18000000 -n "$PKG/com.lifecyclebot.ui.PipelineHealthActivity" --ez aate_heap_map_8866 true >/dev/null 2>&1 || true
hm_ok=0; hm_detail="no HEAP_MAP_WRITTEN_8866 line within 480s"
deadline=$((SECONDS + 480))
while [ "$SECONDS" -lt "$deadline" ]; do
    line=$(since "$M" | grep -o 'HEAP_MAP_WRITTEN_8866 path=.*' | tail -1 | tr -d '\r')
    fail=$(since "$M" | grep -o 'HEAP_MAP_FAILED_8866 .*' | tail -1 | tr -d '\r')
    if [ -n "$line" ]; then
        path=$(echo "$line" | sed 's/^HEAP_MAP_WRITTEN_8866 path=//; s/ .*//')
        if adb shell run-as "$PKG" cat "$path" > "$OUT/heap_map.txt" 2>/dev/null && [ -s "$OUT/heap_map.txt" ]; then
            if hd=$(h heapmap "$OUT/heap_map.txt"); then hm_ok=1; fi
            hm_detail="$hd"
        else
            hm_detail="map file unreadable: $path"
        fi
        break
    fi
    if [ -n "$fail" ]; then hm_detail="$fail"; break; fi
    sleep 5
done
# V5.0.8955 — a map that never reports says which stage it reached
if [ $hm_ok -eq 0 ] && [ -z "${line:-}" ]; then
    lastphase=$(since "$M" | grep -o 'HEAP_MAP_PHASE_8866 .*' | tail -1 | tr -d '\r' | cut -c1-160)
    hm_detail+="; last stage: ${lastphase:-none logged}"
fi
left=$(adb shell run-as "$PKG" ls cache/heapmap_8866 2>/dev/null | grep -c '\.hprof' || true)
[ "${left:-0}" = "0" ] || { hm_ok=0; hm_detail+="; raw dump left on disk ($left file(s))"; }
pid=$(app_pid)
[ "$pid" = "$PIDH" ] || { hm_ok=0; hm_detail+="; process changed during the map: ${PIDH:-none} -> ${pid:-dead}"; }
adb shell input keyevent KEYCODE_BACK
record heap_map "$([ $hm_ok -eq 1 ] && echo PASS || echo FAIL)" "$hm_detail"
echo "--- memory map (first 150 lines) ---"
head -150 "$OUT/heap_map.txt" 2>/dev/null | cut -c1-260 || true
echo "::endgroup::"

if motion=$(python3 "$WS/ci/live_dashboard_motion.py" 2>&1); then
    record live_dashboard_motion PASS "$motion"
else
    record live_dashboard_motion FAIL "$motion"
fi

# The restart probe can start after a process launch or end before the tombstone.
# Include the heap map and the gaps between checks, seeded by the PID seen before capture.
if ! deaths=$(h crashes "$LOG" --initial-pid "$PID0"); then
    echo "::error title=Device process survival::$deaths"
    FAILED=1
fi
cat "$RESULTS"
exit "$FAILED"
