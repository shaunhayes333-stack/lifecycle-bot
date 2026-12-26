"""Ledger restart invariants. No Android dependencies, signing, transport or external IO.
Compile the complete ledger, substituting only its external collaborators.
The optional private file supplies identity only. State, times and callbacks are synthetic.
"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

def run(args):
    path = args.root / "lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/network/SignedTxLedger8085.kt"
    src = path.read_text()
    cp = os.pathsep.join(str(j) for j in sorted(args.deps_dir.glob("*.jar")))
    with tempfile.TemporaryDirectory() as d:
        tmp = Path(d)
        (tmp/"Ledger.kt").write_text(src + """
object SolanaWallet { class DuplicateOrderPrevented8085(sig:String, side:String):Exception() }
""")
        (tmp/"Engine.kt").write_text("""package com.lifecyclebot.engine
import com.lifecyclebot.network.SignedTxLedger8085.Entry
object ForensicLogger { fun lifecycle(vararg x:Any){} }
object PipelineHealthCollector { fun labelInc(x:String){} }
object CostLanding8169 { class LandRow8169(vararg x:Any) }
object PumpLanding8288 { class Row8288(vararg x:Any) }
object RunnerLive8153 {
    var recovered:(Entry)->Unit={}
    fun signed9043(e:Entry)=true
    fun ledgerState9043(e:Entry) {}
    fun recovered9043(e:Entry)=recovered(e)
}
object Settlement8418 { fun liveOwnerOf8418(m:String)="" }
object SellLanding8368 { fun mergeDetail8368(a:String,b:String)=b }
object LandingMeter8169 { fun noteBuyUnlanded8169(a:String,b:Long){} }
""")
        (tmp/"Sell.kt").write_text("""package com.lifecyclebot.engine.sell
object SellRouteEndpoint8144 {
    enum class Route8144 { PUMPPORTAL,RAYDIUM,JUPITER }
    enum class Failure8144 { UNLANDED }
    fun record8144(vararg x:Any){}
    fun landed8164(vararg x:Any){}
}
object SellRouteSpine8144 { fun onPhase8144(vararg x:Any){} }
object EmergencySellRoute8308 { fun onSellState8308(vararg x:Any){} }
""")
        (tmp/"Truth.kt").write_text("""package com.lifecyclebot.engine.truth
