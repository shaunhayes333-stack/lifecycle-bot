package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.RunnerClock9494 as Clock
import org.junit.Assert.*
import org.junit.Test

class Aate9494RunnerClockTest {
    private val path = 1_796_500_000_000L
    private val time = path + 92_000L
    private val price = 5127.532686490373 / (62.76 * 1e9)
    private fun receipt(at: Long = time, received: Long = at + 1500, encoded: String = "0.0|1.0|NaN",
                        n: Int = 1, count: Int = 1, usd: Double = 62.76, born: Long = path + 82463) =
        Clock.Receipt(n, born, at, received, price, usd, encoded, count)
    private fun match(r: Clock.Receipt, t: LongArray = longArrayOf(92_000L), p: DoubleArray = doubleArrayOf(price),
                      live: BooleanArray = booleanArrayOf(true)) =
        Clock.match(r,path,t,p,live,3,400,1e9,5000.0)

    @Test fun differentBirthClocksRetainOneAbsoluteTradeAndItsOwnInputs() {
        val m = match(receipt())!!
        assertEquals(time, path + m.offset)
        assertEquals(price,m.price,0.0)
        assertEquals(1.0,m.features[1],0.0)
        assertTrue(m.features[2].isNaN())
        assertTrue(price * 1e9 * 60.93 < 5000.0)
        assertNull(match(receipt(usd=60.93)))
        assertNull(match(receipt(), t=longArrayOf(time - (path + 82463))))
    }

    @Test fun inconclusiveRecordsNeverMoveToAnotherTrigger() {
        for (r in listOf(receipt(n=2),receipt(count=0),receipt(count=2),receipt(at=time+1),
            receipt(received=time-1),receipt(received=time+15001),receipt(born=time+1),
            receipt(encoded="0.0|1.0"),receipt(encoded="0.0|0.0|0.0"),receipt(encoded="0|1.5|NaN"),
            receipt(encoded="0|401|NaN"),receipt(encoded="0|1|Infinity"),receipt(encoded="0|1|bad")))
            assertNull(match(r))
        assertNull(match(receipt(),live=booleanArrayOf(false)))
        assertNull(match(receipt(),p=doubleArrayOf(price*1.01)))
        assertNull(match(receipt(),longArrayOf(92000,92000),doubleArrayOf(price,price),booleanArrayOf(true,true)))
        assertNotNull(match(receipt(),longArrayOf(92000,92000),doubleArrayOf(price*1.1,price),booleanArrayOf(true,true)))
    }

    @Test fun exchangeRatesMustAlreadyExistAndHaveAnObservedClock() {
        val r = Clock.Rates()
        r.put(time,62.76)
        r.put(time+1,Double.NaN)
        r.put(time+2,-0.5)
        r.put(time+14_400_000,60.93)
        assertNull(r.at(time-1))
        assertEquals(62.76,r.at(time)!!,0.0)
        assertEquals(62.76,r.at(time+120_000)!!,0.0)
        assertNull(r.at(time+120_001))
        assertEquals(60.93,r.at(time+14_400_000)!!,0.0)
    }

    @Test fun lateTriggerUsesOnlyItsOwnEventPrefixWithAlignedColumns() {
        val t = LongArray(5); val p = DoubleArray(5); val v = DoubleArray(5)
        val b = BooleanArray(5); val w = IntArray(5)
        val clocks = longArrayOf(8000, 5000, 5000, 1000, 3000)
        for (i in clocks.indices) {
            val size = Clock.insert(t,p,v,b,w,i,clocks[i],i+1.0,i+2.0,i%2==0,i)
            assertEquals(intArrayOf(1,1,2,1,2)[i],size)
            assertEquals(i,w[size-1])
            assertEquals(clocks[i],t[size-1])
            for (j in 0 until size) assertTrue(t[j] <= clocks[i])
        }
        assertArrayEquals(intArrayOf(3,4,1,2,0),w)
        for (i in w.indices) {
            assertEquals(clocks[w[i]],t[i])
            assertEquals(w[i]+1.0,p[i],0.0)
            assertEquals(w[i]+2.0,v[i],0.0)
            assertEquals(w[i]%2==0,b[i])
        }
    }
}
