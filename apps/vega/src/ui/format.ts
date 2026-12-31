import type {ItemCard, Version} from '../data/models';
import {fill, t} from '../i18n';

/** "1 h 05" or "42 min". */
export function durationLabel(seconds: number): string {
  const minutes = Math.max(1, Math.round(seconds / 60));
  return minutes >= 60 ? `${Math.floor(minutes / 60)} h ${String(minutes % 60).padStart(2, '0')}` : `${minutes} min`;
}

/** "1:02:03" or "2:03". */
export function clock(seconds: number): string {
  const value = Math.max(0, Math.floor(seconds));
  const rest = String(value % 60).padStart(2, '0');
  const minutes = Math.floor(value / 60) % 60;
  return value >= 3600
    ? `${Math.floor(value / 3600)}:${String(minutes).padStart(2, '0')}:${rest}`
    : `${minutes}:${rest}`;
}

/** "18.4 GB" or "700 MB", in decimal units like the other apps. */
export function sizeLabel(bytes: number): string {
  return bytes >= 1e9
    ? fill(t.gigabytes, {size: String(Math.round(bytes / 1e8) / 10).replace('.', t.decimalMark)})
    : fill(t.megabytes, {size: Math.max(1, Math.round(bytes / 1e6))});
}

/** "Home · 1080p · H264 · 8 GB": the server holding the version comes first. A series has no version of its own. */
export function versionLabel(serverName: string, version: Version | null): string {
  return [serverName, version?.label, version?.size ? sizeLabel(version.size) : null].filter(Boolean).join(' · ');
}

export function episodeCode(season?: number | null, episode?: number | null): string | null {
  if (episode == null) {
    return null;
  }
  return season == null ? `E${episode}` : `S${season} · E${episode}`;
}

interface Named {
  kind: string;
  title: string;
  seasonNumber?: number | null;
  episodeNumber?: number | null;
}

/** Seasons and episodes without metadata have no title: show their number instead. */
export function itemTitle({kind, title, seasonNumber, episodeNumber}: Named): string {
  if (title.trim()) {
    return title;
  }
  if (kind === 'season' && seasonNumber != null) {
    return fill(t.season, {number: seasonNumber});
  }
  return kind === 'episode' && episodeNumber != null ? fill(t.episode, {number: episodeNumber}) : '';
}

/** Names the paired servers left out of an answer, or null when it is complete. */
export function partialLabel(answer: {unavailableServers?: number; unavailableServerNames?: string[]}): string | null {
  if (!answer.unavailableServers) {
    return null;
  }
  return answer.unavailableServerNames?.length
    ? fill(t.partialNamed, {names: answer.unavailableServerNames.join(', ')})
    : fill(t.partial, {count: answer.unavailableServers});
}

/** Home videos have a 16:9 thumbnail, other titles a 2:3 poster. */
export const isLandscape = (card: ItemCard) => card.kind === 'video';
