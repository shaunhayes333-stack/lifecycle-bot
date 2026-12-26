"""Exercise source-extracted receipt recovery and locked canonical mutations without Android or a network.
Run the same harness with --root PATH to compare an unmodified tree. Fail on any broken invariant.
"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

def part(s, start, end):
    i = s.index(start)
    return s[i:s.index(end, i)]

def write_sources(root, tmp):
    engine = root / 'lifecycle_apk/app/src/main/kotlin/com/lifecyclebot/engine'
    def read(name):
        return (engine / (name + '.kt')).read_text()
    verifier = read('TradeVerifier')
    settlement = read('Settlement8418')
    recovery = read('ReceiptBooking8418')
    # Real checkpoint logic and bookSell. No runtime BUY mutation or live collaborators.
    (tmp/'Book.kt').write_text(part(recovery, 'package ', '        override fun creditBuy') +
        part(recovery,'        override fun creditBuy', 'String {') + 'String = error("unexpected buy")\n' +
        recovery[recovery.index('        override fun bookSell'):])
    (tmp/'Settlement.kt').write_text("""
package com.lifecyclebot.engine
import java.math.BigInteger
object TradeVerifier {
""" + part(verifier, '    enum class Outcome', '    // ─') + """
}
object Settlement8418 {
""" + part(settlement, '    data class Fill8418', '    /**\n') + '\n}')
    (tmp/'Zero.kt').write_text("""
package com.lifecyclebot.engine.sell
object ZeroProceedsSale9128 { fun proven9128(sig:String) = sig == "zero" }
""")
    (tmp/'Ledger.kt').write_text("""
package com.lifecyclebot.network
object SignedTxLedger8085 {
    data class Entry(val signature:String,val mint:String,val side:String,val positionId:String,val intentId:String="")
    var entry:Entry?=null
    fun get(sig:String) = entry?.takeIf { it.signature == sig }
    fun isBooked8418(row:Entry) = false
    fun markBooked8418(sig:String) = false
}
""")
    receipt = read('truth/CanonicalPartialReceipt8527')
    (tmp/'Receipt.kt').write_text((part(receipt,'package ','        fun capture8527(ts:') +
        part(receipt,'        fun fromApplied8527(', '/** A native book')).replace('import com.lifecyclebot.data.TokenState',''))
    canon = read('truth/CanonicalPositionAuthority6441')
    mirror = read('truth/ExecutorCanonicalMirror6442')
    assert 'result == CanonicalPositionAuthority6441.MutateResult.APPLIED || result == CanonicalPositionAuthority6441.MutateResult.DUPLICATE' in mirror
    (tmp/'Truth.kt').write_text("""
package com.lifecyclebot.engine.truth
import java.math.BigInteger
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
enum class AssetClass { SOLANA_TOKEN }
object ForensicLogger { fun lifecycle(a:String,b:String) {} }
object PipelineHealthCollector { fun labelInc(s:String) {} }
object PositionStateLedger6454 { fun onPartial(p:String) {} }
object LockedEntryMetrics6634 { fun unlock6634(p:String,r:String) {} }
object CanonicalPositionAuthority6441 {
    val positions = ConcurrentHashMap<String, Position>()
    val mutationKeys = ConcurrentHashMap<String,Long>()
    val lock = ReentrantLock()
    val muts=AtomicLong()
    val invariantViolations=AtomicLong()
    val duplicates=AtomicLong()
    val paperCashSol = java.util.concurrent.atomic.AtomicReference(0.0)
    fun settleCostToReceipt9728(pid:String) = false
""" + part(canon,'    enum class Lifecycle', '    /** An aggregate legacy') +
    part(canon,'    enum class MutateResult','\n') + '\n' +
    part(canon,'    fun getPosition(positionId:', '\n') + '\n' +
    part(canon,'    fun addToPosition6486(', '    /**\n     * V5.0.9728') +
    part(canon,'    fun partialSell(', '    internal fun entryReservation9527') +
    part(canon,'    private fun isDuplicate(', '    // ─') + """
}
object ExecutorCanonicalMirror6442 {
    var before:()->Unit={}
    var after:()->Unit={}
    fun positionIdOf(m:String,p:Boolean):String=error("missing id")
    fun sellIdempotencyKey(p:String,g:Long):String=error("missing key")
    fun modeName(p:Boolean)=if(p) "paper" else "live"
""" + part(mirror,'    fun mirrorSell(', '            sellsMirrored.incrementAndGet()').replace(
    'val result = CanonicalPositionAuthority6441.partialSell(', 'before()\n            val result = CanonicalPositionAuthority6441.partialSell(') + """
            after()
            result == CanonicalPositionAuthority6441.MutateResult.APPLIED || result == CanonicalPositionAuthority6441.MutateResult.DUPLICATE
        } catch (e:Exception) { false }
    }
}
object EconomicEventSchema6464 {
    data class Event(val key:String,val partial:Boolean,val sold:BigInteger,val pre:BigInteger,val cost:Double,val cash:Double)
    val events=java.util.concurrent.CopyOnWriteArrayList<Event>()
    fun recordSell(mode:String,positionId:String,mint:String,symbol:String,idempotencyKey:String,partial:Boolean,
        soldQty:BigInteger,preRemainingQty:BigInteger,preRemainingCostBasisSol:Double,grossProceedsSol:Double,
        exitFeesSol:Double,confirmedSignature8422:String,exitReason8422:String) {
        events.add(Event(idempotencyKey,partial,soldQty,preRemainingQty,preRemainingCostBasisSol,grossProceedsSol))
    }
}
""")
    (tmp/'Test.kt').write_text(TESTS)

TESTS = """
import com.lifecyclebot.engine.ReceiptBooking8418 as Book
import com.lifecyclebot.engine.TradeVerifier as V
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441 as C
import com.lifecyclebot.engine.truth.CanonicalPositionAuthority6441.MutateResult as R
import com.lifecyclebot.engine.truth.ExecutorCanonicalMirror6442 as M
import com.lifecyclebot.engine.truth.EconomicEventSchema6464 as J
import com.lifecyclebot.network.SignedTxLedger8085 as L
import java.math.BigInteger
fun row()=C.Position("p","live","m","x","EXPRESS","r",1,1.0,BigInteger.TEN,BigInteger.TEN,0.0,0.0,0.0,0.0,6,
    lifecycle=C.Lifecycle.OPEN,lastMutationMs=1,quarantineReason="")
