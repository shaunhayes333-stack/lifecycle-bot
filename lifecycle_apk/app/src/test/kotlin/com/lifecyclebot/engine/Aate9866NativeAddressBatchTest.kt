package com.lifecyclebot.engine

import com.lifecyclebot.engine.truth.AddressMap9729
import com.lifecyclebot.engine.truth.NativeCore9765
import org.junit.Test
import org.junit.Assert.*
import java.util.Random

class Aate9866NativeAddressBatchTest {
    @Test fun exactPublicAddressTextAndBoundsAcrossBatchResidues() {
        val n=24_000; val r=Random(9866); val words=LongArray(4*n){r.nextLong()}
        for(zeros in 0..32) for(w in 0..3) {
            val z=(zeros-8*w).coerceIn(0,8)
            val i=4*zeros+w
            words[i]=if(z==8) 0L else words[i] and (-1L ushr (8*z))
        }
        val out=ByteArray(512*45)
        assertTrue("packaged JNI required", NativeCore9765.loaded())
        assertEquals(NativeCore9765.ABI,NativeCore9765.abi())   // V5.0.9909: the ABI moves with each native addition
        var offset=0
        while(offset<n) {
            val count=minOf(n-offset,1+r.nextInt(512))
            assertEquals(count,NativeCore9765.addressBatch(words,offset*4,count,out))
            for(j in 0 until count) {
                val len=out[j*45].toInt()
                assertTrue(len in 32..44)
                assertEquals(AddressMap9729.encode(words,4*(offset+j)),String(out,j*45+1,len,Charsets.US_ASCII))
            }
            offset+=count
        }
        assertEquals(0,NativeCore9765.addressBatch(words,words.size,0,out))
        for(off in listOf(-4,1,words.size)) assertTrue(NativeCore9765.addressBatch(words,off,1,out)<0)
        for(c in listOf(-1,513)) assertTrue(NativeCore9765.addressBatch(words,0,c,out)<0)
        assertTrue(NativeCore9765.addressBatch(words,0,2,ByteArray(89))<0)
    }
}
