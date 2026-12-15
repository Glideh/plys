package fr.plys.mobile.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackBufferPolicyTest {
    @Test fun `next episode waits for fifty seconds of current buffer`() {
        assertFalse(canPreloadNext(49_999, false))
        assertTrue(canPreloadNext(50_000, false))
        assertTrue(canPreloadNext(60_000, false))
    }

    @Test fun `short remaining episode can preload when entirely buffered`() {
        assertFalse(canPreloadNext(10_000, false))
        assertTrue(canPreloadNext(10_000, true))
    }
}