fun sell(key:String, n:Int, cost:Double=n/10.0)=C.partialSell(key,"p",n.toBigInteger(),0.9,cost,0.0,false)
fun recover(sig:String,n:Int)=Book.LiveBooks8418.bookSell("p","m",sig,n.toBigInteger(),0.8)
fun verify(sig:String,mint:String="m",request:String=sig,n:Int=4):String {
    val r=V.SellResult(V.Outcome.LANDED,sig,mint,n.toBigInteger(),0.0,6,800000000L,false,null)
    return Book.onSellReceipt8418("p","m",request,r,false,Book.LiveBooks8418).name
}
fun main() {
    var failures=0
    var total=0
    fun test(name:String, body:()->Boolean) {
        C.mutationKeys.clear(); C.positions["p"]=row(); M.after={}; M.before={}; J.events.clear(); L.entry=null
        val ok=body()
        total++
        if(!ok) failures++
        println((if(ok) "PASS " else "FAIL ") + name)
    }
    test("quantity_above_lot") {
        recover("large",11)=="REFUSED" && C.positions["p"]==row() && J.events.isEmpty()
    }
    test("retry_after_refusal") {
        sell("one",11)==R.INVARIANT_VIOLATION && sell("one",11)==R.INVARIANT_VIOLATION &&
            sell("one",4)==R.APPLIED && sell("one",4)==R.DUPLICATE && C.positions["p"]!!.remainingQtyRaw.toInt()==6
    }
    test("owner_appears_late") {
        C.positions.clear()
        val result=sell("late",4)
        C.positions["p"]=row()
        result==R.UNKNOWN_POSITION && sell("late",4)==R.APPLIED
    }
    test("topup_after_refusal") {
        fun add(q:Int)=C.addToPosition6486("add","p",1.0,q.toBigInteger(),0.01)
        add(0)==R.INVARIANT_VIOLATION && add(3)==R.APPLIED && add(3)==R.DUPLICATE &&
            C.positions["p"]!!.remainingQtyRaw.toInt()==13
    }
    test("fee_after_refusal") {
        C.positions.clear()
        val first=C.bookAppFee8418("fee","p",0.01)
        C.positions["p"]=row()
        first==R.UNKNOWN_POSITION && C.bookAppFee8418("fee","p",0.01)==R.APPLIED &&
            C.bookAppFee8418("fee","p",0.01)==R.DUPLICATE && C.positions["p"]!!.feesSol==0.01
    }
    test("later_close") {
        M.after={ check(sell("other",6)==R.APPLIED) }
        recover("first",4)=="APPLIED" && J.events.single()==J.Event("SELL:p:first",true,4.toBigInteger(),BigInteger.TEN,1.0,0.8)
    }
    test("duplicate_and_other_sale") {
        check(sell("SELL:p:dup",4)==R.APPLIED)
        M.after={ check(sell("other",2)==R.APPLIED) }
        recover("dup",4)=="DUPLICATE" && J.events.isEmpty()
    }
    test("large_partial_duplicate") {
        recover("big",8)=="APPLIED" && recover("big",8)=="DUPLICATE" && J.events.size==1
    }
    test("topup_race_and_retry") {
        M.before={ check(C.addToPosition6486("new","p",2.0,BigInteger.TEN,0.0)==R.APPLIED) }
        val first=verify("race")
        M.before={}
        first=="PENDING" && J.events.isEmpty() && verify("race")=="BOOKED" &&
            J.events.single().pre.toInt()==20 && J.events.single().cost==3.0 && verify("race")=="DUPLICATE"
    }
    test("foreign_mint") { verify("wrong","M")=="PENDING" && J.events.isEmpty() }
    test("foreign_signature") { verify("wrongSig",request="expected")=="PENDING" && J.events.isEmpty() }
    test("wrong_ledger_side") {
        L.entry=L.Entry("cross","m","BUY","p")
        verify("cross")=="PENDING" && J.events.isEmpty()
    }
    test("contradictory_raw_delta") {
        val r=V.SellResult(V.Outcome.LANDED,"raw","m",4.toBigInteger(),0.0,6,800000000L,false,null,
            preTokenRaw7835=BigInteger.TEN,postTokenRaw7835=3.toBigInteger())
        Book.onSellReceipt8418("p","m","raw",r,false,Book.LiveBooks8418).name=="PENDING" &&
            J.events.isEmpty() && Book.onSellReceipt8418("p","m","raw",r.copy(postTokenRaw7835=6.toBigInteger()),
            true,Book.LiveBooks8418).name=="BOOKED" && J.events.size==1
    }
    test("attempt_alias_is_not_a_duplicate_receipt") {
        Book.noteBookedInFlow8418("attempt","firstSig")
        val r=V.BuyResult(V.Outcome.LANDED,"secondSig","m",BigInteger.ONE,1.0,0,2000L,0L,0L,0L,null)
        Book.onBuyReceipt8418("p","attempt","m","secondSig",r,false,Book.LiveBooks8418).name=="PENDING"
    }
    test("wrong_buy_signature") {
        val r=V.BuyResult(V.Outcome.LANDED,"foreign","m",BigInteger.ONE,1.0,0,2000L,0L,0L,0L,null)
        Book.onBuyReceipt8418("","entry","m","wanted",r,false,Book.LiveBooks8418).name=="PENDING"
    }
    test("proven_zero_cash_preserved") {
        val r=V.SellResult(V.Outcome.LANDED,"zero","m",BigInteger.TEN,0.0,6,0L,true,null,
            preTokenRaw7835=BigInteger.TEN,postTokenRaw7835=BigInteger.ZERO)
        Book.onSellReceipt8418("p","m","zero",r,false,Book.LiveBooks8418).name=="BOOKED" &&
            J.events.single().cash==0.0 && C.positions["p"]!!.realizedPnlSol == -1.0
    }
    test("tiny_basis") { Book.soldBasisSol8418(1.0,0.0,BigInteger.TEN.pow(14),BigInteger.ONE)==1e-14 }
    test("unrepresentable_remainder") {
        val q=BigInteger.TEN.pow(18)
        val start=row().copy(originalQtyRaw=q,remainingQtyRaw=q)
        C.positions["p"]=start
        Book.LiveBooks8418.bookSell("p","m","tiny",q-BigInteger.ONE,0.8)=="REFUSED" &&
            C.positions["p"]==start && J.events.isEmpty()
    }
    test("terminal_and_redelivery") {
        verify("end",n=10)=="BOOKED" && verify("end",n=10)=="DUPLICATE" && !J.events.single().partial
    }
    test("parallel_callbacks") {
        val pool=java.util.concurrent.Executors.newFixedThreadPool(8)
        try {
            val values=(1..64).map { pool.submit<String>{recover("parallel",3)} }.map { it.get() }
            values.count{it=="APPLIED"}==1 && values.count{it=="DUPLICATE"}==63 && J.events.size==1
        } finally { pool.shutdownNow() }
    }
    test("bounded_retention") {
        repeat(4030){ Book.noteBookedInFlow8418("", "recent"+it) }
        Book.isBooked8418("", "recent3990") && !Book.isBooked8418("", "recent0")
    }
    println("checks="+total+" failed="+failures)
    check(failures==0)
}
"""
if __name__ == '__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument('--deps-dir', required=True, type=Path)
    args=parser.parse_args()
    cp=os.pathsep.join(map(str, sorted(args.deps_dir.glob('*.jar'))))
    with tempfile.TemporaryDirectory() as d:
        tmp=Path(d)
        write_sources(args.root, tmp)
        subprocess.run(['java','-Xmx512m','-cp',cp,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                        '-nowarn','-no-stdlib','-no-reflect','-classpath',cp,'-d',d,*map(str,tmp.glob('*.kt'))],check=True)
        subprocess.run(['java','-cp',d+os.pathsep+cp,'TestKt'],check=True)
