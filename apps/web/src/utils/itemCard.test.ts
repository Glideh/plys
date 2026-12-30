import { afterEach, describe, expect, it } from 'vitest'
import type { ItemCard } from '@/api/catalog'
import { localServerId, serverQuery } from '@/api/federation'
import { itemRoute, remotePrimary } from './itemCard'

const source = (serverId: string, itemId: string) => ({ serverId, serverName: serverId, serverUrl: `https://${serverId}.test`, itemId })
const card = (...sources: ReturnType<typeof source>[]) => ({ id: 'card', sources }) as unknown as ItemCard

describe('itemCard', () => {
  afterEach(() => (localServerId.value = null))

  it('opens a local title on this server', () => {
    localServerId.value = 'here'
    expect(remotePrimary(card(source('here', 'a')))).toBeNull()
    expect(itemRoute(card(source('here', 'a')))).toEqual({ name: 'item', params: { id: 'card' } })
    expect(itemRoute(card())).toEqual({ name: 'item', params: { id: 'card' } })
  })

  it('opens the title of a paired server with its own id', () => {
    localServerId.value = 'here'
    const server = { serverId: 'peer', serverName: 'peer', baseUrl: 'https://peer.test' }
    expect(remotePrimary(card(source('peer', 'b'), source('here', 'a')))).toEqual(server)
    expect(itemRoute(card(source('peer', 'b')))).toEqual({ name: 'item', params: { id: 'b' }, query: serverQuery(server) })
  })
})
