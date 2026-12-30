"""Execute the exact Kotlin watch decision before the ordinary advisory path."""
from pathlib import Path
import argparse
import subprocess
import tempfile

APK = Path(__file__).resolve().parents[1]
EXECUTOR = APK / "app/src/main/kotlin/com/lifecyclebot/engine/Executor.kt"
START = "        if (liveEntryDecision.mintWatchOnly) {"
END = "        val stylePivotAdvisory = liveEntryDecision.decision"

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deps-dir", required=True, type=Path)
    deps = parser.parse_args().deps_dir.resolve()
    src = EXECUTOR.read_text()
    route = src.index("val liveEntryDecision = LiveStylePivotRouter.route(")
    start = src.index(START, route)
    end = src.index(END, start)
    assert src.index("val effectiveStyleSizeMultiplier", end) < src.index("LiveExecutionGate.tryAcquireBuy(", end)
    block = src[start:end]
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        kotlin = root / "Boundary.kt"
        kotlin.write_text("""
private data class Decision(val originalLane:String,val decision:String,val mintWatchOnly:Boolean)
private data class Ts(val mint:String)
private fun enter(liveEntryDecision:Decision, out:MutableList<String>, admitted9623:Boolean = false): Boolean {
    val ts = Ts("MINT")
    fun emitLiveEntryDecision() { out.add("decision") }
    fun noteAdmittedWatch9623() { out.add("admitted-watch") }
    fun observeOnlyLiveEntry(reason:String,lane:String,label:String):Boolean {
        out.add("$reason:$lane:$label")
        return false
    }
""" + block + """
    out.add("existing-path")
    return true
}
fun main() {
    for (lane in listOf("MOONSHOT","DIP_HUNTER","MANIPULATED")) {
        val out=mutableListOf<String>()
        check(!enter(Decision(lane,"DEFER",true),out))
        check(out == listOf("decision","${lane}_MINT_WATCH_ONLY:$lane:DEFER"))
    }
    // V5.0.9623 (R187): a ticket CandidateAdmission8136 admitted LIVE is counted and goes on to the advisory path
    for (lane in listOf("MOONSHOT","DIP_HUNTER","MANIPULATED")) {
        val out=mutableListOf<String>()
        check(enter(Decision(lane,"DEFER",true),out,admitted9623=true))
        check(out == listOf("admitted-watch","existing-path"))
    }
    // V5.0.9906 (R503): an admitted watch-only ticket still waiting for the coin's own trades is observed only
    com.lifecyclebot.engine.truth.BuyPath9623.waits = true
    for (lane in listOf("MOONSHOT","DIP_HUNTER","MANIPULATED")) {
        val out=mutableListOf<String>()
        check(!enter(Decision(lane,"DEFER",true),out,admitted9623=true))
        check(out == listOf("decision","${lane}_WATCH_WAITS_OWN_TRADES_9906:$lane:DEFER"))
    }
    com.lifecyclebot.engine.truth.BuyPath9623.waits = false
    for (label in listOf("DEFER","BUY")) {
        val out=mutableListOf<String>()
        check(enter(Decision("QUALITY",label,false),out))
        check(out == listOf("existing-path"))
    }
    println("mint watch: 3 observe-only, 3 admitted advisory, 3 admitted waiting and 2 unchanged existing-path controls passed")
}
""")
        stub = root / "Stub.kt"
        stub.write_text("""package com.lifecyclebot.engine.truth
object BuyPath9623 {
    var waits = false
    fun watchWaits9906(mint: String): Boolean = waits && mint == "MINT"
}
""")
        stdlib = deps / "kotlin-stdlib-1.9.24.jar"
        output = root / "test.jar"
        subprocess.run(["java", "-cp", str(deps / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-classpath", str(stdlib), "-d", str(output), str(kotlin), str(stub)], check=True)
        subprocess.run(["java", "-cp", f"{output}:{stdlib}", "BoundaryKt"], check=True)

if __name__ == "__main__":
    main()
