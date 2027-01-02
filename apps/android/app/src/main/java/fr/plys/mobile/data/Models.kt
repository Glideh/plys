package fr.plys.mobile.data

import kotlinx.serialization.Required
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
data class User(
    val id: String,
    val username: String,
    val locale: String,
    /** Starts the next episode when one ends; shared with the web player. */
    val autoplayNext: Boolean = false,
    /** Track rules learnt from the user's choices, on any device. */
    val trackPreferences: TrackPreferences = TrackPreferences(),
    val displayName: String = "",
    /** Only set when the user has an avatar; changes with it. */
    val avatarUpdatedAt: String? = null,
) {
    val name: String get() = displayName.ifBlank { username }
    /** The date changes the address, so that a new avatar replaces the one in cache. */
    val avatarPath: String? get() = avatarUpdatedAt?.let { "/api/v1/images/avatars/$id?v=$it" }
}

/**
 * Audio by original language of the title ("original" or a language) and subtitles by language of the audio played
 * ("off" or a language), keyed by ISO 639-1 codes.
 */
@Serializable
data class TrackPreferences(val audio: Map<String, String> = emptyMap(), val subtitles: Map<String, String> = emptyMap()) {
    /** These rules once [patch] is applied; a null value forgets a rule. */
    fun merge(patch: TrackRulesPatch): TrackPreferences = TrackPreferences(merged(audio, patch.audio), merged(subtitles, patch.subtitles))

    private fun merged(rules: Map<String, String>, patch: Map<String, String?>): Map<String, String> =
        (rules + patch.filterValues { it != null }.mapValues { it.value!! }) - patch.filterValues { it == null }.keys
}

/** Rules to add or, with a null value, to forget; the server keeps the others. */
@Serializable
data class TrackRulesPatch(val audio: Map<String, String?> = emptyMap(), val subtitles: Map<String, String?> = emptyMap())

@Serializable
data class TrackPreferencesRequest(val trackPreferences: TrackRulesPatch)

@Serializable
data class Session(val accessToken: String, val refreshToken: String, val user: User)

@Serializable
data class Library(val id: String, val name: String, val kind: String, val pinned: Boolean? = null)

@Serializable
data class LibraryList(val items: List<Library>)

/** A library to narrow a catalog to, on the user's server ([local]) or a paired one. */
@Serializable
data class KindLibrary(val id: String, val name: String, val serverId: String = "", val serverName: String = "", val local: Boolean = true) {
    /** The server to name in a query: none for a library of the user's own server. */
    val remoteServerId: String? get() = serverId.takeUnless { local }
    /** The name alone for a local library; paired servers may use the same names. */
    val label: String get() = if (local) name else "$name · $serverName"
}

@Serializable
data class KindLibraryList(val items: List<KindLibrary>)

@Serializable
data class ItemCard(
    val id: String,
    val kind: String,
    val title: String,
    val year: Int? = null,
    val posterUrl: String? = null,
    val watched: Boolean = false,
    val rating: Double? = null,
    val sources: List<ServerRef> = emptyList(),
    val tmdbId: Int? = null,
)

@Serializable
data class ItemPage(val items: List<ItemCard>, val total: Int, val offset: Int, val limit: Int, val unavailableServers: Int = 0,
    val unavailableServerNames: List<String> = emptyList(),
)

/** The best matches of one library kind; total counts every matching title. */
@Serializable
data class SearchGroup(val kind: String, val items: List<ItemCard> = emptyList(), val total: Int = 0) {
    val catalogKind: CatalogKind? get() = CatalogKind.entries.firstOrNull { it.value == kind }
}

@Serializable
data class SearchResult(val groups: List<SearchGroup> = emptyList(), val unavailableServers: Int = 0, val unavailableServerNames: List<String> = emptyList())

/** Searches shorter than this, once trimmed, are rejected by the API. */
const val MIN_SEARCH_LENGTH = 3

data class CatalogCount(val total: Int, val partial: Boolean = false)

@Serializable
enum class CatalogKind(val value: String) {
    @SerialName("movies") MOVIES("movies"),
    @SerialName("series") SERIES("series"),
    @SerialName("other") OTHER("other"),
}

@Serializable
data class ServerRef(val serverId: String, val serverName: String = "", val serverUrl: String? = null, val itemId: String = "")

@Serializable
data class HomeItem(
    val id: String, val kind: String, val title: String,
    val source: ServerRef,
    val showTitle: String = "", val seasonNumber: Int? = null, val episodeNumber: Int? = null,
    val posterUrl: String? = null,
    /** Landscape image; servers that predate it leave it out. */
    val backdropUrl: String? = null,
    /** Title logo of the movie or series; missing from the same servers. */
    val logoUrl: String? = null,
    val positionSeconds: Double = 0.0, val durationSeconds: Double = 0.0,
    val updatedAt: String? = null,
)