object ExitTelemetryStamper6732 { fun noteBroadcast7807(x:String){} }
object ExitStageTiming7876 { fun onPhase(vararg x:Any){} }
object ExecTrace9087 {
    val ordinary=mutableListOf<String>()
    val partial=mutableListOf<List<Any>>()
    fun onTx9087(vararg x:Any){ordinary.add(x[5].toString())}
    fun confirmedPartial(vararg x:Any){partial.add(x.toList())}
}
object WorkerBudget9574 { fun onTx9574(vararg x:Any){} }
object LaunchCohort8173 { fun noteBuyOutcome8173(vararg x:Any){} }
object LaunchSniper8748 {
    class DispatchRefused9043(s:String):Exception()
    fun dispatchRefusal9043(s:String,t:Long):String?=null
}
""")
        (tmp/"Cases.kt").write_text(CASES)
        subprocess.run(["java","-Xmx512m","-cp",cp,"org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib","-no-reflect","-nowarn","-classpath",cp,"-d",d,*tmp.glob("*.kt")],check=True)
        command=["java","-cp",d+os.pathsep+cp,"CasesKt"]
        failed = False
        for cohort in args.identities or [None]:
            print("cohort", cohort.name if cohort else "generated", flush=True)
            result = subprocess.run(command + ([str(cohort)] if cohort else []))
            failed |= result.returncode != 0
        if failed:
            raise SystemExit(1)

CASES = r'''import com.lifecyclebot.network.SignedTxLedger8085 as L
import com.lifecyclebot.network.SignedTxLedger8085.State as S
import com.lifecyclebot.engine.RunnerLive8153
import java.io.File

fun resetLedger() { L.persister=null; L.resetForTest() }
fun row(id:String, state:S=S.CONFIRMED, pid:String="lot", side:String="SELL", mint:String="mint") =
    L.Entry(id,"bytes","hash",mint,side,9L,pid,"attempt","route",1L,state,2L,"provider","ok",4L)
fun main(args:Array<String>) {
    var total=0
    var failures=0
    fun test(name:String, block:()->Boolean) {
        resetLedger()
        RunnerLive8153.recovered={}
        total++
        val ok=try {block()} catch(t:Throwable) { t.printStackTrace(); false }
        if (!ok) failures++
        println((if(ok) "PASS " else "FAIL ")+name)
    }
    val data=if(args.isEmpty()) (0..52).map { listOf("sig"+it,"m"+it,"pid"+it,if(it%2==0)"SELL" else "BUY") }
        else File(args[0]).readLines().map {it.split('\t')}
    val records=data.map { row(it[0],pid=it[2],side=if(it[3]=="PARTIAL_SELL") "SELL" else it[3],mint=it[1]) }
    val lines=records.map { L.encode(it) }
    val pending=L.encode(row("first",S.ACCEPTED))
    test("first_write_preserves_suffix") {
        var disk=listOf<String>()
        L.persister={rs->disk=rs.map { L.encode(it) }}
        val count=L.restore(listOf(pending)+lines) {
            L.transition(it.signature,S.CONFIRMED,nowMs=3L)
        }
        resetLedger()
        L.restore(disk)
        var matched=0
        records.forEachIndexed { i,e ->
            val got=L.get(e.signature)
            val same=got!=null && got.mint==e.mint && got.positionId==e.positionId && got.side==e.side &&
                got.state==S.CONFIRMED && got.signedB64.isEmpty() && got.submittedAtMs8087==4L
            if(same) matched++
            if(args.isNotEmpty()) println("identity\t"+i+"\t"+same)
        }
        println("restart matched="+matched+"/"+records.size)
        count==records.size+1 && matched==records.size && L.get("first")?.state==S.CONFIRMED
    }
    test("rung_hook_uses_complete_snapshot") {
        val rung=pending.replace("|attempt|","|RUNG9043:one|")
        var seen=0
        RunnerLive8153.recovered={seen=L.allRows8144().size}
        L.restore(listOf(rung,lines.first()))
        seen==2
    }
    test("callbacks_run_outside_monitor") {
        var unlocked=false
        L.restore(listOf(pending)){ unlocked=!Thread.holdsLock(L) }
        unlocked
    }
    test("exception_does_not_skip_next") {
        val order=mutableListOf<String>()
        L.restore(listOf(pending,L.encode(row("other",S.ACCEPTED)))){order+=it.signature;error("sink unavailable")}
        order==listOf("first","other")
    }
    test("duplicate_restore_and_malformed") {
        var count=0
        L.restore(listOf("bad",pending,pending)){count++}==1 && L.restore(listOf(pending)){count++}==0 && count==1
    }
    test("legacy_14_and_15") {
        val old="s|bytes|bh|m|BUY|8|p|i|r|1|ACCEPTED|2|a|ok"
        L.decode(old)?.submittedAtMs8087==0L && L.decode(old+"|9")?.submittedAtMs8087==9L
    }
    test("legacy_booking") {
        val old="s||bh|m|BUY|8|p|i|r|1|CONFIRMED|2|a|ok;BOOKED_8418|9"
        L.isBooked8418(L.decode(old)!!)
    }
    test("multiline_detail_is_one_row") {
        val r=row("s").apply{detail="RPC\r\nmulti|line\\end"}
        val l=L.encode(r)
        l.lines().size==1 && L.decode(l)?.detail==r.detail
    }
    test("attempt_delimiters_and_literal_escape") {
        val r=L.Entry("s","bytes","hash","m","BUY",8L,"p","a|b%7C\\n","r",1,S.ACCEPTED,2)
        val restored=L.decode(L.encode(r))!!
        restored.intentId==r.intentId && restored.signedB64=="bytes"
    }
    test("reason_is_not_a_booking") {
        !L.isBooked8418(row("s").apply {detail="UNBOOKED_8418_RETRY"})
    }
    test("marker_survives_transition") {
        L.restore(listOf(pending))
        L.markBooked8418("first",8L)
        L.transition("first",S.CONFIRMED,"parsed",nowMs=9L)
        val l=L.encode(L.get("first")!!)
        resetLedger()
        L.restore(listOf(l))
        L.isBooked8418(L.get("first")!!) && L.confirmedUnbooked8418().isEmpty()
    }
    test("unresolved_not_trimmed_no_resolved_bytes") {
        val keep=row("keep",S.ACCEPTED)
        val rows=L.durableRows8094((1..500).map { row("r"+it,pid="") }+keep)
        rows.size==61 && keep in rows && rows.none{!it.unresolved && "bytes" in L.encode(it)}
    }
    test("recovered_signed_cannot_submit") {
        L.restore(listOf(L.encode(row("s",S.SIGNED,side="BUY"))))
        val entry=L.get("s")!!
        !L.mayRebroadcast9043(entry) && runCatching {L.transition("s",S.SUBMIT_ATTEMPTED)}.isFailure && entry.state==S.SIGNED
    }
    test("trim_prefers_resolved_history") {
        val old=row("owed")
        val history=(1..65).map{row("h"+it,pid="").apply{updatedAtMs=it+10L}}
        L.durableRows8094(history+old).any { it.signature==old.signature && it.positionId==old.positionId }
    }
    test("memory_prefers_resolved_history") {
        L.restore(listOf(L.encode(row("owed")))+(1..399).map {L.encode(row("h"+it,pid="").apply{updatedAtMs=it+10L})})
        L.record("extra","bytes","h",null,500L)
        L.get("owed")!=null && L.allRows8144().size==400
    }
    test("bounded_review_is_not_a_second_replay_window") {
        val many=(1..400).map { row("c"+it).apply{updatedAtMs=it.toLong()} }
        val disk=L.durableRows8094(many+row("pending",S.ACCEPTED)).map { L.encode(it) }
        val scheduled=mutableListOf<String>()
        L.restore(disk){scheduled+=it.signature}
        val automatic=L.confirmedUnbooked8418().map{it.signature}.toSet()
        val expected=(341..400).map{"c"+it}.toSet()
        println("pressure disk="+disk.size+" automatic="+automatic.size+" callbacks="+scheduled.size)
        disk.size==121 && automatic==expected && scheduled==listOf("pending") &&
            L.allRows8144().size==61 && L.get("c340")==null &&
            disk.count{it.contains("bytes")}==1
    }
    test("review_survives_second_write_without_automatic_authority") {
        val many=(1..61).map { row("c"+it).apply{updatedAtMs=it.toLong()} }
        L.restore(L.durableRows8094(many).map{L.encode(it)})
        var disk=listOf<String>()
        L.persister={disk=it.map { entry -> L.encode(entry) }}
        L.markBooked8418("c61",100L)
        resetLedger()
        L.restore(disk)
        disk.any{it.startsWith("c1|")} && L.get("c1")==null && L.confirmedUnbooked8418().size==59
    }
    test("booked_and_entry_history_never_create_debt") {
        val history=(1..120).map {row("s"+it, pid=if(it<=60) "" else "owned").apply{updatedAtMs=it.toLong()} }
        L.restore(history.map{ L.encode(it) })
        for(i in 61..120) L.markBooked8418("s"+i,i.toLong())
        L.durableRows8094(L.allRows8144()).size==60 && L.confirmedUnbooked8418().isEmpty()
    }
    test("durable_writer_failure_propagates") {
        L.persister={error("forced writer failure")}
        val thrown=runCatching{L.record("fresh","bytes","hash",null,nowMs=7L,requireDurable=true)}.exceptionOrNull()
        thrown?.message=="forced writer failure" && L.get("fresh")?.state==S.SIGNED
    }
    test("concurrent_restore_one_callback_per_signature") {
        val saved=(1..100).map{L.encode(row("a"+it,S.ACCEPTED))}
        val calls=java.util.concurrent.ConcurrentLinkedQueue<String>()
        val start=java.util.concurrent.CountDownLatch(1)
        val workers=(1..8).map{Thread{start.await();L.restore(saved){calls.add(it.signature)}}.apply{start()}}
        start.countDown()
        workers.forEach{it.join()}
        calls.size==100 && calls.toSet().size==100 && L.unresolved().size==100
    }
    test("provider_message_cannot_acknowledge_a_lot") {
        L.restore(listOf(pending))
        L.transition("first",S.CONFIRMED,"NOT_BOOKED_8418",nowMs=9L)
        val disk=L.encode(L.get("first")!!)
        resetLedger()
        L.restore(listOf(disk))
        L.confirmedUnbooked8418().singleOrNull()?.signature=="first"
    }
    test("reserved_field_in_legacy_detail_is_literal") {
        val old="s||bh|m|BUY|8|p|abc%7C|r|1|CONFIRMED|2|a|ok%0A|9"
        val e=L.decode(old)!!
        e.intentId=="abc%7C" && e.detail=="ok%0A" && L.decode(L.encode(e))?.intentId==e.intentId
    }
    test("all_persisted_states_roundtrip") {
        S.values().all { state ->
            val before=row("sig",state)
            val after=L.decode(L.encode(before))!!
            after.state==state && after.signedB64==(if(before.unresolved)"bytes" else "") &&
                before.intentId==after.intentId && before.rawQty==after.rawQty &&
                before.updatedAtMs==after.updatedAtMs && before.acceptedBy==after.acceptedBy
        }
    }
    test("first_worker_persists_on_another_thread") {
        var persisted=0
        L.persister={persisted=it.size}
        L.restore(listOf(pending)+lines) { e ->
            val worker=Thread{L.transition(e.signature,S.CONFIRMED,nowMs=3L)}
            worker.start()
            worker.join(3000)
        }
        persisted==records.size+1
    }
    test("separate_unresolved_and_review_populations") {
        val open=(1..72).map {row("pending"+it,S.OUTCOME_UNKNOWN)}
        val done=(1..300).map {row("done"+it).apply {updatedAtMs=it.toLong()}}
        val disk=L.durableRows8094(open+done)
        val blob=disk.joinToString("\n"){ L.encode(it) }
        val callbacks=mutableListOf<String>()
        L.restore(blob.split('\n')){callbacks+=it.signature}
        println("pressure synthetic bytes="+blob.toByteArray().size+" callbacks="+callbacks.size)
        callbacks.toSet()==open.map{it.signature}.toSet() && callbacks.size==72 &&
            L.unresolved().size==72 && L.confirmedUnbooked8418().size==60 &&
            L.unresolved().all {it.signedB64=="bytes"}
    }
    val clocks=com.lifecyclebot.engine.truth.ExecTrace9087
    fun slice(id:String,lot:String="lot",call:Long=15L):L.Entry {
        val intent=L.Intent("A","SELL",9L,lot,"","JUPITER")
        intent.partialCall=L.PartialCall("A","lot",1L,call,"TOKEN","RUNG")
        return L.record(id,"bytes","block",intent,nowMs=20L)
    }
    test("partial_keeps_first_call_and_confirmation_before_booking") {
        val entry=slice("slice1")
        slice("slice1",call=19L)
        L.transition("slice1",S.SUBMIT_ATTEMPTED,nowMs=45L)
        L.transition("slice1",S.OUTCOME_UNKNOWN,nowMs=50L)
        L.transition("slice1",S.CONFIRMED,nowMs=90L)
        L.transition("slice1",S.CONFIRMED,nowMs=120L)
        L.markBooked8418("slice1",nowMs=200L)
        clocks.partial.filter{it[9]=="slice1"}==listOf(listOf("A","lot",1L,"TOKEN","RUNG",15L,20L,45L,90L,"slice1","JUPITER")) &&
            "slice1" !in clocks.ordinary && entry.updatedAtMs==200L && entry.intentId==""
    }
    test("foreign_partial_cannot_steal_full_trace") {
        slice("wrong","another")
        L.transition("wrong",S.SUBMIT_ATTEMPTED,nowMs=21L)
        L.transition("wrong",S.CONFIRMED,nowMs=24L)
        "wrong" !in clocks.ordinary && clocks.partial.none{it[9]=="wrong"}
    }
    test("full_sale_and_buy_keep_original_observer") {
        listOf("SELL","BUY").all { side ->
            val id="plain"+side
            L.record(id,"bytes","block",L.Intent("A",side,9L,"lot"),nowMs=20L)
            L.transition(id,S.SUBMIT_ATTEMPTED,nowMs=25L)
            L.transition(id,S.CONFIRMED,nowMs=30L)
            clocks.ordinary.count{it==id}==2 && clocks.partial.none{it[9]==id}
        }
    }
    test("late_recovery_cannot_reconstruct_a_missing_call") {
        val e=slice("lateSlice")
        L.transition("lateSlice",S.SUBMIT_ATTEMPTED,nowMs=21L)
        val copy=L.decode(L.encode(e))!!
        copy.partialCall==null && copy.state==S.SUBMIT_ATTEMPTED && copy.submittedAtMs8087==21L &&
            copy.intentId==e.intentId && copy.positionId==e.positionId && clocks.partial.none{it[9]=="lateSlice"}
    }
    println("checks="+total+" failed="+failures)
    check(failures==0)
}
'''
if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--root",type=Path,default=Path(__file__).resolve().parents[2])
    parser.add_argument("--deps-dir",type=Path,required=True)
    parser.add_argument("--identities",type=Path,nargs="+")
    run(parser.parse_args())
