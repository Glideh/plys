import { afterEach, expect, it, vi } from 'vitest'
import { catalogApi } from './catalog'
import { api } from './client'

vi.mock('./client', () => ({ api: vi.fn() }))

afterEach(() => vi.resetAllMocks())

it.each(['fr-FR', undefined])('lists a TMDB saga in release order with metadata language %s', async (metadataLanguage) => {
  vi.mocked(api).mockResolvedValue({ items: [] })
  const controller = new AbortController()

  await catalogApi.tmdbCollection(8091, metadataLanguage, controller.signal)

  const [path, options] = vi.mocked(api).mock.calls[0]
  const url = new URL(path as string, 'http://plys')
  expect(url.pathname).toBe('/kinds/movies/items')
  expect(url.searchParams.get('sort')).toBe('release')
  expect(url.searchParams.get('preferMetadataLanguage')).toBe(metadataLanguage ?? null)
  expect(JSON.parse(url.searchParams.get('filters')!)).toEqual({ tmdbCollections: [8091] })
  expect(options).toEqual({ signal: controller.signal })
})

it.each([
  { kind: 'season', number: 'seasonNumber', numbers: [0, 1, 2, 10] },
  { kind: 'episode', number: 'episodeNumber', numbers: [1, 2, 10] },
])('preserves the server sequence for $kind children', async ({ kind, number, numbers }) => {
  const children = numbers.map((n, i) => ({
    id: `${kind}-${n}`,
    kind,
    title: ['Zulu', 'Zebra', 'Middle', 'Alpha'][i],
    [number]: n,
  }))
  vi.mocked(api).mockResolvedValue({ children })

  const detail = await catalogApi.get('parent')

  expect(api).toHaveBeenCalledWith('/items/parent')
  expect(detail.children).toEqual(children)
})