@Serializable
data class WatchlistItem(
    val id: String, val kind: String, val title: String,
    val source: ServerRef,
    val year: Int? = null, val posterUrl: String? = null,
    /** Groups the copies of a title. */
    @Required val tmdbId: Int? = null,
)

/** The copies of a title, as the user's own server sees them. */
@Serializable
data class TitleSources(val sources: List<ServerRef> = emptyList(), val inWatchlist: Boolean = false)

@Serializable
data class WatchlistResponse(val items: List<WatchlistItem> = emptyList(), val unavailableServers: Int = 0, val unavailableServerNames: List<String> = emptyList())

@Serializable
data class HomeResponse(
    val continueWatching: List<HomeItem> = emptyList(),
    val nextUp: List<HomeItem> = emptyList(),
    val unavailableServers: Int = 0,
    val unavailableServerNames: List<String> = emptyList(),
    /** The same servers, as the serverId of their items' source. */
    val unavailableServerIds: List<String> = emptyList(),
)

@Serializable
data class CatalogFilters(
    val genres: List<Int> = emptyList(), val excludeGenres: List<Int> = emptyList(),
    val actors: List<Int> = emptyList(),
    val creators: List<Int> = emptyList(),
    val languages: List<String> = emptyList(), val countries: List<String> = emptyList(),
    val yearMin: Int? = null, val yearMax: Int? = null,
    val votesMin: Int? = null,
    val runtimeMin: Int? = null, val runtimeMax: Int? = null,
    val resolution: String? = null, val audio: String? = null,
) {
    val count: Int get() = listOf(genres, excludeGenres, actors, creators, languages, countries).count { it.isNotEmpty() } +
        listOf(yearMin, yearMax, votesMin, runtimeMin, runtimeMax, resolution, audio).count { it != null }
    val valid: Boolean get() = genres.none { it in excludeGenres } &&
        listOf(genres, excludeGenres, actors, creators).all { it.size <= 20 && it.all { id -> id > 0 } } &&
        listOf(languages, countries).all { it.size <= 20 && it.all { code -> code.matches(Regex("[a-zA-Z]{2}")) } } &&
        listOfNotNull(yearMin, yearMax).all { it in 1800..9999 } &&
        (yearMin == null || yearMax == null || yearMin <= yearMax) &&
        (runtimeMin == null || runtimeMax == null || runtimeMin <= runtimeMax) &&
        listOfNotNull(runtimeMin, runtimeMax).all { it in 0..10000 } &&
        (votesMin == null || votesMin >= 0) &&
        (resolution == null || resolution in RESOLUTIONS) && (audio == null || audio in AUDIO_FORMATS)

    companion object {
        /** Values accepted by the API for the technical filters (see CatalogFilters in docs/openapi.yaml). */
        val RESOLUTIONS = listOf("2160p", "1080p", "720p", "SD")
        val AUDIO_FORMATS = listOf("atmos", "truehd", "eac3", "ac3", "dtsHdMa", "dts", "flac", "pcm", "aac", "opus", "mp3")
    }
}

@Serializable
data class CatalogQuery(
    val kind: CatalogKind, val libraryId: String? = null,
    /** The paired server holding the library; null when it is on the user's own server. */
    val serverId: String? = null,
    val query: String = "", val sort: String = "title",
    /** Reverses the default order of [sort]; kept when another sort is chosen. */
    val reverse: Boolean = false,
    val filters: CatalogFilters = CatalogFilters(), val offset: Int = 0,
)

@Serializable
data class FilterOption(val id: String, val label: String)

/** Filter categories too long to list whole: their picker waits for a search of [MIN_SEARCH_LENGTH] characters. */
val SEARCH_ONLY_FILTERS = setOf("actors", "creators", "countries")

/** How long the whole list of a short filter category (genres, languages) is reused once read. */
const val FILTER_CACHE_MILLIS = 24L * 60 * 60 * 1000

