import type {ItemDetail, TitleCopy, Version} from '../data/models';

/** What the player gets without conversion. Nothing more is announced until it is tested on a Fire TV. */
export const CAPS = {videoCodecs: ['h264'], audioCodecs: ['aac'], hdr: false, maxHeight: 1080};

const inProgress = (item: ItemDetail) => (item.positionSeconds ?? 0) > 0 && !item.watched;

/** What was saved with the position of a title that is resumed. */
export const resumed = (item: ItemDetail) => (inProgress(item) ? item.resumeSelection : null);

/**
 * Whether the server should send the picture as it is. A guess from what the page knows: the server decides when the
 * playback starts, and converts the few files misjudged here (10-bit H.264, heights between two labels).
 */
export function playsDirectly({error, videoCodec, resolution, hdr}: Version): boolean {
  const codec = videoCodec?.replace('.', '').toLowerCase() ?? '';
  // "SD" has no height, and fits everywhere.
  const height = parseInt(resolution ?? '', 10) || 0;
  return !error && CAPS.videoCodecs.includes(codec) && (!hdr || CAPS.hdr) && height <= CAPS.maxHeight;
}

const readable = (item: ItemDetail) => item.versions?.filter((version) => !version.error) ?? [];

const size = (version: Version | null) => version?.size ?? 0;

const heaviest = (versions: Version[]): Version | null =>
  versions.reduce<Version | null>((best, version) => (best && size(best) >= size(version) ? best : version), null);

/**
 * The version to play, or null when none can be: the one being watched, otherwise the heaviest that needs no video
 * conversion, otherwise the heaviest.
 */
export function playable(item: ItemDetail): Version | null {
  const versions = readable(item);
  return (
    versions.find((version) => version.id === resumed(item)?.versionId) ??
    heaviest(versions.filter(playsDirectly)) ??
    heaviest(versions)
  );
}

/**
 * The copy a title opens on, among those of every server, the opened one first: the one being watched, otherwise the
 * one with the heaviest version that needs no video conversion, on the user's own server before the others, otherwise
 * the heaviest in the same order.
 */
export function defaultCopy(copies: TitleCopy[]): TitleCopy | null {
  const candidates = copies.filter(({item}) => readable(item).length);
  const own = candidates.filter(({ref}) => !ref.source?.serverUrl);
  const others = candidates.filter(({ref}) => ref.source?.serverUrl);
  const best = (list: TitleCopy[], usable: (version: Version) => boolean) => {
    const found = list
      .map((copy) => ({copy, version: heaviest(readable(copy.item).filter(usable))}))
      .filter(({version}) => version);
    return found.reduce((top, entry) => (size(top.version) >= size(entry.version) ? top : entry), found[0])?.copy;
  };
  return (
    candidates.find(({item}) => inProgress(item)) ??
    best(own, playsDirectly) ??
    best(others, playsDirectly) ??
    best(own, () => true) ??
    best(others, () => true) ??
    null
  );
}
