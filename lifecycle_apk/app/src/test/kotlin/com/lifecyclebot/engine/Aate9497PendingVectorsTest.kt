package com.lifecyclebot.engine

import com.lifecyclebot.engine.cortex.PendingVectors9497
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class Aate9497PendingVectorsTest {
    @Test fun alignedSparseRowsAndEdgeOverridesSurviveScratchReuse() {
        val writer = PendingVectors9497()
        val dict = linkedMapOf("prior" to 0)
        val metadata = JSONObject().put("key","a\"}\\\nb").put("selected8196", true).toString()
        val vector = doubleArrayOf(1.0,2.0)
        val saved = writer.encode(metadata, dict, listOf("first","skip","prior","third","short"),
            doubleArrayOf(0.0,Double.NaN,3.14159265,-8.5), doubleArrayOf(4.0), doubleArrayOf(1.0,2.0,0.1),
            listOf(vector,vector,doubleArrayOf(-1.0,Double.NaN))) { vector.copyOf() }
        val next = JSONObject(writer.encode("{}", dict, listOf("other"), doubleArrayOf(Double.POSITIVE_INFINITY),
            null, null, emptyList()) { null })
        val row = JSONObject(saved)
        assertEquals(JSONObject(metadata).getString("key"),row.getString("key"))
        assertTrue(row.getBoolean("selected8196"))
        assertEquals(listOf("prior","first","third"),dict.keys.toList())
        for (key in listOf("i","x","pr8076","pw8076","ee8372")) {
            assertEquals(0,next.getJSONArray(key).length())
            assertEquals(3,row.getJSONArray(key).length())
        }
        assertEquals("[1,0,2]",row.getJSONArray("i").toString())
        assertEquals(3.14159,row.getJSONArray("x").getDouble(1),0.0)
        assertTrue(row.getJSONArray("pr8076").isNull(1))
        assertEquals(0.1,row.getJSONArray("pw8076").getDouble(1),0.0)
        val e = row.getJSONArray("ee8372")
        assertTrue(e.isNull(0))
        assertTrue(e.getJSONArray(1).isNull(1))
        assertEquals(0,e.getJSONArray(2).length())
    }

    @Test fun preservesLegacyDecimalRuleAtEveryMagnitude() {
        val values = ((-320..305).flatMap { n ->
            listOf(1.23456789,-1.23456789,1.0,-1.0).map { it * Math.pow(10.0,n.toDouble()) }
        } + listOf(0.0,-0.0,Double.MAX_VALUE,Double.MIN_VALUE)).toDoubleArray()
        val xs = JSONObject(PendingVectors9497().encode("{}", linkedMapOf(), List(values.size) { "a" },
            values,null,null,emptyList()) { null }).getJSONArray("x")
        assertEquals(values.size,xs.length())
        for ((i,v) in values.withIndex()) {
            val m = kotlin.math.floor(kotlin.math.log10(kotlin.math.abs(v))).toInt()
            val expected = if (m in -12..12) {
                val scale = Math.pow(10.0,(5-m).toDouble())
                Math.round(v*scale) / scale
            } else v
            assertEquals("voter $i",expected,xs.getDouble(i),0.0)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun failedMetadataCannotPublishPartialCheckpoint() {
        PendingVectors9497().encode("null",linkedMapOf(),emptyList(),doubleArrayOf(),null,null,emptyList()) { null }
    }
}
