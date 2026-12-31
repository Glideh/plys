import type { PlaybackSelection, Version } from '@/api/catalog'
import type { ClientCaps } from '@/api/playback'

type VideoCaps = Pick<ClientCaps, 'videoCodecs' | 'hdr' | 'maxHeight'>
type VersionInfo = Pick<Version, 'id' | 'size' | 'hdr' | 'videoCodec' | 'resolution' | 'error'>

/** A version of one copy of a title, with the progress of that copy. */
interface Choice {
  server: { serverId: string }
  itemId: string
  positionSeconds: number
  resumeSelection?: PlaybackSelection | null
  version: VersionInfo
}

/**
 * Whether the server should send the picture as it is. A guess from what the page knows: the server decides when the
 * playback starts, and converts the few files misjudged here (10-bit H.264, heights between two labels).
 */
export function playsDirectly(version: VersionInfo, caps: VideoCaps): boolean {
  const codec = version.videoCodec?.replace('.', '').toLowerCase() ?? ''
  // "SD" has no height, and fits everywhere.
  const height = parseInt(version.resolution ?? '') || 0
  return !version.error && caps.videoCodecs.includes(codec) && (!version.hdr || caps.hdr) && (!caps.maxHeight || height <= caps.maxHeight)
}

function heaviest<T>(list: T[], versionOf: (entry: T) => VersionInfo): T | undefined {
  return list.reduce<T | undefined>((best, entry) => (best && versionOf(best).size >= versionOf(entry).size ? best : entry), undefined)
}

/** The version to play when none was picked: the heaviest that needs no video conversion, otherwise the heaviest. */
export function defaultVersion<V extends VersionInfo>(versions: V[], caps: VideoCaps): V | null {
  const readable = versions.filter((v) => !v.error)
  const self = (v: V) => v
  return heaviest(readable.filter((v) => playsDirectly(v, caps)), self) ?? heaviest(readable, self) ?? null
}

/**
 * The version a page opens with, among the copies of every server, the opened one first: what was being watched,
 * otherwise the heaviest that needs no video conversion, on the user's own server before the others, otherwise the
 * heaviest in the same order.
 */
export function defaultChoice<C extends Choice>(choices: C[], localServerId: string, caps: VideoCaps): C | null {
  const versionOf = (c: C) => c.version
  const readable = choices.filter((c) => !c.version.error)
  const best = (list: C[]) => heaviest(list.filter((c) => playsDirectly(c.version, caps)), versionOf)
  const started = readable.find((c) => c.positionSeconds > 0)
  if (started) {
    const copy = readable.filter((c) => c.itemId === started.itemId)
    return copy.find((c) => c.version.id === c.resumeSelection?.versionId) ?? best(copy) ?? heaviest(copy, versionOf) ?? started
  }
  const own = readable.filter((c) => c.server.serverId === localServerId)
  const others = readable.filter((c) => c.server.serverId !== localServerId)
  return best(own) ?? best(others) ?? heaviest(own, versionOf) ?? heaviest(others, versionOf) ?? choices[0] ?? null
}
