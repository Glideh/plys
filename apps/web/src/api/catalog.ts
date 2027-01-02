import { api } from './client'
import type { ItemKind, LibraryKind, LibraryScope } from './libraries'
import { serializeFilters, type CatalogFilters, type FilterCategory, type FilterOptionsPage } from './catalogFilters'

export const itemSorts = ['title', 'year', 'added', 'rating', 'imdbRating', 'watched', 'duration'] as const
export type ItemSort = (typeof itemSorts)[number]
export type MatchStatus = 'pending' | 'matched' | 'unmatched' | 'manual' | 'skipped'

/** A server holding a version of a grouped title; the first source of a card is its primary one. */
export interface CardSource {
  serverId: string
  serverName: string
  /** Absolute URL of a paired server; absent for the local one. */
  serverUrl?: string
  itemId: string
}

export interface ItemCard {
  id: string
  kind: ItemKind
  title: string
  year: number | null
  posterUrl: string | null
  rating: number | null
  episodeCount?: number
  matchStatus: MatchStatus
  /** Movies and videos watched, or series whose episodes are all watched. */
  watched: boolean
  unwatchedCount?: number
  /** Only set on the kind listings, which merge the servers of the federation. */
  sources?: CardSource[]
}

export interface ItemPage {
  items: ItemCard[]
  total: number
  offset: number
  limit: number
  unavailableServers?: number
  /** Names of the excluded servers; paused servers are neither counted nor named. */
  unavailableServerNames?: string[]
}

/** Searches shorter than this, once trimmed, are rejected by the API. */
export const MIN_SEARCH_LENGTH = 3

export interface SearchGroup {
  kind: LibraryKind
  /** The best matches of the kind, at most the requested limit. */
  items: ItemCard[]
  /** Every matching title of the kind. */
  total: number
}

export interface SearchResult {
  /** Only the kinds with matches, in the order movies, series, other. */
  groups: SearchGroup[]
  unavailableServers: number
  /** Names of the excluded servers; paused servers are neither counted nor named. */
  unavailableServerNames?: string[]
}

export interface Track {
  index: number
  language?: string
  codec: string
  title?: string
  channels?: number
  default: boolean
  forced?: boolean
  imageBased?: boolean
}

export interface ExternalSubtitle {
  id: string
  /** OpenSubtitles code: ISO 639-1 (`fr`), or with a region (`pt-BR`). */
  language: string
  release: string
  hearingImpaired: boolean
  source: 'opensubtitles'
}

export interface Version {
  id: string
  label: string
  resolution?: string
  hdr: boolean
  videoCodec?: string
  edition: string | null
  size: number
  durationSeconds: number | null
  audio: Track[]
  subtitles: Track[]
  /** Subtitles downloaded online for this file, shared by every user. */
  externalSubtitles: ExternalSubtitle[]
  error?: string
  /** Location of the file on the server, only sent to admins. */
  path?: string
}

export interface ChildItem {
  id: string
  kind: ItemKind
  title: string
  overview: string | null
  year: number | null
  releaseDate: string | null
  runtimeMinutes: number | null
  rating: number | null
  posterUrl: string | null
  thumbUrl: string | null
  seasonNumber?: number
  episodeNumber?: number
  episodeNumberEnd?: number
  childCount?: number
  watched: boolean
  /** Resume point in seconds, 0 when none. */
  positionSeconds: number
  unwatchedCount?: number
}

export interface Ancestor {
  id: string
  kind: ItemKind
  title: string
  seasonNumber?: number
}

/** A credited person; id is the TMDB person, absent when unknown. */
export interface Person {
  id?: number
  name: string
  character?: string
  photoUrl: string | null
}

/** A field an administrator edited by hand; metadata refreshes keep it. */
export type EditedField = 'title' | 'originalTitle' | 'releaseDate' | 'tagline' | 'overview' | 'directors' | 'cast' | 'poster'

/** Fields to change on an item; an empty string clears an optional text and the release date. */
export interface MetadataEdit {
  title?: string
  originalTitle?: string
  /** YYYY-MM-DD. */
  releaseDate?: string
  tagline?: string
  overview?: string
  directors?: string[]
  cast?: { name: string; character: string }[]
}

export interface PlaybackSelection {
  versionId: string
  audioIndex: number | null
  subtitleIndex: number | null
  externalSubtitleId: string | null
}

