import type { CardSource } from './catalog'
import { api } from './client'
import type { ItemKind } from './libraries'

/** Card of the home rails ("continue watching", "next up"). */
export interface HomeItem {
  id: string
  kind: ItemKind
  title: string
  showTitle?: string
  seasonNumber?: number
  episodeNumber?: number
  posterUrl: string | null
  /** Landscape image; missing from servers that predate it. */
  backdropUrl?: string | null
  /** Title logo of the movie or series; missing from the same servers. */
  logoUrl?: string | null
  positionSeconds: number
  durationSeconds: number
  updatedAt: string
  /** The server holding the item, this one or a paired one. */
  source: CardSource
}

export interface HomeRails {
  continueWatching: HomeItem[]
  nextUp: HomeItem[]
  unavailableServers: number
  unavailableServerNames: string[]
}

export const progressApi = {
  report: (itemId: string, positionSeconds: number, durationSeconds: number, keepalive = false) =>
    api<{ watched: boolean }>(`/items/${itemId}/progress`, {
      method: 'PUT',
      body: { positionSeconds, durationSeconds },
      keepalive,
    }),
  setWatched: (itemId: string, watched: boolean) =>
    api<void>(`/items/${itemId}/watched`, { method: watched ? 'POST' : 'DELETE' }),
  /** The rails of the home page, across this server and its paired servers. */
  home: () => api<HomeRails>('/me/home'),
}
