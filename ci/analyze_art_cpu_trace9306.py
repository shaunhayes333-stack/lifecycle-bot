#!/usr/bin/env python3
"""Conservative analysis of non-streaming ART v2/v3 sampling traces.

Binary layout was checked against AOSP VmTraceParser.java:
https://android.googlesource.com/platform/tools/base/+/studio-master-dev/perflib/src/main/java/com/android/tools/perflib/vmtrace/VmTraceParser.java
This implementation is independent. It reconstructs each recorded thread stack
and attributes the next recorded clock delta to that stack. Sampling attribution
is an estimate; neither thread time nor a joined stack measures allocated bytes.
Unknown formats, malformed records and broken stack identity fail explicitly.
"""
from __future__ import annotations

import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import struct

MAX_BYTES = 64 * 1024 * 1024
MAX_HEADER_BYTES = 4 * 1024 * 1024
MAX_DISTINCT_STACKS = 100_000
MAX_DEPTH = 1024
APP_PREFIX = "com.lifecyclebot."


class TraceFormatError(ValueError):
    pass


def analyze_bytes(data: bytes, top_n: int = 30) -> dict:
    if not (1 <= top_n <= 100):
        raise TraceFormatError("top_n must be between 1 and 100")
    if len(data) > MAX_BYTES:
        raise TraceFormatError("trace exceeds the 64 MiB analysis bound")
    if not data.startswith(b"*version\n"):
        raise TraceFormatError("expected a non-streaming ART trace beginning with *version")
    marker = data.find(b"*end\n", 0, MAX_HEADER_BYTES)
    if marker < 0:
        raise TraceFormatError("missing bounded *end header marker")
    binary_start = marker + len(b"*end\n")
    try:
        lines = data[:marker].decode("utf-8").splitlines()
        version = int(lines[1])
    except (UnicodeError, ValueError, IndexError) as exc:
        raise TraceFormatError("invalid text header") from exc
    if version not in (2, 3):
        raise TraceFormatError(f"unsupported trace version: {version}")
    options: dict[str, str] = {}
    threads: dict[int, str] = {}
    methods: dict[int, str] = {}
    section = "options"
    for line in lines[2:]:
        if line in ("*threads", "*methods"):
            section = line[1:]
            continue
        if line.startswith("*"):
            raise TraceFormatError(f"unsupported header section: {line}")
        if not line:
            continue
        try:
            if section == "options":
                if "=" in line:
                    key, value = line.split("=", 1)
                    options[key] = value
            elif section == "threads":
                identity, name = line.split("\t", 1)
                threads[int(identity, 0)] = name
            else:
                fields = line.split("\t")
                identity = int(fields[0], 0)
                if len(fields) < 2 or identity & 3:
                    raise ValueError("bad method identity")
                name = fields[1].replace("/", ".")
                if len(fields) >= 4 and fields[3].startswith("("):
                    name += "." + fields[2] + fields[3]
                methods[identity] = name
        except (ValueError, IndexError) as exc:
            raise TraceFormatError(f"invalid {section} header row") from exc
    clock = options.get("clock")
    if clock not in ("dual", "thread-cpu", "wall"):
        raise TraceFormatError(f"unsupported or missing clock: {clock}")
    if len(data) < binary_start + 16:
        raise TraceFormatError("truncated binary header")
    magic, binary_version, offset, start_us = struct.unpack_from("<IHHQ", data, binary_start)
    if magic != 0x574F4C53 or binary_version != version:
        raise TraceFormatError("binary magic/version does not match the text header")
    if version == 3:
        if len(data) < binary_start + 18:
            raise TraceFormatError("truncated record-size field")
        record_size = struct.unpack_from("<H", data, binary_start + 16)[0]
    else:
        record_size = 10
    required_size = 14 if clock == "dual" else 10
    if not (required_size <= record_size <= 32) or offset < (18 if version == 3 else 16):
        raise TraceFormatError("invalid record size or data offset")
    records_start = binary_start + offset
    if records_start > len(data) or (len(data) - records_start) % record_size:
        raise TraceFormatError("truncated or misaligned record data")
    count = (len(data) - records_start) // record_size
    if "num-method-calls" in options:
        try:
            declared = int(options["num-method-calls"])
        except ValueError as exc:
            raise TraceFormatError("invalid declared record count") from exc
        if declared != count:
            raise TraceFormatError(f"record count mismatch: header={declared}, actual={count}")

    stacks: dict[int, list[int]] = {}
    prior_clock: dict[int, int] = {}
    prior_wall: dict[int, int] = {}
    per_thread = Counter()
    leaf_weights = Counter()
    app_leaf_weights = Counter()
    joined_weights = Counter()
    stack_weights = Counter()
    total = no_app = unknown_stack = unretained_stack = 0
    first_wall = last_wall = None
    action_counts = Counter()
    for index in range(count):
        at = records_start + index * record_size
        tid, encoded_method, first_time = struct.unpack_from("<HII", data, at)
        method, action = encoded_method & ~3, encoded_method & 3
        if action > 2 or method not in methods:
            raise TraceFormatError(f"unknown method/action in record {index}")
        wall = struct.unpack_from("<I", data, at + 10)[0] if clock == "dual" else first_time
        if clock in ("dual", "wall"):
            first_wall = wall if first_wall is None else min(first_wall, wall)
            last_wall = wall if last_wall is None else max(last_wall, wall)
            if tid in prior_wall and wall < prior_wall[tid]:
                raise TraceFormatError(f"non-monotonic wall clock for thread {tid}")
            prior_wall[tid] = wall
        weight_clock = first_time
        stack = stacks.setdefault(tid, [])
        if tid in prior_clock:
            delta = weight_clock - prior_clock[tid]
            if delta < 0:
                raise TraceFormatError(f"non-monotonic selected clock for thread {tid}")
            total += delta
            per_thread[tid] += delta
            if delta and stack:
                leaf_weights[stack[-1]] += delta
                app = [m for m in stack if methods[m].startswith(APP_PREFIX)]
                if app:
                    app_leaf_weights[app[-1]] += delta
                    joined_weights[(app[0], app[-1], stack[-1])] += delta
                    key = tuple(stack)
                    if key in stack_weights or len(stack_weights) < MAX_DISTINCT_STACKS:
                        stack_weights[key] += delta
                    else:
                        unretained_stack += delta
                else:
                    no_app += delta
            elif delta:
                unknown_stack += delta
        prior_clock[tid] = weight_clock
        action_counts[action] += 1
        if action == 0:
            if len(stack) >= MAX_DEPTH:
                raise TraceFormatError(f"stack exceeds bound for thread {tid}")
            stack.append(method)
        else:
            if not stack or stack[-1] != method:
                raise TraceFormatError(f"unmatched stack exit/unroll in record {index}, thread {tid}")
            stack.pop()

    def rank(counter, field):
        return [{field: methods[key], "weight_us": value,
                 "share_of_recorded_weight_pct": round(100 * value / total, 4) if total else 0.0}
                for key, value in counter.most_common(top_n)]

    overflow = options.get("data-file-overflow") == "true"
    return {
        "sha256": hashlib.sha256(data).hexdigest(), "bytes": len(data),
        "version": version, "record_size": record_size, "records": count,
        "clock": clock, "trace_start_header_us": start_us,
        "declared_elapsed_us": options.get("elapsed-time-usec"),
        "data_file_overflow": overflow,
        "partial_capture": overflow,
        "method_count": len(methods), "observed_thread_count": len(stacks),
        "weight_metric": "sampled_wall_interval_us" if clock == "wall" else "recorded_thread_cpu_delta_us",
        "recorded_weight_us": total, "weight_without_app_frame_us": no_app,
        "weight_without_observed_stack_us": unknown_stack,
        "unretained_distinct_stack_weight_us": unretained_stack,
        "observed_wall_span_us": last_wall - first_wall if first_wall is not None else None,
        "enter_records": action_counts[0], "exit_records": action_counts[1], "unroll_records": action_counts[2],
        "open_stack_frames_at_end": sum(map(len, stacks.values())),
        "top_threads": [{"id": tid, "name": threads.get(tid, f"thread#{tid}"), "weight_us": value}
                        for tid, value in per_thread.most_common(top_n)],
        "top_leaves": rank(leaf_weights, "method"),
        "top_app_leaves": rank(app_leaf_weights, "method"),
        "joined_app_paths": [{"owner": methods[owner], "top_app": methods[top], "leaf": methods[leaf],
                              "weight_us": weight,
                              "share_of_recorded_weight_pct": round(100 * weight / total, 4) if total else 0.0}
                             for (owner, top, leaf), weight in joined_weights.most_common(top_n)],
        "joined_full_stacks": [{"stack_outer_to_inner": [methods[m] for m in key], "weight_us": weight}
                               for key, weight in stack_weights.most_common(top_n)],
        "limits": [
            "Only adjacent recorded per-thread clock deltas are attributed; no time is invented before first or after last record.",
            "Deltas are assigned to the previous reconstructed sampled stack; short intervening work may not be represented.",
            "Thread CPU deltas are a captured subset, not process-total CPU, allocation bytes, blocking-GC share or wall-clock speed.",
            "A wall-only trace includes waiting time and must not be called CPU usage.",
            "Overflow is an explicitly partial capture; open frames at capture end do not establish complete call durations.",
            "This read-only analysis does not change runtime acceptance or production behavior.",
        ],
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("trace", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--top", type=int, default=30)
    args = parser.parse_args()
    try:
        if args.trace.stat().st_size > MAX_BYTES:
            raise TraceFormatError("trace exceeds analysis bound")
        result = analyze_bytes(args.trace.read_bytes(), args.top)
    except (OSError, TraceFormatError) as exc:
        parser.exit(2, f"Trace analysis refused: {exc}\n")
    args.output.write_text(json.dumps(result, indent=2) + "\n")
    print(json.dumps({k: result[k] for k in ("records", "clock", "partial_capture", "recorded_weight_us", "sha256")}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
