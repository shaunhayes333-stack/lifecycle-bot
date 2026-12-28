// Host JVM microbenchmark, not an Android device or trade-profit test.
package com.lifecyclebot.engine.truth
import java.lang.management.ManagementFactory
import java.util.Random
import kotlin.math.abs
private val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
private var sink = 0L
private fun bench(name: String, n:Int, block:(Int)->Long) {
    repeat(10_000) { sink = sink xor block(it) }
    val alloc0 = bean.getThreadAllocatedBytes(Thread.currentThread().id)
    val cpu0 = bean.currentThreadCpuTime
    val elapsed0 = System.nanoTime()
    repeat(n) { sink = sink xor block(it) }
    val elapsed = (System.nanoTime()-elapsed0).toDouble()/n
    val cpu = (bean.currentThreadCpuTime-cpu0).toDouble()/n
    val alloc = (bean.getThreadAllocatedBytes(Thread.currentThread().id)-alloc0).toDouble()/n
    println("$name wall_ns=$elapsed cpu_ns=$cpu alloc_bytes=$alloc")
}
private data class Path(val w:IntArray,val v:DoubleArray,val b:BooleanArray)
private fun ref(p:Path):Set<Int>{
    val gross=HashMap<Int,Double>();val net=HashMap<Int,Double>();val count=HashMap<Int,Int>()
    for(i in p.w.indices){val k=p.w[i];if(k<0)continue;gross[k]=(gross[k]?:0.0)+p.v[i];net[k]=(net[k]?:0.0)+(if(p.b[i])p.v[i] else -p.v[i]);count[k]=(count[k]?:0)+1}
    val out=HashSet<Int>()
    for((k,g) in gross){if((count[k]?:0)<6)continue;val nn=abs(net[k]?:0.0);if(nn<=0.0||g/nn>50.0)out.add(k)}
    return out
}
fun main(){
    check(NativeCore9765.loaded())
    val r=Random(9863)
    val disc=byteArrayOf(189.toByte(),219.toByte(),127,211.toByte(),78,230.toByte(),97,238.toByte())
    val frames=Array(256){ByteArray(180).also{r.nextBytes(it);disc.copyInto(it)}}
    val out=LongArray(8)
    val paths=Array(256){Path(IntArray(512){r.nextInt(100)-1},DoubleArray(512){r.nextDouble()},BooleanArray(512){r.nextBoolean()})}
    repeat(3){
        bench("chain_kotlin",500_000){val b=frames[it and 255];NativePumpTrade9863.kotlinFields(b,out);out[3]}
        bench("chain_rust_wrapper",500_000){NativePumpTrade9863.read(frames[it and 255])!![3]}
        bench("wallet_kotlin",10_000){ref(paths[it and 255]).size.toLong()}
        bench("wallet_rust_wrapper",10_000){val p=paths[it and 255];NativeWalletGrade9863.read(p.w,p.v,p.b,p.w.size){ref(p)}.size.toLong()}
    }
    println("sink=$sink")
}
