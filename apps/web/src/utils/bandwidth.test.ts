import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  autoStartLimit,
  BandwidthMeter,
  formatBitrate,
  limitAfterStall,
  limitFor,
  loadAutoState,
  loadBandwidthChoice,
  maxBitrateFor,
  saveAutoState,
  saveBandwidthChoice,
  StreamBitrateMeter,
} from './bandwidth'

describe('bandwidth', () => {
  beforeEach(() => {
    const store = new Map<string, string>()
    vi.stubGlobal('localStorage', {
      getItem: (key: string) => store.get(key) ?? null,
      setItem: (key: string, value: string) => store.set(key, value),
    })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('falls back to auto without storage', () => {
    vi.unstubAllGlobals()
    expect(() => saveBandwidthChoice(4_000_000)).not.toThrow()
    expect(loadBandwidthChoice()).toBe('auto')
    expect(loadAutoState()).toEqual({ estimate: 0, limit: 0 })
  })

  it('remembers the choice and falls back to auto', () => {
    expect(loadBandwidthChoice()).toBe('auto')
    saveBandwidthChoice(4_000_000)
    expect(loadBandwidthChoice()).toBe(4_000_000)
    saveBandwidthChoice(0)
    expect(loadBandwidthChoice()).toBe(0)
    localStorage.setItem('plys.bandwidth', '1234')
    expect(loadBandwidthChoice()).toBe('auto')
  })

  it('remembers the auto state', () => {
    expect(loadAutoState()).toEqual({ estimate: 0, limit: 0 })
    saveAutoState({ estimate: 5_000_000, limit: 3_000_000 })
    expect(loadAutoState()).toEqual({ estimate: 5_000_000, limit: 3_000_000 })
  })

  it('derives limits from the detected bandwidth', () => {
    expect(limitFor(10_000_000)).toBe(7_500_000)
    expect(limitFor(200_000)).toBe(500_000)
    expect(limitFor(100_000_000)).toBe(0)
  })

  it('starts auto sessions without limit until a stall, then follows the bandwidth', () => {
    expect(autoStartLimit({ estimate: 3_000_000, limit: 0 })).toBe(0)
    expect(autoStartLimit({ estimate: 3_000_000, limit: 2_000_000 })).toBe(2_300_000)
    expect(autoStartLimit({ estimate: 20_000_000, limit: 2_000_000 })).toBe(15_000_000)
    expect(autoStartLimit({ estimate: 0, limit: 2_000_000 })).toBe(2_000_000)
    expect(maxBitrateFor(8_000_000, { estimate: 1, limit: 1 })).toBe(8_000_000)
    expect(maxBitrateFor(0, { estimate: 1_000_000, limit: 1_000_000 })).toBe(0)
  })

  it('lowers the quality only when the stream is heavier than the bandwidth', () => {
    expect(limitAfterStall(4_000_000, 10_000_000, 0)).toBe(3_000_000)
    expect(limitAfterStall(20_000_000, 10_000_000, 0)).toBeNull()
    expect(limitAfterStall(0, 10_000_000, 0)).toBeNull()
    expect(limitAfterStall(4_000_000, 0, 0)).toBeNull()
    expect(limitAfterStall(4_000_000, 10_000_000, 3_000_000)).toBeNull()
    expect(limitAfterStall(2_000_000, 3_000_000, 3_000_000)).toBe(1_500_000)
  })

  it('measures the bandwidth and trusts the lower average', () => {
    const meter = new BandwidthMeter()
    meter.add(1_000_000, 1000)
    expect(meter.estimate).toBe(0)
    meter.add(1_000_000, 1000)
    expect(meter.estimate).toBe(8_000_000)
    meter.add(1_000_000, 4000)
    expect(meter.estimate).toBeLessThan(8_000_000)
    meter.add(100, 1)
    expect(meter.samples).toBe(3)
  })

  it('measures the stream bitrate from its segments', () => {
    const meter = new StreamBitrateMeter()
    expect(meter.bitrate).toBe(0)
    meter.add(2_000_000, 4)
    meter.add(1_000_000, 4)
    expect(meter.bitrate).toBe(3_000_000)
    meter.reset()
    expect(meter.bitrate).toBe(0)
  })

  it('formats bitrates', () => {
    expect(formatBitrate(8_500_000, 'en')).toBe('8.5 Mb/s')
    expect(formatBitrate(12_300_000, 'en')).toBe('12 Mb/s')
    expect(formatBitrate(850_000, 'en')).toBe('850 kb/s')
  })
})
