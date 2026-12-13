package com.lifecyclebot.engine

/** A prediction belongs to one decision. The position ID is the key of its immutable receipt. */
internal data class OracleCredit(val mint: String, val lane: String, val mode: String, val version: Long) {
    fun key(): String = "$mint|$lane|$mode|$version"
    fun owns(asset: String, owner: String, book: String, issued: Long, terminal: Long): Boolean =
        issued > 0L && terminal >= issued && this == of(asset, owner, book, version)

    companion object {
        fun of(asset: String, owner: String, book: String, version: Long): OracleCredit? {
            val lane = owner.trim().uppercase()
            val mode = book.trim().uppercase()
            if (version <= 0 || asset.isBlank() || lane.isEmpty() || lane == "UNKNOWN" ||
                (mode != "PAPER" && mode != "LIVE") || asset.any { it in ",;|" } || lane.any { it in ",;|" }) return null
            return OracleCredit(asset, lane, mode, version)
        }
    }
}
