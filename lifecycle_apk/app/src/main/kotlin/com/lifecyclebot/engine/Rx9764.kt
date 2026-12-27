package com.lifecyclebot.engine

import java.util.concurrent.ConcurrentHashMap

/**
 * V5.0.9764 §A_FIXED_PATTERN_IS_COMPILED_ONCE — owner, 27 Dec: "need more changes like this that will boost the mechanicals".
 * About 180 places compiled a fixed regex on every call; naming one refused gate (FdgGate8365.gateKey8392) compiled three. On
 * Android each compile also holds native memory that only a collection gives back. The text is a literal in the source, so the
 * store holds one entry a literal and cannot grow. A Regex is immutable and safe to share; the match is the same.
 */
internal object Rx9764 {
    private val plain = ConcurrentHashMap<String, Regex>(256)
    private val withOptions = ConcurrentHashMap<Pair<String, Set<RegexOption>>, Regex>(32)

    fun of(pattern: String): Regex = plain[pattern] ?: Regex(pattern).let { plain.putIfAbsent(pattern, it) ?: it }

    fun of(pattern: String, option: RegexOption): Regex = of(pattern, setOf(option))

    fun of(pattern: String, options: Set<RegexOption>): Regex {
        val key = pattern to options
        return withOptions[key] ?: Regex(pattern, options).let { withOptions.putIfAbsent(key, it) ?: it }
    }

    /** [text] with every char outside A-Z, 0-9 and _ made '_'; the same string back when there is none. */
    fun upperName(text: String): String {
        var i = 0
        while (i < text.length && plainUpper(text[i])) i++
        if (i == text.length) return text
        val out = text.toCharArray()
        while (i < out.size) { if (!plainUpper(out[i])) out[i] = '_'; i++ }
        return String(out)
    }

    /** Index after the first `_dddd` tag at or after [from] that ends a name (next char '_' or the end); -1 when there is none. */
    fun versionTagEnd(text: String, from: Int = 0): Int {
        var i = from
        while (i <= text.length - 5) {
            if (text[i] == '\n') return -1
            if (text[i] == '_' && fourDigits(text, i + 1) && (i + 5 == text.length || text[i + 5] == '_')) return i + 5
            i++
        }
        return -1
    }

    /** Index after the first `_dddd` in [text] whose last digit stands at [lastAt] or later; -1 when there is none. */
    fun tagEndingFrom(text: String, lastAt: Int): Int {
        var i = maxOf(0, lastAt - 4)
        while (i <= text.length - 5) { if (text[i] == '_' && fourDigits(text, i + 1)) return i + 5; i++ }
        return -1
    }

    private fun fourDigits(t: String, at: Int): Boolean = t[at] in '0'..'9' && t[at + 1] in '0'..'9' && t[at + 2] in '0'..'9' && t[at + 3] in '0'..'9'

    private fun plainUpper(c: Char): Boolean = c in 'A'..'Z' || c in '0'..'9' || c == '_'

    internal fun size(): Int = plain.size + withOptions.size
}
