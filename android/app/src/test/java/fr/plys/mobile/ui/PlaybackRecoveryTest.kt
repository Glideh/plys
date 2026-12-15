package fr.plys.mobile.ui

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRecoveryTest {
    @Test fun `only stream loading failures reopen the session`() {
        assertTrue(isStreamFailure(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertTrue(isStreamFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(isStreamFailure(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertFalse(isStreamFailure(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(isStreamFailure(PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED))
    }

    @Test fun `a few failures per window are recovered, then the error is shown`() {
        val recovery = PlaybackRecovery(maxFailures = 3, windowMs = 60_000)
        assertTrue(recovery.allow(0))
        assertTrue(recovery.allow(10_000))
        assertTrue(recovery.allow(20_000))
        assertFalse(recovery.allow(30_000))
        // The oldest failures leave the window.
        assertTrue(recovery.allow(75_000))
    }

    @Test fun `a manual retry starts a new window`() {
        val recovery = PlaybackRecovery(maxFailures = 1, windowMs = 60_000)
        assertTrue(recovery.allow(0))
        assertFalse(recovery.allow(1_000))
        recovery.reset()
        assertTrue(recovery.allow(2_000))
    }
}
