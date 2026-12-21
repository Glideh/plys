package fr.plys.mobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CastStatusTest {
    @Test
    fun transportStatesReadForTheScreen() {
        assertEquals(CastStatus.PLAYING, castStatus("PLAYING"))
        assertEquals(CastStatus.PAUSED, castStatus("PAUSED_PLAYBACK"))
        assertEquals(CastStatus.STOPPED, castStatus("STOPPED"))
        assertEquals(CastStatus.STOPPED, castStatus("NO_MEDIA_PRESENT"))
        assertEquals(CastStatus.LOADING, castStatus("TRANSITIONING"))
        assertEquals(CastStatus.LOADING, castStatus(""))
    }

    @Test
    fun stoppingNearTheEndEndsTheVideo() {
        assertTrue(castReachedEnd(5390.0, 5400.0))
        assertFalse(castReachedEnd(1200.0, 5400.0))
        assertFalse(castReachedEnd(10.0, 0.0))
    }
}
