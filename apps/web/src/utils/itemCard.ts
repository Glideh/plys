import type { ItemCard } from '@/api/catalog'
import { isRemote, serverQuery, type ServerRef } from '@/api/federation'

/** The server of the primary source when it is a paired peer; null when the card is local. */
export function remotePrimary(it: ItemCard): ServerRef | null {
  const s = it.sources?.[0]
  if (!s || !isRemote(s.serverId)) return null
  return { serverId: s.serverId, serverName: s.serverName, baseUrl: s.serverUrl ?? null }
}

/** Page of the title on the server of its primary source. */
export function itemRoute(it: ItemCard) {
  const server = remotePrimary(it)
  const s = it.sources?.[0]
  if (!server || !s) return { name: 'item', params: { id: it.id } }
  return { name: 'item', params: { id: s.itemId }, query: serverQuery(server) }
}
