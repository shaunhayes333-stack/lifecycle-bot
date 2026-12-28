// Host JVM differential and allocation benchmark for the actual Kotlin oracle and actual JNI wrapper.
// Compile alongside production CoinTapeWindow9838 and NativeCore9765; an isolated tape API stub is
// sufficient for this seam, because packedFromPrints9864 receives the same chronological snapshot.
package com.lifecyclebot.v3.scoring
import com.lifecyclebot.engine.truth.TradeTape8100.Print8128
import com.lifecyclebot.engine.truth.NativeCore9765
import java.lang.management.ManagementFactory
import java.util.Random

private val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
private var sink = 0L
private fun bench(name:String, n:Int, block:(Int)->CoinTapeWindow9838.Window?) {
    repeat(3000) { sink = sink xor (block(it)?.tradedBars?.toLong() ?: -1L) }
    val alloc0 = bean.getThreadAllocatedBytes(Thread.currentThread().id)
    val cpu0 = bean.currentThreadCpuTime
    val elapsed0 = System.nanoTime()
    repeat(n) { val w=block(it); sink = sink xor (w?.whaleMinSol?.toRawBits() ?: -1L) }
    val elapsed=(System.nanoTime()-elapsed0).toDouble()/n
    val cpu=(bean.currentThreadCpuTime-cpu0).toDouble()/n
    val alloc=(bean.getThreadAllocatedBytes(Thread.currentThread().id)-alloc0).toDouble()/n
    println("$name cpu_ns=$cpu wall_ns=$elapsed alloc_bytes=$alloc")
}
private val end=1_800_000_000_000L
private val now=end+9_000L
private val start=end-900_000L
private fun make(r:Random,n:Int):List<Print8128> {
    return List(n) {
        val at = when(r.nextInt(20)) {0 -> start-1; 1 -> end; 2 -> end+1; else -> start+r.nextInt(30)*30_000L+r.nextInt(4) }
        val px = when(r.nextInt(23)) {0 -> Double.NaN; 1 -> Double.POSITIVE_INFINITY; 2 -> 0.0; 3 -> -0.1; else -> r.nextDouble()+0.01}
        val sol = when(r.nextInt(23)) {0 -> Double.NaN; 1 -> Double.POSITIVE_INFINITY; 2 -> -0.0; 3 -> -0.1; 4 -> Double.MAX_VALUE; else -> r.nextInt(23)*0.1}
        Print8128(at,px,sol,r.nextBoolean(),priceOnly=r.nextInt(15)==0)
    }.sortedBy { it.atMs }
}
fun main() {
    check(NativeCore9765.loaded()) { "native ABI absent: " + NativeCore9765.why }
    val r=Random(9864)
    var present=0
    repeat(20_000) {
        val x=make(r,r.nextInt(801))
        val expected=CoinTapeWindow9838.of(x,now)
        val actual=CoinTapeWindow9838.packedFromPrints9864(x,now)
        check(actual.valid && CoinTapeWindow9838.same9864(expected,actual.window)) {"parity at $it"}
        if(expected!=null) present++
    }
    val chronology=(0 until 30).map { Print8128(start+it*30_000L+17,1.0+it,0.1,true) }
    check(!CoinTapeWindow9838.packedFromPrints9864(chronology.reversed(),now).valid)
    check(CoinTapeWindow9838.same9864(CoinTapeWindow9838.of(chronology,now),
        CoinTapeWindow9838.packedFromPrints9864(chronology,now).window))
    val alias=DoubleArray(212)
    check(NativeCore9765.coinWindow(LongArray(8),2,alias,alias)<0)
    check(NativeCore9765.coinWindow(LongArray(7),2,DoubleArray(2),DoubleArray(212))<0)
    check(NativeCore9765.coinWindow(LongArray(8),2,DoubleArray(2),DoubleArray(211))<0)
    println("PARITY=20000 chronologically stable randomized paths; nonempty=$present; order/length/alias fallbacks pass")
    for(n in listOf(32,128,512,800)) {
        val paths=Array(128){make(r,n)}
        repeat(3) {
            bench("kotlin_n$n",8000){CoinTapeWindow9838.of(paths[it and 127],now)}
            bench("rust_wrap_n$n",8000){val x=CoinTapeWindow9838.packedFromPrints9864(paths[it and 127],now);check(x.valid);x.window}
        }
    }
    println("sink=$sink")
}
