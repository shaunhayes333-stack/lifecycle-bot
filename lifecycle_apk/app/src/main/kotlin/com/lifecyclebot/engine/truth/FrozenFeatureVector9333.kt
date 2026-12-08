package com.lifecyclebot.engine.truth

/** Exact sparse storage for an unpublished decision vector; positive zero is the only omitted value. */
internal class FrozenFeatureVector9333 private constructor(
    val size: Int,
    private val indices: IntArray,
    private val values: DoubleArray,
) {
    fun copyInto(target: DoubleArray): DoubleArray {
        require(target.size == size)
        target.fill(0.0)
        for (i in indices.indices) target[indices[i]] = values[i]
        return target
    }

    fun materialize(): DoubleArray = copyInto(DoubleArray(size))

    companion object {
        fun compactOrNull(vector: DoubleArray): FrozenFeatureVector9333? {
            // Short or dense caller vectors keep their original array. The extra two arrays and
            // holder must be justified; normal binned decision vectors are much sparser than this.
            if (vector.size < 64) return null
            var count = 0
            for (value in vector) if (value.toRawBits() != 0L) count++
            if (count > vector.size / 2) return null
            val indices = IntArray(count)
            val values = DoubleArray(count)
            var at = 0
            for (i in vector.indices) {
                val value = vector[i]
                if (value.toRawBits() != 0L) {
                    indices[at] = i
                    values[at++] = value
                }
            }
            return FrozenFeatureVector9333(vector.size, indices, values)
        }
    }
}
