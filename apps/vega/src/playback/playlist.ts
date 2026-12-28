export interface Playlist {
  /** The initialization segment, or null while the server has not written it. */
  init: string | null;
  segments: string[];
  /** The server has written the whole stream. */
  ended: boolean;
}

/** Reads the playlist of a Plys session: a single variant, one initialization segment, and segments only added at the end. */
export function parsePlaylist(text: string): Playlist {
  const lines = text.split('\n').map((line) => line.trim());
  return {
    init: /#EXT-X-MAP:.*?URI="([^"]+)"/.exec(text)?.[1] ?? null,
    segments: lines.filter((line) => line && !line.startsWith('#')),
    ended: lines.includes('#EXT-X-ENDLIST'),
  };
}

/**
 * The MIME type of the stream, with the H.264 profile and level written in the `avcC` box of the initialization segment.
 * A source without sound must not announce any: the player would wait for it.
 */
export function streamType(init: ArrayBuffer, hasAudio: boolean): string {
  const bytes = new Uint8Array(init);
  let video = 'avc1.640028';
  for (let i = 0; i + 8 <= bytes.length; i++) {
    // "avcC", the version of the box, then profile, constraints and level.
    if (bytes[i] === 0x61 && bytes[i + 1] === 0x76 && bytes[i + 2] === 0x63 && bytes[i + 3] === 0x43) {
      const hex = [...bytes.slice(i + 5, i + 8)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
      video = `avc1.${hex}`;
      break;
    }
  }
  return `video/mp4; codecs="${hasAudio ? `${video},mp4a.40.2` : video}"`;
}
