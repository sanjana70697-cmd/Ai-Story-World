package com.example.data

/**
 * Deterministic sliding-window rate limiter protecting cloud writes, manual syncs, and backup calls
 * from accidental rapid duplicates or abusive write bursts.
 */
class WriteRateLimiter(
    private val maxActionsInWindow: Int,
    private val windowMillis: Long,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val timestamps = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(actionKey: String = "default"): Boolean {
        val now = clock()
        pruneExpired(now)
        if (timestamps.size >= maxActionsInWindow) {
            return false
        }
        timestamps.addLast(now)
        return true
    }

    @Synchronized
    fun remainingCooldownMillis(): Long {
        val now = clock()
        pruneExpired(now)
        if (timestamps.size < maxActionsInWindow) return 0L
        val oldest = timestamps.firstOrNull() ?: return 0L
        return (oldest + windowMillis - now).coerceAtLeast(0L)
    }

    @Synchronized
    fun reset() {
        timestamps.clear()
    }

    private fun pruneExpired(now: Long) {
        val cutoff = now - windowMillis
        while (timestamps.isNotEmpty() && timestamps.first() <= cutoff) {
            timestamps.removeFirst()
        }
    }
}
