import { api } from './client'

export const libraryKinds = ['movies', 'series', 'other'] as const
export type LibraryKind = (typeof libraryKinds)[number]
export type ItemKind = 'movie' | 'series' | 'season' | 'episode' | 'video'

export interface Library {
  id: string
  name: string
  kind: LibraryKind
  /** Personal home shortcut; returned by list and get. */
  pinned?: boolean
  /** Only returned to admins. */
  paths?: string[]
  /** Only returned by the list endpoint. */
  counts?: Partial<Record<ItemKind, number>>
  /** Admin only: movies, series and videos per metadata status. */
  matchCounts?: Partial<Record<'pending' | 'matched' | 'unmatched' | 'manual' | 'skipped', number>>
  lastScannedAt: string | null
  restricted: boolean
  /** TMDB language of this library; null when it follows the server-wide metadata language. */
  metadataLanguage: string | null
  /** Admin only: users allowed when the library is restricted. */
  userIds?: string[]
  createdAt: string
}

/** A library of one kind as a catalog filter, on this server or a paired one. */
export interface KindLibrary {
  id: string
  name: string
  serverId: string
  serverName: string
  /** Set for the libraries of the user's own server. */
  local: boolean
}

/** One library to narrow a catalog to; `server` is the paired server holding it, absent for a local library. */
export interface LibraryScope {
  library: string
  server?: string
}

export interface ScanStatus {
  libraryId: string
  state: 'queued' | 'running' | 'done' | 'failed'
  stage?: 'files' | 'metadata'
  total: number
  processed: number
  added: number
  probed: number
  unmatched: number
  failed: number
  missing: number
  /** A folder was unreachable or empty, so missing files were not flagged. */
  incomplete: boolean
  metaTotal: number
  metaDone: number
  metaError?: string
  startedAt?: string
  finishedAt?: string
  error?: string
}

export interface FolderEntry {
  name: string
  path: string
}

export interface BrowseResult {
  /** null when listing the media roots. */
  path: string | null
  /** null when going up leads back to the media roots. */
  parent: string | null
  entries: FolderEntry[]
}

export const librariesApi = {
  list: () => api<{ items: Library[] }>('/libraries').then((r) => r.items),
  /** An empty metadataLanguage follows the server-wide metadata language. */
  create: (body: {
    name: string
    kind: LibraryKind
    paths: string[]
    restricted: boolean
    userIds: string[]
    metadataLanguage?: string
  }) => api<Library>('/libraries', { method: 'POST', body }),
  /** An empty metadataLanguage removes the library's override. */
  update: (
    id: string,
    body: { name?: string; paths?: string[]; restricted?: boolean; userIds?: string[]; metadataLanguage?: string },
  ) =>
    api<Library>(`/libraries/${id}`, { method: 'PATCH', body }),
  get: (id: string) => api<Library>(`/libraries/${id}`),
  /** The libraries of one kind on every server: local ones first, then those of each paired server. */
  ofKind: (kind: LibraryKind) => api<{ items: KindLibrary[] }>(`/kinds/${kind}/libraries`).then((r) => r.items),
  setPinned: (id: string, pinned: boolean) => api<void>(`/libraries/${id}/pin`, { method: pinned ? 'PUT' : 'DELETE' }),
  remove: (id: string) => api<void>(`/libraries/${id}`, { method: 'DELETE' }),
  browse: (path: string | null) =>
    api<BrowseResult>(`/admin/fs/browse${path ? `?path=${encodeURIComponent(path)}` : ''}`),
  scan: (id: string) => api<ScanStatus>(`/libraries/${id}/scan`, { method: 'POST' }),
  scans: () => api<{ items: ScanStatus[] }>('/admin/scans').then((r) => r.items),
}
