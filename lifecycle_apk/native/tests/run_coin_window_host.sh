#!/usr/bin/env bash
# Host-only actual Kotlin oracle and JNI differential/allocation benchmark.
# Needs Rust 1.100.1 host target, bundled rust-lld, Kotlin 1.9.24 and JDK 17.
set -euo pipefail
native="$(cd "$(dirname "$0")/.." && pwd)"
base="$native/../app/src/main/kotlin/com/lifecyclebot"
d="$(mktemp -d)"
trap 'rm -rf "$d"' EXIT
lld="$(find "$(rustc --print sysroot)" -name rust-lld | head -1)"
(cd "$native/aate_core" && rustc --crate-name aate_core --edition 2021 -C opt-level=3 -C lto -C codegen-units=1 -C panic=abort \
  --crate-type=cdylib -C linker="$lld" -C linker-flavor=ld.lld -C default-linker-libraries=no \
  -C link-arg=-soname=libaate_core.so -C link-arg=-zmax-page-size=16384 -C link-arg=--hash-style=both \
  -C link-arg=--build-id=none src/lib.rs -o "$d/libaate_core.so")
cat > "$d/TapeApi.kt" <<'STUB'
// Standalone host seam. No live cache or tape methods are exercised by the list benchmark;
// the real tape's selection/locking/packing is independently tested by Aate9864NativeCoinWindowTest.
package com.lifecyclebot.engine.truth
object TradeTape8100 {
    data class Print8128(val atMs:Long,val priceSol:Double,val sol:Double,val isBuy:Boolean,
        val source:String="",val pool:String="",val priceOnly:Boolean=false)
    class TapeState9727(val stamp:Long)
    fun state9727(mint:String):TapeState9727? = null
    fun prints8128(mint:String,nowMs:Long,windowMs:Long):List<Print8128> = emptyList()
    fun copyCoinWindow9864(mint:String,end:Long,windowMs:Long,out:LongArray,minRows:Int):Int = 0
}
STUB
kotlinc "$base/engine/truth/NativeCore9765.kt" "$base/v3/scoring/CoinTapeWindow9838.kt" "$d/TapeApi.kt" \
    "$native/tests/CoinWindowBenchmark.kt" -include-runtime -d "$d/bench.jar"
java -Xmx256m -Xcheck:jni -Daate.native.lib="$d/libaate_core.so" -jar "$d/bench.jar"
java -Xmx256m -Daate.native.lib="$d/libaate_core.so" -jar "$d/bench.jar"
