package com.lifecyclebot.network

/** A bounded proof for the compact RPC envelope. All other layouts take the ordinary JSON path. */
internal object LogsEnvelope9290 {
    private const val START = """{"jsonrpc":"2.0","method":"logsNotification","params":{"result":{"context":{"slot":"""
    private const val VALUE = """},"value":{"""
    private const val SIGNATURE = """"signature":""""
    private const val ERROR = """"err":"""

    fun failed(text: String): Boolean {
        if (!text.startsWith(START)) return false
        val limit = minOf(text.length, 384)
        var i = START.length
        val slot = i
        while (i < limit && text[i] in '0'..'9') i++
        if (i == slot || !text.startsWith(VALUE, i)) return false
        i += VALUE.length
        if (text.startsWith(SIGNATURE, i)) {
            i += SIGNATURE.length
            val start = i
            while (i < limit && (text[i] in 'a'..'z' || text[i] in 'A'..'Z' || text[i] in '0'..'9')) i++
            if (i == start || !text.startsWith("\",", i)) return false
            i += 2
        }
        if (!text.startsWith(ERROR, i)) return false
        return text.getOrNull(i + ERROR.length) == '{'
    }
}