export interface ItemDetail {
  id: string
  kind: ItemKind
  libraryId: string
  title: string
  originalTitle: string | null
  /** TMDB language the title was made in, the series' for seasons and episodes. */
  originalLanguage: string | null
  /** TMDB language used to enrich this copy; absent when unknown. */
  metadataLanguage?: string
  year: number | null
  overview: string | null
  tagline: string | null
  releaseDate: string | null
  runtimeMinutes: number | null
  rating: number | null
  /** IMDb public rating (0–10) and vote count from IMDb's daily dataset. */
  imdbId: string | null
  imdbRating: number | null
  imdbVotes: number | null
  genres: string[]
  directors: string[]
  /** Directors or creators with their picture. */
  directorCredits: Person[]
  cast: Person[]
  posterUrl: string | null
  backdropUrl: string | null
  /** Title logo shown by the player while paused; seasons, episodes and parts carry their series' or movie's. */
  logoUrl: string | null
  thumbUrl: string | null
  tmdbId: number | null
  /** TMDB saga of a movie, listed by catalogApi.tmdbCollection. */
  tmdbCollectionId: number | null
  /** FanKai identity is separate from TMDB; absent when the title is not matched on FanKai. */
  fankaiId?: number
  matchStatus: MatchStatus
  /** Subtitles can be searched online for the versions of this item. */
  subtitleSearch: boolean
  seasonNumber?: number
  episodeNumber?: number
  episodeNumberEnd?: number
  ancestors: Ancestor[]
  versions: Version[]
  /** Server sequence: season number, then episode number; do not sort by title. */
  children: ChildItem[]
  watched: boolean
  positionSeconds: number
  /** Exact tracks of the unfinished playback. */
  resumeSelection: PlaybackSelection | null
  /** Set on top-level titles (movies, series, videos) the user added to their watchlist. */
  inWatchlist: boolean
  /** What "play" starts on a series or season. */
  playTarget: PlayTarget | null
  /** Follows an episode in viewing order. */
  next: PlayTarget | null
  /** Other servers holding a version of this title; only set on local top-level titles. */
  sources: CardSource[]
  /** Deepest folder holding every file of the item and its children, only sent to admins. */
  folder?: string
  /** Fields an administrator edited by hand, only sent to admins. */
  editedFields?: EditedField[]
  /** Other titles grouped with this movie or video that the user can read, in release order. */
  collection: ItemCard[]
}

/** A title of a collection, as the administrator editing it sees it. */
export interface CollectionMember {
  id: string
  kind: ItemKind
  title: string
  year: number | null
  posterUrl: string | null
}

export interface PlayTarget {
  id: string
  kind: ItemKind
  title: string
  seasonNumber?: number
  episodeNumber?: number
  positionSeconds: number
  resume: boolean
  rewatch: boolean
}

export interface TMDBMatchCandidate {
  tmdbId: number
  title: string
  originalTitle?: string
  year?: number
  overview?: string
  posterUrl: string | null
}

export interface FanKaiMatchCandidate {
  fankaiId: number
  title: string
  originalTitle?: string
  year?: number
  overview?: string
}

export type MatchCandidate = TMDBMatchCandidate | FanKaiMatchCandidate

