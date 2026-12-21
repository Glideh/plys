package fr.plys.tv

import android.content.ContextWrapper
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.test.platform.app.InstrumentationRegistry
import fr.plys.tv.ui.PlaybackBuffer
import fr.plys.tv.ui.playbackLoadControl
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackBufferTest {
    private fun parameters(bufferMs: Long, playing: Boolean) = LoadControl.Parameters(
        PlayerId.UNSET, Timeline.EMPTY, MediaPeriodId("episode"), 0L, bufferMs * 1000, 1f,
        playing, false, C.TIME_UNSET, C.TIME_UNSET,
    )

    @Test fun resumesLoadingBeforeTheBufferIsEmptyAfterPause() {
        val control = playbackLoadControl()
        control.onPrepared(PlayerId.UNSET)
        try {
            assertFalse(control.shouldContinueLoading(parameters(60_000, false)))
            assertTrue(control.shouldContinueLoading(parameters(49_000, true)))
            assertTrue(control.shouldContinueLoading(parameters(49_000, false)))
        } finally { control.onReleased(PlayerId.UNSET) }
    }

    @Test fun byteLimitDoesNotPreventRefillingTheTimeBuffer() {
        for ((index, control) in listOf(DefaultLoadControl(), playbackLoadControl(64L * 1024 * 1024)).withIndex()) {
            control.onPrepared(PlayerId.UNSET)
            val allocator = control.allocator
            val allocations = generateSequence { allocator.allocate() }
                .take(DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE / C.DEFAULT_BUFFER_SEGMENT_SIZE + 1).toList()
            try {
                assertEquals(index == 1, control.shouldContinueLoading(parameters(1000, false)))
                assertEquals(index == 1, control.shouldContinueLoading(parameters(1000, true)))
            } finally {
                allocations.forEach(allocator::release)
                control.onReleased(PlayerId.UNSET)
            }
        }
    }

    @Test fun highBitrateCannotExhaustTheHeapAndLoadingResumesAsMemoryIsFreed() {
        val control = playbackLoadControl(2L * C.DEFAULT_BUFFER_SEGMENT_SIZE)
        control.onPrepared(PlayerId.UNSET)
        val allocator = control.allocator
        val first = allocator.allocate()
        val second = allocator.allocate()
        try {
            assertFalse(control.shouldContinueLoading(parameters(10_000, true)))
            allocator.release(first)
            assertTrue(control.shouldContinueLoading(parameters(9000, true)))
        } finally {
            allocator.release(second)
            control.onReleased(PlayerId.UNSET)
        }
    }

    @Test fun preloadsFifteenSecondsAndPlaybackReusesThoseBytes() = runBlocking<Unit> {
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getCacheDir(): File = File(super.getCacheDir(), "buffer-test-$id")
            private val id = UUID.randomUUID().toString()
        }
        val requests = CopyOnWriteArrayList<String>()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = requireNotNull(request.path)
                    requests += path
                    return MockResponse().setBody(if (path == "/index.m3u8") {
                        "#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:5\n#EXT-X-PLAYLIST-TYPE:EVENT\n" +
                            "#EXT-X-MAP:URI=\"init.mp4\"\n" +
                            (0..5).joinToString("") { "#EXTINF:5.0,\nseg_$it.m4s\n" }
                    } else "bytes:$path")
                }
            }
            server.start()
            PlaybackBuffer(context).use { buffer ->
                var allowed = false
                val checked = CompletableDeferred<Unit>()
                val preload = launch {
                    buffer.preload(server.url("/index.m3u8").toString(), 0) {
                        checked.complete(Unit)
                        allowed
                    }
                }
                checked.await()
                assertEquals(0, server.requestCount)
                allowed = true
                preload.join()
                assertEquals(listOf("/index.m3u8", "/init.mp4", "/seg_0.m4s", "/seg_1.m4s", "/seg_2.m4s"), requests.toList())
                val before = server.requestCount
                val spec = DataSpec.Builder().setUri(server.url("/seg_0.m4s").toString()).build()
                DataSourceInputStream(buffer.playbackSource().createDataSource(), spec).use {
                    assertEquals("bytes:/seg_0.m4s", it.readBytes().toString(Charsets.UTF_8))
                }
                assertEquals(before, server.requestCount)
                buffer.preload(server.url("/index.m3u8").toString(), 7000) { true }
                assertEquals(listOf("/index.m3u8", "/init.mp4", "/seg_0.m4s", "/seg_1.m4s", "/seg_2.m4s",
                    "/index.m3u8", "/seg_3.m4s", "/seg_4.m4s"), requests.toList())
            }
        }
        context.cacheDir.resolve("episode-prefetch").deleteRecursively()
    }
}