private fun foldFilterText(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/**
 * Searches a cached list like the server does (case and accent insensitive, on the label), keeping the selected
 * values, which come first so that the focus lands on them.
 */
fun searchFilterOptions(options: List<FilterOption>, query: String, selected: List<String>): List<FilterOption> {
    val term = foldFilterText(query.trim())
    return options.filter { it.id in selected || term.isEmpty() || foldFilterText(it.label).contains(term) }
        .sortedByDescending { it.id in selected }
}

@Serializable
data class FilterOptions(val options: Map<String, List<FilterOption>> = emptyMap(), val unavailableServers: Int = 0, val unavailableServerNames: List<String> = emptyList())

@Serializable
data class ServerInfo(val id: String, val name: String = "", val version: String = "")

@Serializable
data class FederatedToken(val token: String, val expiresAt: String)

@Serializable
data class Version(
    val id: String, val label: String, val durationSeconds: Double? = null, val error: String? = null,
    val audio: List<MediaTrack> = emptyList(), val subtitles: List<MediaTrack> = emptyList(),
    val resolution: String = "", val hdr: Boolean = false, val videoCodec: String = "",
    val colorTransfer: String = "",
    /** File size in bytes. */
    val size: Long = 0,
    /** Subtitles downloaded online for this file. */
    @Required val externalSubtitles: List<ExternalSubtitle> = emptyList(),
)

/** A subtitle downloaded from OpenSubtitles; the language is an OpenSubtitles code ("fr", "pt-BR"). */
@Serializable
data class ExternalSubtitle(val id: String, val language: String, val release: String = "", val hearingImpaired: Boolean = false)

/** A subtitle found online; hashMatch means it was made for this exact file. */
@Serializable
data class SubtitleResult(
    val fileId: Int, val language: String, val release: String = "", val downloadCount: Int = 0,
    val hearingImpaired: Boolean = false, val machineTranslated: Boolean = false, val hashMatch: Boolean = false,
)

@Serializable
data class SubtitleSearchResponse(val results: List<SubtitleResult> = emptyList())

@Serializable
data class SubtitleDownloadRequest(val versionId: String, val fileId: Int, val language: String, val release: String, val hearingImpaired: Boolean)

/** The item a server holds for a title, with the server it is read from (null for the signed-in server). */
data class TitleCopy(val source: ServerRef?, val item: ItemDetail)

/** A version of a title the user can pick, with the copy holding it. */
data class VersionChoice(val copy: TitleCopy, val version: Version)

@Serializable
data class MediaTrack(
    val index: Int, val language: String = "", val title: String = "", val codec: String = "",
    val channels: Int = 0, val default: Boolean = false, val forced: Boolean = false, val imageBased: Boolean = false,
)

@Serializable
// id is the TMDB person, the value of the actors and creators filters; absent when unknown.
data class CastMember(val name: String, val character: String = "", val photoUrl: String? = null, val id: Int? = null)

/** Catalog of a title's kind filtered on one person (category "actors" or "creators"), opened from its detail page. */
fun personCatalogQuery(itemKind: String, category: String, personId: Int): CatalogQuery {
    val kind = when (itemKind) {
        "series", "season", "episode" -> CatalogKind.SERIES
        "video" -> CatalogKind.OTHER
        else -> CatalogKind.MOVIES
    }
    val filters = if (category == "creators") CatalogFilters(creators = listOf(personId)) else CatalogFilters(actors = listOf(personId))
    return CatalogQuery(kind, filters = filters)
}

/** subtitleIndex picks a track of the file, externalSubtitleId a downloaded subtitle; at most one is set. */
@Serializable
data class PlaybackSelection(
    val versionId: String? = null, val audioIndex: Int? = null, val subtitleIndex: Int? = null, val externalSubtitleId: String? = null,
) {
    fun version(item: ItemDetail): Version? = item.versions.firstOrNull { it.id == versionId && it.error == null } ?: item.playableVersion

    fun normalized(item: ItemDetail): PlaybackSelection {
        val selected = version(item) ?: return PlaybackSelection()
        val audio = selected.audio.firstOrNull { it.index == audioIndex }
            ?: selected.audio.firstOrNull { it.default } ?: selected.audio.firstOrNull()
        val subtitle = subtitleIndex?.takeIf { index -> selected.subtitles.any { it.index == index } }
        val external = externalSubtitleId?.takeIf { id -> subtitle == null && selected.externalSubtitles.any { it.id == id } }
        return PlaybackSelection(selected.id, audio?.index, subtitle, external)
    }
}

@Serializable
data class ChildItem(
    val id: String,
    val kind: String,
    val title: String,
    val posterUrl: String? = null,
    val thumbUrl: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val watched: Boolean = false,
    val overview: String? = null,
    val runtimeMinutes: Int? = null,
    val positionSeconds: Double = 0.0,
    /** Episodes of a season the caller has not watched yet. */
    val unwatchedCount: Int? = null,
)

@Serializable
data class Ancestor(val id: String, val kind: String, val title: String, val seasonNumber: Int? = null)

@Serializable
data class PlayTarget(val id: String, val positionSeconds: Double = 0.0)

@Serializable
data class ItemDetail(
    val id: String,
    val kind: String,
    val title: String,
    val overview: String? = null,
    val year: Int? = null,
    val posterUrl: String? = null,
    val versions: List<Version>,
    /** Server sequence: season number, then episode number; do not sort by title. */
    val children: List<ChildItem>,
    val positionSeconds: Double = 0.0,
    val watched: Boolean = false,
    @Required val resumeSelection: PlaybackSelection? = null,
    val playTarget: PlayTarget? = null,
    val next: PlayTarget? = null,
    val cast: List<CastMember> = emptyList(),
    /** Directors or creators with their picture. */
    @Required val directorCredits: List<CastMember> = emptyList(),
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val originalTitle: String? = null,
    /** TMDB code of the original language; episodes carry their series'. */
    @Required val originalLanguage: String? = null,
    val tagline: String? = null,
    val runtimeMinutes: Int? = null,
    val rating: Double? = null,
    /** IMDb public rating (0–10) from IMDb's daily dataset. */
    @Required val imdbRating: Double? = null,
    val genres: List<String> = emptyList(),
    val backdropUrl: String? = null,
    /** Title logo shown while paused; episodes carry their series'. */
    @Required val logoUrl: String? = null,
    val thumbUrl: String? = null,
    /** Series then season for an episode. */
    val ancestors: List<Ancestor> = emptyList(),
    /** Set on top-level titles the user added to their watchlist, through this copy or another copy of the title. */
    @Required val inWatchlist: Boolean = false,
    /** Groups the copies of a title held by several libraries or servers. */
    val tmdbId: Int? = null,
    /** TMDB saga of a movie, listed by [PlysApi.tmdbCollection]. */
    @Required val tmdbCollectionId: Int? = null,
    /** TMDB language used to enrich this copy; absent when unknown. */
    val metadataLanguage: String? = null,
    /** The copies of a top-level title across the servers, sent by the user's own server for its items only. */
    val sources: List<ServerRef> = emptyList(),
    /** Subtitles can be searched online for the versions of this item. */
    val subtitleSearch: Boolean = false,
    /** Other titles an administrator grouped with this movie or video, in release order. */
    @Required val collection: List<ItemCard> = emptyList(),
) {
    /** Movies, series and videos can be watchlisted; seasons, episodes and parts cannot. */
    val canWatchlist: Boolean get() = ancestors.isEmpty() && kind in setOf("movie", "series", "video")
    val playableVersion: Version? get() = versions.firstOrNull { it.error == null }
}

@Serializable
data class ClientCaps(
    val videoCodecs: List<String>,
    val audioCodecs: List<String>,
    val hdr: Boolean = false,
    val maxHeight: Int = 1080,
    val preferredAudioCodec: String = "",
    /** Bandwidth limit in bits per second, 0 when unset. */
    val maxBitrate: Long = 0,
    /** Most audio channels the player decodes, 0 when unlimited; left out then, as older servers refuse it. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val maxAudioChannels: Int = 0,
    /** Container of the HLS segments, "mpegts" or empty for fragmented MP4; left out then, as older servers refuse it. */
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val segmentFormat: String = "",
)

@Serializable
data class PlaybackRequest(
    val versionId: String, val start: Double, val caps: ClientCaps, val audioIndex: Int? = null, val subtitleIndex: Int? = null,
    val externalSubtitleId: String? = null,
)

@Serializable
data class PlaybackSession(
    val id: String, val playlistUrl: String, val start: Double, val duration: Double,
    val subtitleUrl: String? = null, val burnedSubtitle: Boolean = false, val copyVideo: Boolean? = null,
    /** Expected stream bitrate in bits per second; absent when only measuring can tell. */
    val bitrate: Long? = null,
    /** Height of the picture sent. */
    val height: Int? = null,
    /** The stream as one MPEG-TS file, when these segments were asked for; absent on older servers. */
    val streamUrl: String? = null,
)

@Serializable
data class ProgressRequest(
    val positionSeconds: Double,
    val durationSeconds: Double,
    val selection: PlaybackSelection? = null,
)

@Serializable
data class AutoplayRequest(val autoplayNext: Boolean)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String,
    val deviceName: String = "Android",
    val tokenDelivery: String = "body",
)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class DeviceLoginRequest(val deviceName: String = "Android")

@Serializable
data class DeviceLoginStart(
    val deviceCode: String,
    val userCode: String,
    /** Empty when the server has no public URL: the TV then points the phone to the address it signed in with. */
    val verificationUrl: String = "",
    val interval: Int = 5,
)

@Serializable
data class DeviceTokenRequest(val deviceCode: String)

/** A sign-in waiting for a phone: the TV shows [userCode] and a QR code of [verificationUrl]. */
data class DeviceLogin(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    /** Address shown under the QR code, for a phone that types it: the verification URL without its code. */
    val manualUrl: String,
    val intervalMillis: Long,
)

@Serializable
data class SetupStatus(val needsSetup: Boolean)
