package fr.plys.mobile.ui

/**
 * Stream loading failures (an HTTP status such as a 503 while the server is still producing a segment, a 404 once
 * the session was dropped, a dropped connection) are recovered by reopening a server session at the current
 * position, as the web player does. Decoder and other errors would fail the same way again, so they are shown.
 */
fun isStreamFailure(errorCode: Int): Boolean = errorCode in 2000..2999

/** Limits automatic reopening to a few attempts per window so that a stream that keeps failing shows its error. */
class PlaybackRecovery(
    private val maxFailures: Int = 3,
    private val windowMs: Long = 60_000,
) {
    private val failures = ArrayDeque<Long>()

    /** Records a failure at [nowMs] and tells whether the session may be reopened once more. */
    fun allow(nowMs: Long): Boolean {
        while (failures.isNotEmpty() && nowMs - failures.first() >= windowMs) failures.removeFirst()
        failures.addLast(nowMs)
        return failures.size <= maxFailures
    }

    fun reset() = failures.clear()
}
