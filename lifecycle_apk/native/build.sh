#!/usr/bin/env bash
# Builds libaate_core.so for the three phone ABIs. Needs rustc and its bundled linker only (no NDK: the library uses no libc).
set -euo pipefail
cd "$(dirname "$0")/aate_core"
OUT=../../app/src/main/jniLibs
LLD="$(find "$(rustc --print sysroot)" -name rust-lld | head -1)"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-/tmp/aate-core-target}"
export RUSTFLAGS="-C linker=$LLD -C linker-flavor=ld.lld -C default-linker-libraries=no -C link-arg=-soname=libaate_core.so -C link-arg=-zmax-page-size=16384 -C link-arg=--hash-style=both -C link-arg=--build-id=none --remap-path-prefix=$PWD=aate_core"
for p in arm64-v8a:aarch64-linux-android armeabi-v7a:armv7-linux-androideabi x86_64:x86_64-linux-android; do
  cargo build --release --offline --target "${p#*:}" 2>&1 | grep -E "^(error|warning: unused)|-->" || true
  mkdir -p "$OUT/${p%%:*}"
  cp "$CARGO_TARGET_DIR/${p#*:}/release/libaate_core.so" "$OUT/${p%%:*}/libaate_core.so"
done
for so in "$OUT"/*/libaate_core.so; do   # nothing may be left for the phone to supply
  readelf --dyn-syms -W "$so" | awk '$7=="UND" && $8!=""{print; bad=1} END{exit bad}' || { echo "undefined symbol in $so" >&2; exit 1; }
done
(cd "$OUT" && sha256sum */libaate_core.so > ../../../../native/SHA256SUMS && ls -l */libaate_core.so)
