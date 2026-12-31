package fr.plys.tv.ui

import fr.plys.tv.data.ClientCaps
import fr.plys.tv.data.ItemDetail
import fr.plys.tv.data.PlaybackSelection
import fr.plys.tv.data.TitleCopy
import fr.plys.tv.data.TrackPreferences
import fr.plys.tv.data.Version
import java.util.Locale

/**
 * Whether the server should send the picture as it is to a player announcing [caps]. A guess from what the page knows:
 * the server decides when the playback starts, and converts the few files misjudged here (10-bit H.264, heights between
 * two labels).
 */
fun Version.playsDirectly(caps: ClientCaps): Boolean {
    // "SD" has no height, and fits everywhere.
    val height = resolution.removeSuffix("p").toIntOrNull() ?: 0
    return error == null && videoCodec.replace(".", "").lowercase(Locale.ROOT) in caps.videoCodecs &&
        (!hdr || caps.hdr) && height <= caps.maxHeight &&
        // The server turns the picture for TV decoders.
        rotation == 0
}

private val ItemDetail.inProgress: Boolean get() = positionSeconds > 0 && !watched

private fun ItemDetail.heaviest(usable: (Version) -> Boolean): Version? =
    versions.filter { it.error == null && usable(it) }.maxByOrNull { it.size }

/**
 * The version a title opens with: the one being watched, otherwise the heaviest that plays [directly], without a video
 * conversion, otherwise the heaviest.
 */
fun ItemDetail.defaultVersion(directly: (Version) -> Boolean): Version? =
    versions.firstOrNull { inProgress && it.id == resumeSelection?.versionId && it.error == null }
        ?: heaviest(directly) ?: heaviest { true }

/** The tracks of the version a title opens with. */
fun TrackPreferences.defaultSelection(item: ItemDetail, directly: (Version) -> Boolean): PlaybackSelection =
    selection(item, item.defaultVersion(directly)?.id)

/**
 * The copy a title opens on, among those of every server, the opened one first: the one being watched, otherwise the one
 * with the heaviest version that plays [directly], on the user's own server before the others, otherwise the heaviest in
 * the same order. Null when nothing can be played.
 */
fun defaultCopy(copies: List<TitleCopy>, localServerId: String?, directly: (Version) -> Boolean): TitleCopy? {
    val readable = copies.filter { it.item.playableVersion != null }
    val (own, others) = readable.partition { it.source == null || it.source.serverId == localServerId }
    fun List<TitleCopy>.best(usable: (Version) -> Boolean): TitleCopy? =
        filter { it.item.heaviest(usable) != null }.maxByOrNull { it.item.heaviest(usable)?.size ?: 0 }
    return readable.firstOrNull { it.item.inProgress }
        ?: own.best(directly) ?: others.best(directly) ?: own.best { true } ?: others.best { true }
}
