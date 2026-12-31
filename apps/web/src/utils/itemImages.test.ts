import { describe, expect, it } from 'vitest'
import type { ItemDetail } from '@/api/catalog'
import { withServerImages } from './itemImages'

const item = {
  title: 'Series',
  posterUrl: '/api/v1/images/tmdb/w500/poster.jpg',
  backdropUrl: '/api/v1/images/tmdb/w1280/backdrop.jpg',
  logoUrl: null,
  thumbUrl: '/api/v1/images/local/thumb.jpg',
  directorCredits: [{ name: 'Director', photoUrl: '/api/v1/images/tmdb/w185/director.jpg' }],
  cast: [{ name: 'Actor', photoUrl: '/api/v1/images/tmdb/w185/actor.jpg' }, { name: 'Unknown', photoUrl: null }],
  children: [{ id: 'season', posterUrl: '/api/v1/images/tmdb/w342/season.jpg', thumbUrl: '/api/v1/images/tmdb/w300/episode.jpg' }],
  collection: [{ id: 'other', posterUrl: 'https://other.test/poster.jpg' }],
} as unknown as ItemDetail

describe('withServerImages', () => {
  it('reads every image from the paired server holding the item', () => {
    const base = 'https://peer.test/api/v1/images'
    expect(withServerImages({ serverId: 'peer', serverName: 'Peer', baseUrl: 'https://peer.test' }, item)).toEqual({
      title: 'Series',
      posterUrl: `${base}/tmdb/w500/poster.jpg`,
      backdropUrl: `${base}/tmdb/w1280/backdrop.jpg`,
      logoUrl: null,
      thumbUrl: `${base}/local/thumb.jpg`,
      directorCredits: [{ name: 'Director', photoUrl: `${base}/tmdb/w185/director.jpg` }],
      cast: [{ name: 'Actor', photoUrl: `${base}/tmdb/w185/actor.jpg` }, { name: 'Unknown', photoUrl: null }],
      children: [{ id: 'season', posterUrl: `${base}/tmdb/w342/season.jpg`, thumbUrl: `${base}/tmdb/w300/episode.jpg` }],
      collection: [{ id: 'other', posterUrl: 'https://other.test/poster.jpg' }],
    })
  })

  it('leaves the items of this server unchanged', () => {
    expect(withServerImages(null, item)).toBe(item)
  })
})
