/**
 * Bandwidth handling of the player. The user picks a limit, or lets the player adapt ("auto"): the
 * throughput of the downloaded segments gives the available bandwidth, and when playback stalls on a stream
 * heavier than it, the stream restarts within the detected bandwidth.
 */

/** 'auto' adapts to the detected bandwidth; 0 plays the original quality; otherwise a limit in bits per second. */
export type BandwidthChoice = 'auto' | number

export const BANDWIDTH_LIMITS = [0, 20_000_000, 12_000_000, 8_000_000, 4_000_000, 2_000_000, 1_000_000] as const

const CHOICE_KEY = 'plys.bandwidth'
const AUTO_KEY = 'plys.bandwidthAuto'

/** Share of the detected bandwidth given to the stream, leaving room for its peaks. */
export const AUTO_HEADROOM = 0.75
/** A limit above this is no limit: the server copies such files anyway. */
const AUTO_CEILING = 60_000_000
/** Below this, the server would only keep its minimal picture. */
const AUTO_FLOOR = 500_000

export function loadBandwidthChoice(): BandwidthChoice {
  try {
    const raw = localStorage.getItem(CHOICE_KEY)
    if (raw === null || raw === 'auto') return 'auto'
    const n = Number(raw)
    return (BANDWIDTH_LIMITS as readonly number[]).includes(n) ? n : 'auto'
  } catch {
    return 'auto'
  }
}

export function saveBandwidthChoice(choice: BandwidthChoice) {
  try {
    localStorage.setItem(CHOICE_KEY, String(choice))
  } catch {
    // Not remembered: the next playback starts in auto.
  }
}

/** What auto mode remembers on this device: the last detected bandwidth and the limit it settled on. */
export interface AutoState {
  estimate: number
  limit: number
}

export function loadAutoState(): AutoState {
  try {
    const raw = JSON.parse(localStorage.getItem(AUTO_KEY) ?? 'null') as Partial<AutoState> | null
    const estimate = Number(raw?.estimate)
    const limit = Number(raw?.limit)
    return { estimate: estimate > 0 ? estimate : 0, limit: limit > 0 ? limit : 0 }
  } catch {
    return { estimate: 0, limit: 0 }
  }
}

export function saveAutoState(state: AutoState) {
  try {
    localStorage.setItem(AUTO_KEY, JSON.stringify(state))
  } catch {
    // Not remembered: auto mode starts again without limit.
  }
}

/** The limit fitting a detected bandwidth, 0 when it is high enough for any file. */
export function limitFor(estimate: number): number {
  const limit = Math.round((estimate * AUTO_HEADROOM) / 100_000) * 100_000
  if (limit >= AUTO_CEILING) return 0
  return Math.max(limit, AUTO_FLOOR)
}

/**
 * The limit an auto session starts with. Without a stall on this device, none. Once limited, the limit
 * follows the bandwidth detected since, so it rises again when the connection gets better.
 */
export function autoStartLimit(state: AutoState): number {
  if (!state.limit) return 0
  return state.estimate ? limitFor(Math.max(state.estimate, state.limit / AUTO_HEADROOM)) : state.limit
}

/** The limit sent to the server for a choice. */
export function maxBitrateFor(choice: BandwidthChoice, state: AutoState): number {
  return choice === 'auto' ? autoStartLimit(state) : choice
}

/**
 * After a stall in auto mode: the new limit when the stream is heavier than the detected bandwidth, or null
 * when the stall has another cause (seek, slow transcoding) and lowering the quality would not help.
 */
export function limitAfterStall(estimate: number, streamBitrate: number, currentLimit: number): number | null {
  if (!estimate || !streamBitrate || estimate >= streamBitrate * 1.1) return null
  const limit = limitFor(estimate)
  if (!limit) return null
  // A stream already at the lowest limits cannot be helped either.
  if (currentLimit && limit >= currentLimit) return null
  return limit
}

/**
 * Throughput of the downloads, in bits per second. Like hls.js, it keeps a fast and a slow average and
 * trusts the lower one, so a drop is seen at once and a single fast download does not hide it.
 */
export class BandwidthMeter {
  private fast = 0
  private slow = 0
  samples = 0

  /** Adds a download of `bytes` received in `ms` milliseconds, counted from its first byte. */
  add(bytes: number, ms: number) {
    // Tiny or instant downloads say more about latency than about bandwidth.
    if (bytes < 16_000 || ms <= 0) return
    const bps = (bytes * 8 * 1000) / ms
    const fastAlpha = 0.5
    const slowAlpha = 0.85
    this.fast = this.samples ? fastAlpha * this.fast + (1 - fastAlpha) * bps : bps
    this.slow = this.samples ? slowAlpha * this.slow + (1 - slowAlpha) * bps : bps
    this.samples++
  }

  /** 0 until enough downloads were measured. */
  get estimate(): number {
    return this.samples >= 2 ? Math.min(this.fast, this.slow) : 0
  }
}

/** Bitrate of the stream being played, from the size and duration of its latest segments. */
export class StreamBitrateMeter {
  private segments: { bytes: number; seconds: number }[] = []

  add(bytes: number, seconds: number) {
    if (bytes <= 0 || seconds <= 0) return
    this.segments.push({ bytes, seconds })
    if (this.segments.length > 8) this.segments.shift()
  }

  reset() {
    this.segments = []
  }

  get bitrate(): number {
    const seconds = this.segments.reduce((sum, s) => sum + s.seconds, 0)
    if (seconds <= 0) return 0
    return (this.segments.reduce((sum, s) => sum + s.bytes, 0) * 8) / seconds
  }
}

/** "8.5 Mb/s", "850 kb/s". */
export function formatBitrate(bps: number, locale: string): string {
  if (bps >= 1_000_000) {
    const mbps = bps / 1_000_000
    return `${new Intl.NumberFormat(locale, { maximumFractionDigits: mbps < 10 ? 1 : 0 }).format(mbps)} Mb/s`
  }
  return `${new Intl.NumberFormat(locale, { maximumFractionDigits: 0 }).format(bps / 1000)} kb/s`
}
