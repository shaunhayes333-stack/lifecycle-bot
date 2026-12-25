package com.lifecyclebot.engine.truth

/**
 * V5.0.9729 — trade id -> text, two flat reference arrays under one monitor (about 12 bytes a row beside the pooled id).
 *
 * The finalized bus and its durable store each kept, per learner, one hash node for every trade that learner does not
 * learn from: 10.6 MB of nodes for the same few thousand ids (phone heap map, 24 Dec). Ids are the shared [IdPool9029]
 * strings and are compared in full; same answers, no nodes.
 */
internal class CompactIdMap9729 {
    private var ids = arrayOfNulls<String>(16)
    private var vals = arrayOfNulls<String>(16)
    private var count = 0

    val size: Int @Synchronized get() = count

    private fun home(id: String, mask: Int): Int { val h = id.hashCode(); return (h xor (h ushr 16)) and mask }

    private fun index(id: String): Int {
        val mask = ids.size - 1
        var i = home(id, mask)
        while (true) { val at = ids[i] ?: return i; if (at == id) return i; i = (i + 1) and mask }
    }

    @Synchronized operator fun get(id: String): String? = vals[index(id)]
    @Synchronized fun containsKey(id: String): Boolean = ids[index(id)] != null

    /** Holds [value] for [id]; returns the value held before (null: none). */
    @Synchronized fun put(id: String, value: String): String? {
        var i = index(id)
        if (ids[i] == null) {
            if ((count + 1) * 3 > ids.size * 2) {
                val oi = ids; val ov = vals
                ids = arrayOfNulls(oi.size * 2); vals = arrayOfNulls(oi.size * 2)
                for (at in oi.indices) oi[at]?.let { val s = index(it); ids[s] = it; vals[s] = ov[at] }
                i = index(id)
            }
            ids[i] = IdPool9029.canon9029(id); vals[i] = value; count++
            return null
        }
        return vals[i].also { vals[i] = value }
    }

    operator fun set(id: String, value: String) { put(id, value) }
    fun putAll(from: Map<String, String>) { for ((k, v) in from) put(k, v) }

    /** Removes [id]; returns the value it held. */
    @Synchronized fun remove(id: String): String? {
        var hole = index(id)
        if (ids[hole] == null) return null
        val held = vals[hole]; val mask = ids.size - 1
        ids[hole] = null; vals[hole] = null; count--
        // close the gap: a later row of the same probe run moves up unless its own home lies after the gap
        var i = (hole + 1) and mask
        while (true) {
            val at = ids[i] ?: break
            val h = home(at, mask)
            if (((i - h) and mask) >= ((i - hole) and mask)) { ids[hole] = at; vals[hole] = vals[i]; ids[i] = null; vals[i] = null; hole = i }
            i = (i + 1) and mask
        }
        return held
    }

    @Synchronized fun toMap(): Map<String, String> {
        val out = HashMap<String, String>(count * 2)
        for (i in ids.indices) ids[i]?.let { out[it] = vals[i].orEmpty() }
        return out
    }

    @Synchronized fun idSet(): Set<String> {
        val out = HashSet<String>(count * 2)
        for (at in ids) if (at != null) out.add(at)
        return out
    }

    private fun drop(id: String): Boolean = remove(id) != null

    /** The same rows as a mutable set of ids (iteration walks a copy). */
    fun asSet(): MutableSet<String> = object : AbstractMutableSet<String>() {
        override val size: Int get() = this@CompactIdMap9729.size
        override fun contains(element: String): Boolean = containsKey(element)
        override fun add(element: String): Boolean = synchronized(this@CompactIdMap9729) {
            if (containsKey(element)) false else { put(element, ""); true }
        }
        override fun remove(element: String): Boolean = drop(element)
        override fun iterator(): MutableIterator<String> {
            val copy = idSet().iterator()
            return object : MutableIterator<String> {
                private var last: String? = null
                override fun hasNext() = copy.hasNext()
                override fun next() = copy.next().also { last = it }
                override fun remove() { last?.let { drop(it) } }
            }
        }
    }
}
