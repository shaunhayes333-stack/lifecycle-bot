package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.PendingVectors9497
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9498RevisionTest {
    @Test fun frozenRevisionsKeepExactBitsOriginalIndicesAndTail() {
        val writer = PendingVectors9497()
        val names = listOf("a", "missing", "b", "short")
        val dict = linkedMapOf("b" to 0)
        val e = doubleArrayOf(1.0, 2.0)
        val scales = DoubleArray(19) { Math.nextUp(0.123456789 + it) }
        scales[9] = Double.NaN
        val row = JSONObject(writer.encode("{\"bs\":[1],\"k\":\"key\"}",dict,names,
            doubleArrayOf(Math.PI,Double.NaN,Double.MIN_VALUE), doubleArrayOf(Math.E),
            doubleArrayOf(0.123456789123,0.6,Double.POSITIVE_INFINITY),
            listOf(e,e,doubleArrayOf(Math.nextUp(1.0), Double.NaN)),
            PendingVectors9497.Revision(scales, intArrayOf(5,4))) { e })
        assertEquals("key",row.getString("k"))
        assertFalse(row.has("pr8076"))
        assertEquals(listOf("b","a"),dict.keys.toList())
        assertEquals("[1,0]",row.getJSONArray("i").toString())
        assertEquals("[5,-1]",row.getJSONArray("sc").toString())
        assertEquals(Math.PI,row.getJSONArray("x").getDouble(0),0.0)
        assertEquals(Double.MIN_VALUE,row.getJSONArray("x").getDouble(1),0.0)
        assertEquals(Math.E,row.getJSONArray("pr").getDouble(0),0.0)
        assertTrue(row.getJSONArray("pr").isNull(1))
        assertEquals(0.123456789123,row.getJSONArray("pw").getDouble(0),0.0)
        assertTrue(row.getJSONArray("pw").isNull(1))
        assertTrue(row.getJSONArray("ee8372").isNull(0))
        val edge = row.getJSONArray("ee8372").getJSONArray(1)
        assertEquals(Math.nextUp(1.0),edge.getDouble(0),0.0)
        assertTrue(edge.isNull(1))
        val rs = row.getJSONArray("rs")
        assertEquals(11, rs.length())
        listOf(0,1,2,3,8,9,10,11,16,17,18).forEachIndexed { j, i ->
            if (i == 9) assertTrue(rs.isNull(j)) else assertEquals(scales[i], rs.getDouble(j),0.0)
        }
        val p = JSONObject(writer.encode("{}", dict,names,doubleArrayOf(Math.PI),null,null, emptyList()) { null })
        assertFalse(p.has("rs"))
        assertFalse(p.has("sc"))
        assertEquals(3.14159,p.getJSONArray("x").getDouble(0),0.0)
    }

    @Test fun sparseRevisionWithNoVotesStillKeepsMissingLaneScales() {
        val w = PendingVectors9497()
        for (n in listOf(10,0,1)) {
            val x = JSONObject(w.encode("{}", linkedMapOf(), List(n) { "v$it" }, DoubleArray(n),
                null,null,emptyList(),PendingVectors9497.Revision(null,null)) { null })
            assertEquals(4*n+3,x.getJSONArray("rs").length())
            assertEquals(n,x.getJSONArray("sc").length())
            assertEquals(n,x.getJSONArray("ee8372").length())
            for (i in 0 until 4*n+3) assertTrue(x.getJSONArray("rs").isNull(i))
        }
    }
}
