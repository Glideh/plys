import type { CardSource, ItemCard } from '@/api/catalog'
import { isRemote, serverQuery, type ServerRef } from '@/api/federation'
import type { HomeItem } from '@/api/progress'

/** The paired server of a source; null when it is this server. */
export function remoteSource(s: CardSource | undefined): ServerRef | null {
  if (!s || !isRemote(s.serverId)) return null
  return { serverId: s.serverId, serverName: s.serverName, baseUrl: s.serverUrl ?? null }
}

/** The server of the primary source when it is a paired peer; null when the card is local. */
export function remotePrimary(it: ItemCard): ServerRef | null {
  return remoteSource(it.sources?.[0])
}

/** Page of the title on the server of its primary source. */
export function itemRoute(it: ItemCard) {
  const server = remotePrimary(it)
  const s = it.sources?.[0]
  if (!server || !s) return { name: 'item', params: { id: it.id } }
  return { name: 'item', params: { id: s.itemId }, query: serverQuery(server) }
}

/** Page of an item of the home rails, on the server holding it. */
export function homeItemRoute(it: HomeItem) {
  return { name: 'item', params: { id: it.id }, query: serverQuery(remoteSource(it.source)) }
}

/** Player of an item of the home rails, on the server holding it; `resume` starts at the position reached. */
export function homeWatchRoute(it: HomeItem, resume: boolean) {
  return {
    name: 'watch',
    params: { id: it.id },
    query: { ...serverQuery(remoteSource(it.source)), ...(resume && it.positionSeconds ? { t: Math.floor(it.positionSeconds) } : {}) },
  }
}
