package com.lifecyclebot.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One instance per bind. View edits and rendering stay on the caller's UI context. */
internal class KeyCardRead {
    private val edited = mutableSetOf<Int>()

    fun markEdited(id: Int) {
        edited.add(id)
    }

    suspend fun populate(
        read: () -> List<String>,
        active: () -> Boolean,
        ids: List<Int>,
        fillIfEmpty: (Int, String) -> Unit,
    ) {
        val values = withContext(Dispatchers.IO) { read() }
        if (values.size != ids.size || !active()) return
        ids.forEachIndexed { i, id ->
            if (id !in edited && values[i].isNotEmpty()) fillIfEmpty(id, values[i])
        }
    }
}
