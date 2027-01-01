import { api, type User } from './client'
import type { ClientCaps } from './playback'

interface SourceTrack {
  codec: string
  profile?: string
  language?: string
  channels?: number
  width?: number
  height?: number
  pixFmt?: string
  colorTransfer?: string
}

export type PlaybackReason =
  | 'image_subtitle'
  | 'video_container_codec'
  | 'video_client_codec'
  | 'h264_high_bit_depth'
  | 'hdr_unsupported'
  | 'height_limit'
  | 'bitrate_limit'
  | 'rotation'
  | 'audio_container_codec'
  | 'audio_client_codec'
  | 'preferred_surround'
  | 'audio_channel_limit'

type ProcessingDevice = 'cpu' | 'qsv' | 'vaapi' | 'vulkan'

type PlaybackUser = Pick<User, 'id' | 'displayName' | 'avatarUpdatedAt'>

/** How a session is served: the live sessions and the history describe it the same way. */
export interface PlaybackDetails {
  source: {
    title: string
    container: string
    video?: SourceTrack
    audio?: SourceTrack
    subtitle?: SourceTrack
    externalSubtitle: boolean
  }
  caps: ClientCaps
  plan: {
    copyVideo: boolean
    copyAudio: boolean
    tonemap: boolean
    burnSubtitle: boolean
    width?: number
    height?: number
    audioChannels?: number
    videoBitrate?: number
  }
  reasons: PlaybackReason[]
  videoPipeline?: {
    decode: ProcessingDevice
    toneMap?: ProcessingDevice
    burnSubtitle?: ProcessingDevice
    scale: ProcessingDevice
    encode: ProcessingDevice
  }
  outputAudioCodec?: string
}

export interface AdminPlaybackSession extends PlaybackDetails {
  id: string
  user: PlaybackUser | null
  process: 'running' | 'buffered' | 'finished' | 'failed'
  /** Media time FFmpeg produces per second; absent while unmeasured or not running. */
  speed?: number
  startedAt: string
  lastAccess: string
}

export type PlaybackPlatform = 'web' | 'androidtv' | 'fire' | 'android' | 'ios' | 'vega' | 'other'

/** Sessions of a user, file and platform that follow each other closely (seeks, track changes) share an entry. */
export interface PlaybackHistoryEntry extends PlaybackDetails {
  id: string
  user: PlaybackUser
  media: {
    /** Absent once the item left the library. */
    itemId: string | null
    title: string
    kind?: 'movie' | 'episode' | 'video' | 'series' | 'season'
    seriesTitle?: string
    seasonNumber?: number
    episodeNumber?: number
  }
  platform: PlaybackPlatform
  startedAt: string
  lastActiveAt: string
  /** Time the sessions were streamed, in seconds. */
  durationSeconds: number
  /** FFmpeg's average measured speed; absent when it was never measured. */
  speed?: number
}

export interface PlaybackHistoryPage {
  items: PlaybackHistoryEntry[]
  total: number
  offset: number
  limit: number
}

export const adminPlaybackApi = {
  list: (signal: AbortSignal) =>
    api<{ items: AdminPlaybackSession[] }>('/admin/playback/sessions', { signal }).then((result) => result.items),
  history: (offset: number, limit: number, signal?: AbortSignal) =>
    api<PlaybackHistoryPage>(`/admin/playback/history?offset=${offset}&limit=${limit}`, { signal }),
}
