package android.os

/** The JVM has no shared memory: NativeMemory9729 takes its own scratch-file block here, as it does on an old phone. */
object Build { object VERSION { const val SDK_INT: Int = 0 } }

class SharedMemory private constructor() {
    fun mapReadWrite(): java.nio.ByteBuffer = throw UnsupportedOperationException("no shared memory on the JVM")
    fun close() {}
    companion object { fun create(name: String, size: Int): SharedMemory = throw UnsupportedOperationException("$name:$size") }
}
