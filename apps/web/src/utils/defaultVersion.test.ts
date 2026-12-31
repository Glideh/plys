import { describe, expect, it } from 'vitest'
import { defaultChoice, defaultVersion, playsDirectly } from './defaultVersion'

const h264 = { videoCodecs: ['h264'], hdr: false, maxHeight: 1080 }
const all = { videoCodecs: ['h264', 'hevc', 'av1'], hdr: true, maxHeight: 0 }

const version = (id: string, videoCodec: string, resolution: string, size: number, more: { hdr?: boolean; error?: string } = {}) => ({ id, videoCodec, resolution, size, hdr: false, ...more })
const uhd = version('uhd', 'HEVC', '2160p', 20, { hdr: true })
const hd = version('hd', 'H.264', '1080p', 8)
const sd = version('sd', 'H.264', 'SD', 1)

const choice = (serverId: string, v: ReturnType<typeof version>, positionSeconds = 0, versionId = v.id) => ({
  server: { serverId },
  itemId: `item-${serverId}`,
  positionSeconds,
  resumeSelection: positionSeconds ? { versionId, audioIndex: null, subtitleIndex: null, externalSubtitleId: null } : null,
  version: v,
})

describe('playsDirectly', () => {
  it('compares the codec, the height and HDR with what the browser announces', () => {
    expect(playsDirectly(hd, h264)).toBe(true)
    expect(playsDirectly(sd, h264)).toBe(true)
    expect(playsDirectly(uhd, h264)).toBe(false)
    expect(playsDirectly(uhd, all)).toBe(true)
    expect(playsDirectly(uhd, { ...all, hdr: false })).toBe(false)
    expect(playsDirectly({ ...hd, resolution: '2160p' }, h264)).toBe(false)
    expect(playsDirectly({ ...hd, error: 'broken' }, h264)).toBe(false)
    expect(playsDirectly({ ...hd, videoCodec: undefined }, all)).toBe(false)
  })
})

describe('defaultVersion', () => {
  it('prefers the heaviest version that needs no conversion', () => {
    expect(defaultVersion([uhd, hd, sd], h264)?.id).toBe('hd')
    expect(defaultVersion([uhd, hd, sd], all)?.id).toBe('uhd')
  })
  it('falls back to the heaviest readable version', () => {
    expect(defaultVersion([{ ...uhd, error: 'broken' }, version('b', 'HEVC', '1080p', 4), version('c', 'HEVC', '720p', 2)], h264)?.id).toBe('b')
    expect(defaultVersion([{ ...hd, error: 'broken' }], h264)).toBeNull()
  })
})

describe('defaultChoice', () => {
  const pick = (choices: ReturnType<typeof choice>[], caps = h264) => {
    const picked = defaultChoice(choices, 'home', caps)
    return picked && `${picked.server.serverId}/${picked.version.id}`
  }

  it('takes the own server before the others, even for a smaller file', () => {
    expect(pick([choice('peer', hd), choice('home', sd)])).toBe('home/sd')
  })
  it('takes another server when only that one avoids a conversion', () => {
    expect(pick([choice('home', uhd), choice('peer', sd), choice('friend', hd)])).toBe('friend/hd')
  })
  it('takes the heaviest of the own server when everything is converted', () => {
    const hevc = version('hevc', 'HEVC', '1080p', 4)
    expect(pick([choice('peer', uhd), choice('home', hevc)])).toBe('home/hevc')
    expect(pick([choice('peer', uhd)])).toBe('peer/uhd')
  })
  it('goes on with what was being watched, on the opened copy first', () => {
    expect(pick([choice('home', hd), choice('peer', uhd, 60)])).toBe('peer/uhd')
    expect(pick([choice('peer', uhd, 60), choice('home', hd, 90)])).toBe('peer/uhd')
  })
  it('stays on the copy being watched when its version is gone', () => {
    expect(pick([choice('home', hd), choice('peer', uhd, 60, 'gone'), choice('peer', sd, 60, 'gone')])).toBe('peer/sd')
  })
  it('never picks an unreadable version when another can be read', () => {
    expect(pick([choice('home', { ...hd, error: 'broken' }), choice('peer', uhd)])).toBe('peer/uhd')
    expect(pick([choice('home', { ...hd, error: 'broken' })])).toBe('home/hd')
    expect(pick([])).toBeNull()
  })
})