export const catalogApi = {
  list: (libraryId: string, params: { query?: string; sort?: ItemSort; reverse?: boolean; offset?: number; limit?: number; filters?: CatalogFilters }, signal?: AbortSignal) => {
    const qs = new URLSearchParams()
    for (const [key, value] of Object.entries({ ...params, reverse: params.reverse || undefined, filters: params.filters && serializeFilters(params.filters) })) if (value !== undefined && value !== '') qs.set(key, String(value))
    return api<ItemPage>(`/libraries/${libraryId}/items?${qs}`, { signal })
  },
  listKind: (kind: LibraryKind, params: { library?: string; server?: string; query?: string; sort?: ItemSort; reverse?: boolean; offset?: number; limit?: number; filters?: CatalogFilters }, signal?: AbortSignal) => {
    const qs = new URLSearchParams()
    for (const [key, value] of Object.entries({ ...params, reverse: params.reverse || undefined, filters: params.filters && serializeFilters(params.filters) })) if (value !== undefined && value !== '') qs.set(key, String(value))
    return api<ItemPage>(`/kinds/${kind}/items?${qs}`, { signal })
  },
  search: (query: string, limit?: number) => {
    const qs = new URLSearchParams({ query })
    if (limit) qs.set('limit', String(limit))
    return api<SearchResult>(`/search?${qs}`)
  },
  get: (id: string) => api<ItemDetail>(`/items/${id}`),
  filterOptions: (kind: LibraryKind, scope?: LibraryScope, category?: FilterCategory, query = '', selected: string[] = [], locale = 'fr') => {
    const params = new URLSearchParams({ query, locale })
    if (scope) params.set('library', scope.library)
    if (scope?.server) params.set('server', scope.server)
    if (category) params.set('category', category)
    if (selected.length) params.set('selected', selected.join(','))
    return api<FilterOptionsPage>(`/kinds/${kind}/filters?${params}`)
  },
  /** Movies of a TMDB saga across the federation, oldest first; peers that do not know sagas are left out. */
  tmdbCollection: (collectionId: number, metadataLanguage?: string | null, signal?: AbortSignal) => {
    const qs = new URLSearchParams({ sort: 'release', limit: '100', filters: JSON.stringify({ tmdbCollections: [collectionId] }) })
    if (metadataLanguage) qs.set('preferMetadataLanguage', metadataLanguage)
    return api<ItemPage>(`/kinds/movies/items?${qs}`, { signal })
  },
  /** The servers holding a title, and whether any copy of it is in the user's watchlist. */
  titleSources: (kind: ItemKind, tmdbId: number) =>
    api<{ sources: CardSource[]; inWatchlist: boolean }>(`/kinds/${kind}/titles/${tmdbId}/sources`),
  searchMatch: (id: string, query: string, year?: number) => {
    const qs = new URLSearchParams({ query })
    if (year) qs.set('year', String(year))
    return api<{ items: TMDBMatchCandidate[] }>(`/items/${id}/match/search?${qs}`).then((r) => r.items)
  },
  searchFanKaiMatch: (id: string, query: string, year?: number) => {
    const qs = new URLSearchParams({ query })
    if (year) qs.set('year', String(year))
    return api<{ items: FanKaiMatchCandidate[] }>(`/items/${id}/match/fankai/search?${qs}`).then((r) => r.items)
  },
  setMatch: (id: string, tmdbId: number) => api<{ merged?: boolean }>(`/items/${id}/match`, { method: 'POST', body: { tmdbId } }),
  setFanKaiMatch: (id: string, fankaiId: number) =>
    api<{ merged?: boolean }>(`/items/${id}/match/fankai`, { method: 'POST', body: { fankaiId } }),
  /** Forgets the TMDB or FanKai entry; the title goes back to its file name and scans leave it alone. */
  removeMatch: (id: string) => api<unknown>(`/items/${id}/match`, { method: 'DELETE' }),
  refresh: (id: string) => api<{ merged?: boolean }>(`/items/${id}/refresh`, { method: 'POST' }),
  /** Saves an administrator's changes; the fields sent are locked against metadata refreshes. */
  editMetadata: (id: string, changes: MetadataEdit) => api<unknown>(`/items/${id}/metadata`, { method: 'PATCH', body: changes }),
  /** Unlocks the edited fields and fetches the metadata again. */
  revertMetadata: (id: string) => api<{ merged?: boolean }>(`/items/${id}/metadata`, { method: 'DELETE' }),
  /** Every other title of the item's collection, for an administrator. */
  collection: (id: string) => api<{ items: CollectionMember[] }>(`/items/${id}/collection`).then((r) => r.items),
  /** Movies and videos of every library that can join the item's collection. */
  searchCollection: (id: string, query: string, signal?: AbortSignal) =>
    api<{ items: CollectionMember[] }>(`/items/${id}/collection/search?${new URLSearchParams({ query })}`, { signal }).then((r) => r.items),
  /** Groups the item with these titles; an empty list takes the item out of its collection. */
  setCollection: (id: string, itemIds: string[]) =>
    api<{ items: CollectionMember[] }>(`/items/${id}/collection`, { method: 'PUT', body: { itemIds } }).then((r) => r.items),
  /** Uploads a JPEG or PNG poster for a movie or series. */
  setPoster: (id: string, file: Blob) => api<unknown>(`/items/${id}/poster`, { method: 'PUT', body: file }),
}
