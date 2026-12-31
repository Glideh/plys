import { afterEach, describe, expect, it } from 'vitest'
import type { ItemCard } from '@/api/catalog'
import { localServerId, serverQuery } from '@/api/federation'
import type { HomeItem } from '@/api/progress'
import { homeItemRoute, homeWatchRoute, itemRoute, remotePrimary } from './itemCard'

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

  it('opens and resumes a home item on the server holding it', () => {
    localServerId.value = 'here'
    const home = (serverId: string, positionSeconds: number) => ({ id: 'e', positionSeconds, source: source(serverId, 'e') }) as unknown as HomeItem
    const peer = { server: 'peer', serverName: 'peer', serverUrl: 'https://peer.test' }
    expect(homeItemRoute(home('peer', 0))).toEqual({ name: 'item', params: { id: 'e' }, query: peer })
    expect(homeWatchRoute(home('peer', 61.8), true)).toEqual({ name: 'watch', params: { id: 'e' }, query: { ...peer, t: 61 } })
    expect(homeWatchRoute(home('peer', 0), false)).toEqual({ name: 'watch', params: { id: 'e' }, query: peer })
    expect(homeItemRoute(home('here', 0))).toEqual({ name: 'item', params: { id: 'e' }, query: {} })
    expect(homeWatchRoute(home('here', 61.8), true)).toEqual({ name: 'watch', params: { id: 'e' }, query: { t: 61 } })
  })
})
