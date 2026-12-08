package org.json

import java.io.StringWriter

/**
 * JVM-test compatibility for Android's JSONStringer return descriptors.
 *
 * Android-compiled production calls fluent methods returning JSONStringer.
 * JSON-java exposes those methods on JSONWriter with JSONWriter returns. Keep
 * its actual serialization, escaping, numbers, validation and exceptions; only
 * adapt the return descriptors. Kotlin test source avoids javac's Android
 * java.base package ownership check. This class is not in the application APK.
 */
class JSONStringer : JSONWriter(StringWriter()) {
    override fun `object`(): JSONStringer { super.`object`(); return this }
    override fun endObject(): JSONStringer { super.endObject(); return this }
    override fun array(): JSONStringer { super.array(); return this }
    override fun endArray(): JSONStringer { super.endArray(); return this }
    override fun key(name: String?): JSONStringer { super.key(name); return this }
    override fun value(value: Any?): JSONStringer { super.value(value); return this }
    override fun value(value: Boolean): JSONStringer { super.value(value); return this }
    override fun value(value: Double): JSONStringer { super.value(value); return this }
    override fun value(value: Long): JSONStringer { super.value(value); return this }

    // JSON-java intentionally returns null until the writer is complete. The
    // erased return preserves that Java contract despite Kotlin's nonnull
    // Any.toString signature; the retained ABI tests check incomplete output.
    override fun toString(): String = desktopReturn(if (mode == 'd') writer.toString() else null)

    @Suppress("UNCHECKED_CAST")
    private fun <T> desktopReturn(value: T?): T = value as T
}
