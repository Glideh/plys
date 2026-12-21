import { beforeEach, describe, expect, it, vi } from 'vitest'

const serverApi = vi.fn()
vi.mock('./federation', async (original) => ({
  ...(await original<typeof import('./federation')>()),
  serverApi: (...args: unknown[]) => serverApi(...args),
}))

const { downloadLink } = await import('./downloads')

describe('downloadLink', () => {
  beforeEach(() => serverApi.mockReset())

  it('keeps the relative link of this server', async () => {
    serverApi.mockResolvedValue({ url: '/api/v1/downloads/abc', expiresAt: '' })
    await expect(downloadLink(null, 'v1')).resolves.toBe('/api/v1/downloads/abc')
    expect(serverApi).toHaveBeenCalledWith(null, '/downloads', { method: 'POST', body: { versionId: 'v1' } })
  })

  it('points to the paired server holding the version', async () => {
    serverApi.mockResolvedValue({ url: '/api/v1/downloads/abc', expiresAt: '' })
    const peer = { serverId: 'p', serverName: 'Peer', baseUrl: 'https://peer.example' }
    await expect(downloadLink(peer, 'v1')).resolves.toBe('https://peer.example/api/v1/downloads/abc')
  })
})
