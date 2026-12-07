package com.lifecyclebot.engine.truth

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONStringer

/** Shared field contract; both writers omit nullable object fields as JSONObject.put does. */
internal interface ObservationCheckpointWriter9325 {
    fun put(name: String, value: Any?): ObservationCheckpointWriter9325
    fun path(name: String, rows: Collection<DoubleArray>): ObservationCheckpointWriter9325
}

/** Compatibility representation for the real restore owner and exceptional platform JSON values. */
internal class ObservationCheckpointTree9325 : ObservationCheckpointWriter9325 {
    val value = JSONObject()
    override fun put(name: String, value: Any?) = apply { this.value.put(name, value) }
    override fun path(name: String, rows: Collection<DoubleArray>) = apply {
        value.put(name, JSONArray().also { path -> rows.forEach { path.put(JSONArray(it)) } })
    }
}

/** Ordinary finite paths go directly to JSON text without boxed numeric-array containers. */
internal class ObservationCheckpointText9325 : ObservationCheckpointWriter9325 {
    private val out = JSONStringer().`object`()
    override fun put(name: String, value: Any?) = apply {
        if (value != null) out.key(name).value(value)
    }
    override fun path(name: String, rows: Collection<DoubleArray>) = apply {
        out.key(name).array()
        for (row in rows) {
            out.array()
            for (value in row) out.value(value)
            out.endArray()
        }
        out.endArray()
    }
    fun finish(): String = out.endObject().toString()
}
