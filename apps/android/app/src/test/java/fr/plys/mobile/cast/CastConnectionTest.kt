package fr.plys.mobile.cast

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastConnectionTest {
    @Test
    fun `a failed connection is known at once, without waiting for the timeout`() = runBlocking {
        val connection = MutableStateFlow<CastConnection<String>>(CastConnection.Connecting)
        withTimeout(2_000) {
            val session = async(start = CoroutineStart.UNDISPATCHED) { connection.awaitSession(30_000) }
            connection.value = CastConnection.Disconnected
            assertNull(session.await())
        }
    }

    @Test
    fun `a session connecting is awaited, up to the timeout`() = runBlocking {
        val connection = MutableStateFlow<CastConnection<String>>(CastConnection.Connecting)
        assertNull(connection.awaitSession(50))
        val session = async(start = CoroutineStart.UNDISPATCHED) { connection.awaitSession(2_000) }
        connection.value = CastConnection.Connected("tv")
        assertEquals("tv", session.await())
    }
}
