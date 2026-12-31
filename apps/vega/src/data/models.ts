import type {FilterOption} from './filters';

export interface User {
  id: string;
  username: string;
  displayName: string;
  /** Only set when the user has an avatar; changes with it. */
  avatarUpdatedAt?: string;
  locale: string;
  trackPreferences?: TrackPreferences;
  /** Start the next episode when one ends. */
  autoplayNext?: boolean;
}

/**
 * Rules learnt from the choices of the user, on every device: the audio wanted for each original language ("original" or
 * a language), and the subtitles wanted for each language of the audio played ("off" or a language).
 */
export interface TrackPreferences {
  audio: Record<string, string>;
  subtitles: Record<string, string>;
}

/** Rules to add to the others. */
export type TrackRules = Partial<TrackPreferences>;

/** `Session` of docs/openapi.yaml, with the refresh token in the body. */
export interface Session {
  accessToken: string;
  refreshToken: string;
  user: User;
}

/** A sign-in waiting for a phone: the TV shows `userCode` and a QR code of `verificationUrl`. */
export interface DeviceLogin {
  deviceCode: string;
  userCode: string;
  verificationUrl: string;
  /** The same page without the code, to type by hand. */
  manualUrl: string;
  intervalMs: number;
}

export type CatalogKind = 'movies' | 'series' | 'other';
export type CatalogSort = 'title' | 'added' | 'year' | 'rating';

/** A copy of a title. `serverUrl` is only set for a paired server, which is then asked directly. */
export interface ServerRef {
  serverId: string;
  serverName?: string;
  serverUrl?: string | null;
  itemId?: string;
}

/** What it takes to open a title: its id on the server that holds it. */
export interface ItemRef {
  id: string;
  source?: ServerRef;
}

/** `TitleSources` of a title: its copies, and whether any of them is in the watchlist. */
export interface TitleSources {
  sources: ServerRef[];
  inWatchlist: boolean;
}

/** A title as one server holds it. */
export interface Title {
  /** The copy shown. */
  ref: ItemRef;
  item: ItemDetail;
  /** Every known copy, the shown one included. Empty for seasons, episodes and titles without TMDB id. */
  sources: ServerRef[];
  /** The server holding the copy shown, the user's own one included; empty when it is not known. */
  serverName: string;
  /** The episode that a series or a season plays next, on the same server. */
  target: PlayTarget | null;
}

export interface PlayTarget {
  ref: ItemRef;
  item: ItemDetail;
  position: number;
}

/** What a server holds for a title: its versions are offered with those of the other servers. */
export interface TitleCopy {
  ref: ItemRef;
  item: ItemDetail;
  serverName: string;
}

export interface ItemCard {
  id: string;
  kind: string;
  title: string;
  year?: number | null;
  posterUrl?: string | null;
  watched?: boolean;
  unwatchedCount?: number | null;
  sources?: ServerRef[];
}

interface Aggregated {
  /** Paired servers missing from the answer. */
  unavailableServers?: number;
  unavailableServerNames?: string[];
}

export interface ItemPage extends Aggregated {
  items: ItemCard[];
  total: number;
}

/** The values offered for a filter. */
export interface FilterOptions extends Aggregated {
  options: FilterOption[];
}

/** The best matches of one kind; `total` counts them all. */
export interface SearchGroup {
  kind: CatalogKind;
  items: ItemCard[];
  total: number;
}

export interface SearchResult extends Aggregated {
  /** Only the kinds with matches. */
  groups: SearchGroup[];
}

export interface HomeItem {
  id: string;
  kind: string;
  title: string;
  source: ServerRef;
  showTitle?: string;
  seasonNumber?: number | null;
  episodeNumber?: number | null;
  posterUrl?: string | null;
  /** Landscape image; servers that predate it leave it out. */
  backdropUrl?: string | null;
  /** Title logo of the movie or series; missing from the same servers. */
  logoUrl?: string | null;
  positionSeconds?: number;
  durationSeconds?: number;
}

export interface Home extends Aggregated {
  continueWatching: HomeItem[];
  nextUp: HomeItem[];
}

export interface WatchlistItem {
  id: string;
  kind: string;
  title: string;
  year?: number | null;
  posterUrl?: string | null;
  source: ServerRef;
}

export interface Watchlist extends Aggregated {
  /** The titles added last come first. */
  items: WatchlistItem[];
}

export interface ChildItem {
  id: string;
  kind: string;
  title: string;
  posterUrl?: string | null;
  thumbUrl?: string | null;
  seasonNumber?: number | null;
  episodeNumber?: number | null;
  watched?: boolean;
  runtimeMinutes?: number | null;
  positionSeconds?: number;
  unwatchedCount?: number | null;
}

export interface Version {
  id: string;
  /** Resolution and codec, e.g. "1080p · H264". */
  label?: string;
  /** "2160p", "1080p", "720p" or "SD". */
  resolution?: string;
  /** "H.264", "HEVC", "AV1"... */
  videoCodec?: string;
  hdr?: boolean;
  /** Bytes. */
  size?: number;
  error?: string | null;
  durationSeconds?: number | null;
  audio?: Track[];
  subtitles?: Track[];
  /** Subtitles downloaded online from another app. */
  externalSubtitles?: {id: string; language: string; release?: string; hearingImpaired?: boolean}[];
}

/** An audio or subtitle track of a file. */
export interface Track {
  index: number;
  language?: string;
  codec?: string;
  title?: string;
  channels?: number;
  default?: boolean;
  forced?: boolean;
  /** Pictures, that the server draws on the video. */
  imageBased?: boolean;
}

/** The tracks chosen for a title, shared between the devices of the user. */
export interface PlaybackSelection {
  versionId: string;
  audioIndex: number | null;
  subtitleIndex: number | null;
  externalSubtitleId: string | null;
}

export interface PlaybackSession {
  id: string;
  playlistUrl: string;
  /** Position of the start of the stream in the file, in seconds. */
  start: number;
  duration: number;
  audioIndex: number | null;
  /** The text subtitles, as WebVTT. */
  subtitleUrl?: string | null;
  /** The server draws the subtitles on the video. */
  burnedSubtitle?: boolean;
}

export interface NextItem {
  id: string;
  kind: string;
  title: string;
  seasonNumber?: number | null;
  episodeNumber?: number | null;
  positionSeconds: number;
}

export interface ItemDetail extends ChildItem {
  originalTitle?: string | null;
  originalLanguage?: string | null;
  tagline?: string | null;
  overview?: string | null;
  year?: number | null;
  rating?: number | null;
  imdbRating?: number | null;
  genres?: string[];
  backdropUrl?: string | null;
  cast?: {name: string}[];
  directors?: string[];
  ancestors?: {id: string; kind: string; title: string; seasonNumber?: number | null}[];
  versions?: Version[];
  resumeSelection?: PlaybackSelection | null;
  /** In the order of the server: do not sort. */
  children?: ChildItem[];
  /** The episode that follows, and where to start it. */
  next?: NextItem | null;
  /** The episode that a series or a season plays, and where to start it. */
  playTarget?: NextItem | null;
  inWatchlist?: boolean;
  /** The copies of a top-level title. A paired server does not tell them. */
  sources?: ServerRef[];
  tmdbId?: number | null;
}
