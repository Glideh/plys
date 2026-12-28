import {StreamError, type StreamHttp} from './http';
import {parsePlaylist, streamType} from './playlist';

/** Seconds loaded ahead of the picture. */
const AHEAD = 30;
/** Seconds kept behind it, for short jumps back; the rest is dropped to free the memory of the device. */
const BEHIND = 30;
const DROP_STEP = 10;
/** Two ranges closer than this are played without a stop. */
const MAX_GAP = 0.5;
const MAX_RETRIES = 5;
const POLL_MS = 1000;
/** The server closes a session after 5 minutes without request, even when the video is only paused. */
const KEEP_ALIVE_MS = 60_000;

export type Range = [start: number, end: number];

/** Where the stream goes: the media buffer of the player. */
export interface Sink {
  open(type: string): Promise<void>;
  /** Resolves to false when the buffer is full. */
  append(data: ArrayBuffer): Promise<boolean>;
  remove(start: number, end: number): Promise<void>;
  buffered(): Range[];
  time(): number;
  /** The whole stream has been appended. */
  end(): void;
}

/** The buffered range around `time`, or null when nothing is loaded there. */
export function rangeAt(ranges: Range[], time: number): Range | null {
  let found: Range | null = null;
  for (const [start, end] of ranges) {
    if (found && start - found[1] <= MAX_GAP) {
      found = [found[0], end];
    } else if (time >= start - MAX_GAP && time <= end) {
      found = [start, end];
    }
  }
  return found;
}

/**
 * Loads a stream into the player until its end, or until `alive` is false. Rejects when a file stays out of reach: the
 * session is then to be opened again.
 */
export async function feed(
  playlistUrl: string,
  hasAudio: boolean,
  sink: Sink,
  http: StreamHttp,
  alive: () => boolean,
  sleep: (ms: number) => Promise<void>,
): Promise<void> {
  const base = playlistUrl.slice(0, playlistUrl.lastIndexOf('/') + 1);
  let lastRequest = Date.now();
  const load = async <T>(request: () => Promise<T>): Promise<T> => {
    for (let attempt = 0; ; attempt++) {
      try {
        const value = await request();
        lastRequest = Date.now();
        return value;
      } catch (error) {
        const lost = error instanceof StreamError && error.status === 404;
        if (lost || attempt >= MAX_RETRIES || !alive()) {
          throw error;
        }
        await sleep(Math.min(8000, 1000 * 2 ** attempt));
      }
    }
  };
  const playlist = async () => parsePlaylist(await load(() => http.text(playlistUrl)));
  const ahead = () => {
    const time = sink.time();
    return (rangeAt(sink.buffered(), time)?.[1] ?? time) - time;
  };
  const wait = async () => {
    await sleep(POLL_MS);
    if (alive() && Date.now() - lastRequest > KEEP_ALIVE_MS) {
      await playlist();
    }
  };
  const dropPlayed = async (behind: number) => {
    const until = sink.time() - behind;
    const start = sink.buffered()[0]?.[0] ?? 0;
    if (until - start > DROP_STEP) {
      await sink.remove(start, until);
    }
  };

  let opened = false;
  let next = 0;
  while (alive()) {
    const {init, segments, ended} = await playlist();
    if (!opened && init && alive()) {
      const data = await load(() => http.bytes(base + init));
      if (!alive()) {
        return;
      }
      await sink.open(streamType(data, hasAudio));
      await sink.append(data);
      opened = true;
    }
    while (opened && alive() && next < segments.length) {
      if (ahead() > AHEAD) {
        await wait();
        continue;
      }
      const data = await load(() => http.bytes(base + segments[next]));
      if (!alive()) {
        return;
      }
      await dropPlayed(BEHIND);
      while (alive() && !(await sink.append(data))) {
        // A heavy stream fills the buffer before `AHEAD`: make room as the video plays.
        await dropPlayed(0);
        await wait();
      }
      next++;
    }
    if (opened && ended && next >= segments.length) {
      if (alive()) {
        sink.end();
      }
      return;
    }
    if (alive()) {
      await sleep(POLL_MS);
    }
  }
}
