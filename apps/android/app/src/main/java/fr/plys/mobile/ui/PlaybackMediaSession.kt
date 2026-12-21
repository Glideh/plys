package fr.plys.mobile.ui

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import fr.plys.mobile.MainActivity
import fr.plys.mobile.R
import fr.plys.mobile.data.ClientException
import fr.plys.mobile.data.ItemDetail
import fr.plys.mobile.data.PlysApi
import fr.plys.mobile.data.ServerRef
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

/** Seek step of the session's forward and back commands, the one of the remote's seek keys. */
private const val SESSION_SKIP_MS = 60_000L

private val sessionIds = AtomicInteger()

/** Texts announced for the title being played: an episode is titled by itself and carries its series. */
data class NowPlayingText(val title: String, val series: String?, val subtitle: String?)

fun nowPlayingText(item: ItemDetail, seasonLabel: (Int) -> String, episodeLabel: (Int) -> String): NowPlayingText {
    val episode = item.episodeNumber?.let(episodeLabel)
    val title = item.title.ifBlank {
        when {
            item.kind == "season" && item.seasonNumber != null -> seasonLabel(item.seasonNumber)
            item.kind == "episode" && episode != null -> episode
            else -> ""
        }
    }
    val series = item.ancestors.firstOrNull { it.kind == "series" }?.title?.takeIf { it.isNotBlank() }
    val season = (item.seasonNumber ?: item.ancestors.firstOrNull { it.kind == "season" }?.seasonNumber)?.let(seasonLabel)
    val subtitle = if (item.kind == "episode") {
        listOfNotNull(series, season, episode.takeIf { it != title }).joinToString(" · ").ifBlank { null }
    } else item.year?.toString()
    return NowPlayingText(title, series, subtitle)
}

/**
 * Builds the metadata Android publishes for the title: what the system, Google Home or a Home Assistant integration
 * reading the TV show as now playing.
 */
fun playbackMetadata(application: Application, api: PlysApi, item: ItemDetail, source: ServerRef?, durationSeconds: Double): MediaMetadata {
    val text = nowPlayingText(item, { application.getString(R.string.season, it) }, { application.getString(R.string.episode, it) })
    val artwork = listOfNotNull(item.posterUrl, item.thumbUrl, item.backdropUrl).firstNotNullOfOrNull { path ->
        try { Uri.parse(api.posterUrl(path, source)) } catch (_: ClientException) { null }
    }
    return MediaMetadata.Builder()
        .setTitle(text.title)
        .setDisplayTitle(text.title)
        .setSubtitle(text.subtitle)
        .setArtist(text.series)
        .setAlbumTitle(text.series)
        .setDescription(item.overview)
        .setReleaseYear(item.year)
        .setTrackNumber(item.episodeNumber)
        .setGenre(item.genres.firstOrNull())
        .setArtworkUri(artwork)
        .setDurationMs(if (durationSeconds > 0) (durationSeconds * 1000).toLong() else null)
        .setMediaType(when (item.kind) {
            "movie" -> MediaMetadata.MEDIA_TYPE_MOVIE
            "episode" -> MediaMetadata.MEDIA_TYPE_TV_SHOW
            else -> MediaMetadata.MEDIA_TYPE_VIDEO
        })
        .setIsBrowsable(false)
        .setIsPlayable(true)
        .build()
}

fun sessionActivity(application: Application): PendingIntent = PendingIntent.getActivity(
    application, 0,
    Intent(application, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

fun nextSessionId(): String = "plys-playback-${sessionIds.incrementAndGet()}"

/**
 * The player as the media session shows it. A Plys stream only holds the part of the title from where its server
 * session started, and moving in the title opens another session: positions and duration are the title's, and the
 * session's commands go through [PlayerController] as the remote's keys do.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SessionPlayer(player: Player, private val controller: PlayerController) : ForwardingPlayer(player) {
    private val baseCommands = Player.Commands.Builder().addAll(
        Player.COMMAND_PLAY_PAUSE,
        Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        Player.COMMAND_SEEK_BACK,
        Player.COMMAND_SEEK_FORWARD,
        Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
        Player.COMMAND_GET_METADATA,
        Player.COMMAND_GET_TIMELINE,
        Player.COMMAND_GET_AUDIO_ATTRIBUTES,
        Player.COMMAND_GET_TRACKS,
    ).build()

    override fun getAvailableCommands(): Player.Commands =
        if (controller.state.value.item.next == null) baseCommands
        else baseCommands.buildUpon().addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).build()

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

    override fun play() = controller.setPaused(false)
    override fun pause() = controller.setPaused(true)
    override fun setPlayWhenReady(playWhenReady: Boolean) = controller.setPaused(!playWhenReady)
    override fun getPlayWhenReady(): Boolean = !controller.state.value.paused

    override fun seekTo(positionMs: Long) = controller.seekTo(positionMs / 1000.0)
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) = seekTo(positionMs)
    override fun seekForward() = controller.seek(SESSION_SKIP_MS / 1000.0)
    override fun seekBack() = controller.seek(-SESSION_SKIP_MS / 1000.0)
    override fun getSeekForwardIncrement(): Long = SESSION_SKIP_MS
    override fun getSeekBackIncrement(): Long = SESSION_SKIP_MS
    override fun seekToNext() = controller.next()
    override fun seekToNextMediaItem() = controller.next()

    override fun getPlaybackState(): Int = if (controller.state.value.loading) Player.STATE_BUFFERING else super.getPlaybackState()
    override fun getCurrentPosition(): Long = (controller.titlePosition() * 1000).toLong()
    override fun getContentPosition(): Long = currentPosition
    override fun getDuration(): Long = controller.state.value.duration.takeIf { it > 0 }?.let { (it * 1000).toLong() } ?: C.TIME_UNSET
    override fun getContentDuration(): Long = duration
    override fun getBufferedPosition(): Long = currentPosition + max(0L, super.getTotalBufferedDuration())
    override fun getContentBufferedPosition(): Long = bufferedPosition
    // The EVENT playlist looks live to Media3, but the title has a fixed duration.
    override fun isCurrentMediaItemLive(): Boolean = false
    override fun isCurrentMediaItemDynamic(): Boolean = false
    override fun isCurrentMediaItemSeekable(): Boolean = true

    // The stream is replaced on each seek: the title stays announced meanwhile.
    override fun getMediaMetadata(): MediaMetadata = controller.metadata()
    override fun getCurrentMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(controller.state.value.item.id).setMediaMetadata(controller.metadata()).build()
}
