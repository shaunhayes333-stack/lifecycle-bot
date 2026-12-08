package com.lifecyclebot.engine

import com.lifecyclebot.engine.ExpertTraderKnowledge7813.Feature

/** Immutable decision features, in the same insertion order as the former LinkedHashMap. */
internal class ExpertSnapshotValues9333 private constructor(
    private val orderedKeys: Array<Feature?>,
    private val numbers: DoubleArray,
) : AbstractMap<Feature, Double>() {
    private companion object {
        val FEATURE_COUNT = Feature.values().size
    }

    override val size: Int get() = numbers.size

    internal fun keyAt(index: Int): Feature = checkNotNull(orderedKeys[index])
    internal fun valueAt(index: Int): Double = numbers[index]

    override fun get(key: Feature): Double? {
        for (i in orderedKeys.indices) if (orderedKeys[i] == key) return numbers[i]
        return null
    }

    override fun containsKey(key: Feature): Boolean {
        for (present in orderedKeys) if (present == key) return true
        return false
    }

    override val entries: Set<Map.Entry<Feature, Double>>
        get() = object : AbstractSet<Map.Entry<Feature, Double>>() {
            override val size: Int get() = this@ExpertSnapshotValues9333.size

            override fun iterator(): Iterator<Map.Entry<Feature, Double>> = object : Iterator<Map.Entry<Feature, Double>> {
                private var next = 0
                override fun hasNext(): Boolean = next < size
                override fun next(): Map.Entry<Feature, Double> {
                    if (!hasNext()) throw NoSuchElementException()
                    val i = next++
                    return java.util.AbstractMap.SimpleImmutableEntry(keyAt(i), valueAt(i))
                }
            }
        }

    /** Sealing transfers the private arrays once; no published snapshot can observe a subsequent write. */
    internal class Builder {
        private val keys = arrayOfNulls<Feature>(FEATURE_COUNT)
        private val values = DoubleArray(keys.size)
        private var count = 0
        private var sealed = false

        operator fun set(key: Feature, value: Double) {
            check(!sealed) { "Expert snapshot is already sealed" }
            for (i in 0 until count) if (keys[i] == key) {
                values[i] = value
                return
            }
            keys[count] = key
            values[count++] = value
        }

        fun freeze(): Map<Feature, Double> {
            check(!sealed) { "Expert snapshot is already sealed" }
            sealed = true
            if (count == 0) return emptyMap()
            return ExpertSnapshotValues9333(
                if (count == keys.size) keys else keys.copyOf(count),
                if (count == values.size) values else values.copyOf(count),
            )
        }
    }
}
