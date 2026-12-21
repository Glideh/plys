package fr.plys.mobile.ui

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UriUtil
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal const val CURRENT_BUFFER_MS = 50_000L
internal const val NEXT_BUFFER_MS = 15_000L
internal const val SESSION_REFRESH_MS = 30_000L

internal fun canPreloadNext(bufferedMs: Long, fullyBuffered: Boolean): Boolean =
    bufferedMs >= CURRENT_BUFFER_MS || fullyBuffered

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun playbackLoadControl(
    maxBufferBytes: Long = (Runtime.getRuntime().maxMemory() / 3).coerceAtMost(128L * 1024 * 1024),
): LoadControl {
    return object : DefaultLoadControl(
        DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
        CURRENT_BUFFER_MS.toInt(), 60_000, 2500, 5000,
        DefaultLoadControl.DEFAULT_TARGET_BUFFER_BYTES, true,
        DefaultLoadControl.DEFAULT_BACK_BUFFER_DURATION_MS,
        DefaultLoadControl.DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME,
    ) {
        override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
            allocator.totalBytesAllocated < maxBufferBytes && super.shouldContinueLoading(parameters)
    }
}

/** Only speculative segments are written; normal playback reads them without caching the whole title. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackBuffer(context: Context) : AutoCloseable {
    private val cache by lazy {
        SimpleCache(
            File(context.cacheDir, "episode-prefetch"),
            LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024),
            StandaloneDatabaseProvider(context),
        )
    }

    private fun upstream(): DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(15_000).setReadTimeoutMs(30_000)

    /** [transfers] hears the downloads from the network, the ones that measure the bandwidth. */
    fun playbackSource(transfers: TransferListener? = null): CacheDataSource.Factory = CacheDataSource.Factory()
        .setCache(cache)
        .setUpstreamDataSourceFactory(upstream().setTransferListener(transfers))
        .setCacheWriteDataSinkFactory(null)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /** Polling the playlist also keeps a paused or prepared server session alive. */
    suspend fun playlist(url: String): HlsMediaPlaylist = withContext(Dispatchers.IO) {
        val uri = Uri.parse(url)
        DataSourceInputStream(upstream().createDataSource(), DataSpec(uri)).use {
            HlsPlaylistParser().parse(uri, it) as? HlsMediaPlaylist
                ?: throw IOException("Expected a media playlist")
        }
    }

    suspend fun preload(url: String, offsetMs: Long, mayLoad: suspend () -> Boolean) {
        val downloaded = mutableSetOf<DataSpec>()
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!mayLoad()) { delay(1000); continue }
            val list = playlist(url)
            val endUs = (offsetMs + NEXT_BUFFER_MS) * 1000
            for (segment in list.segments) {
                if (segment.relativeStartTimeUs + segment.durationUs <= offsetMs * 1000) continue
                if (segment.relativeStartTimeUs >= endUs) break
                while (!mayLoad()) delay(1000)
                segment.initializationSegment?.let { download(list.baseUri, it, downloaded) }
                download(list.baseUri, segment, downloaded)
            }
            if (list.hasEndTag || list.durationUs >= endUs) return
            delay(1000)
        }
    }

    private suspend fun download(base: String, segment: HlsMediaPlaylist.Segment, downloaded: MutableSet<DataSpec>) {
        val spec = DataSpec.Builder()
            .setUri(UriUtil.resolveToUri(base, segment.url))
            .setPosition(segment.byteRangeOffset)
            .setLength(segment.byteRangeLength)
            .build()
        if (downloaded.any { it.uri == spec.uri && it.position == spec.position && it.length == spec.length }) return
        withContext(Dispatchers.IO) {
            cache.checkInitialization()
            val source = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream()).createDataSource()
            DataSourceInputStream(source, spec).use { stream ->
                val bytes = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (stream.read(bytes) == C.RESULT_END_OF_INPUT) break
                }
            }
        }
        downloaded += spec
    }

    override fun close() { cache.release() }
}
