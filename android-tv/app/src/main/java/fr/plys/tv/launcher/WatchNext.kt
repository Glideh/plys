package fr.plys.tv.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import fr.plys.tv.BuildConfig
import fr.plys.tv.MainActivity
import fr.plys.tv.data.ClientException
import fr.plys.tv.data.HomeResponse
import fr.plys.tv.data.PlysApi
import fr.plys.tv.data.ServerRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val PREFERENCES = "watch_next"
private const val SERVERS = "servers"

/**
 * Publishes the server's resume and next-up rails to the launcher's Watch Next ("Play next") row. Each card opens
 * the title's playback through a [DeepLink]. Google TV only shows the row of apps Google certified for it. Fire TV
 * has no such row: its build turns this off ([BuildConfig.WATCH_NEXT]) and nothing is published there.
 */
class WatchNext(context: Context, private val api: PlysApi) {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val enabled = BuildConfig.WATCH_NEXT

    /** Fetches the home rails again, after a playback for instance, and publishes them. */
    fun refresh() {
        if (!enabled) return
        scope.launch {
            val home = try { api.home() } catch (_: ClientException) {
                if (!api.signedIn) clearNow()
                return@launch
            }
            publishNow(home)
        }
    }

    fun publish(home: HomeResponse) {
        if (!enabled) return
        scope.launch { publishNow(home) }
    }

    /** Signed out: the row no longer shows this account's titles. */
    fun clear() {
        if (!enabled) return
        scope.launch { clearNow() }
    }

    /**
     * The paired server a link names, as the home last described it; null for the user's own server or an unknown
     * one, whose items are then asked to the user's server.
     */
    fun source(serverId: String?, itemId: String): ServerRef? {
        if (serverId == null) return null
        val known = servers()[serverId] ?: return null
        return known.copy(itemId = itemId)
    }

    private fun servers(): Map<String, ServerRef> =
        preferences.getString(SERVERS, null)
            ?.let { runCatching { json.decodeFromString<List<ServerRef>>(it) }.getOrNull() }
            ?.associateBy { it.serverId }
            ?: emptyMap()

    private fun rememberServers(home: HomeResponse) {
        val answered = (home.continueWatching + home.nextUp).map { it.source }
            .filter { !it.serverUrl.isNullOrBlank() }
            .associate { it.serverId to it.copy(itemId = "") }
        if (answered.isEmpty()) return
        preferences.edit { putString(SERVERS, json.encodeToString((servers() + answered).values.toList())) }
    }

    private suspend fun publishNow(home: HomeResponse) = lock.withLock {
        val unavailable = unavailableServers(home, servers().values)
        rememberServers(home)
        guarded {
            val entries = watchNextEntries(home, System.currentTimeMillis())
            val plan = watchNextPlan(entries, published(), unavailable)
            val resolver = context.contentResolver
            plan.delete.forEach { resolver.delete(TvContractCompat.buildWatchNextProgramUri(it), null, null) }
            plan.update.forEach { (id, entry) ->
                resolver.update(TvContractCompat.buildWatchNextProgramUri(id), program(entry).toContentValues(), null, null)
            }
            plan.insert.forEach { resolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, program(it).toContentValues()) }
        }
    }

    private suspend fun clearNow() = lock.withLock {
        preferences.edit { clear() }
        guarded {
            published().forEach { context.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(it.id), null, null) }
        }
    }

    /** The provider only returns the programs this app published. */
    @SuppressLint("RestrictedApi")
    private fun published(): List<PublishedProgram> {
        val cursor = context.contentResolver.query(
            TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null,
        ) ?: return emptyList()
        return cursor.use {
            buildList {
                while (it.moveToNext()) {
                    val program = WatchNextProgram.fromCursor(it)
                    add(PublishedProgram(program.id, program.internalProviderId, program.isBrowsable))
                }
            }
        }
    }

    // The builder's setters are public API inherited from a base class tvprovider marks restricted: lint flags them all.
    @SuppressLint("RestrictedApi")
    private fun program(entry: WatchNextEntry): WatchNextProgram {
        val item = entry.item
        val builder = WatchNextProgram.Builder()
            .setWatchNextType(
                if (entry.next) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
            )
            .setLastEngagementTimeUtcMillis(entry.engagedAtMillis)
            .setInternalProviderId(entry.key)
            .setIntent(Intent(Intent.ACTION_VIEW, entry.link.uri().toUri()).setClass(context, MainActivity::class.java))
        when (item.kind) {
            "episode" -> {
                builder.setType(TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE)
                    .setTitle(item.showTitle.ifBlank { item.title })
                    .setEpisodeTitle(item.title.takeIf { it.isNotBlank() && item.showTitle.isNotBlank() })
                item.seasonNumber?.let(builder::setSeasonNumber)
                item.episodeNumber?.let(builder::setEpisodeNumber)
            }
            "movie" -> builder.setType(TvContractCompat.WatchNextPrograms.TYPE_MOVIE).setTitle(item.title)
            else -> builder.setType(TvContractCompat.WatchNextPrograms.TYPE_CLIP).setTitle(item.title)
        }
        item.posterUrl?.let { path ->
            runCatching { api.posterUrl(path, item.source) }.getOrNull()?.let {
                // The home's images are the landscape thumbnails its tiles show.
                builder.setPosterArtUri(it.toUri()).setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
            }
        }
        if (item.durationSeconds > 0) builder.setDurationMillis(millis(item.durationSeconds))
        if (!entry.next && item.positionSeconds > 0) builder.setLastPlaybackPositionMillis(millis(item.positionSeconds))
        return builder.build()
    }

    private fun millis(seconds: Double): Int = (seconds * 1000).toLong().coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    /** Devices without the TV provider, or refusing access to it, simply get no Watch Next cards. */
    private inline fun guarded(action: () -> Unit) {
        try { action() } catch (_: SecurityException) {} catch (_: IllegalArgumentException) {} catch (_: IllegalStateException) {}
    }
}
