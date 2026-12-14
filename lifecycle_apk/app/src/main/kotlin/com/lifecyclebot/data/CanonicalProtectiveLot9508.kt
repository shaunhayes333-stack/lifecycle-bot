package com.lifecyclebot.data

/** Read-only membership proof attached only by exact canonical protective projection. */
data class CanonicalProtectiveLot9508(val positionId: String, val paper: Boolean) {
    fun matches(positionId: String, paper: Boolean): Boolean =
        this.positionId.isNotBlank() && this.positionId == positionId && this.paper == paper
}
