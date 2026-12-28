import {MediaSource, VideoPlayer, type SourceBuffer} from '@amazon-devices/react-native-w3cmedia';
import type {Engine, EngineEvents, Stream} from './engine';
import {feed, rangeAt, type Range, type Sink} from './feed';
import {streamHttp} from './http';

/** `MEDIA_ERR_DECODE` and `MEDIA_ERR_SRC_NOT_SUPPORTED`: the same stream would fail again. */
const FATAL_CODES = [3, 4];

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/**
 * Plays a stream with the media player of Vega. The stream goes through Media Source Extensions: given its address, the
 * player takes the growing playlist for a live channel, starts 30 seconds late and ignores seeks.
 */
export class VegaEngine implements Engine {
  private player: VideoPlayer | null = null;
  private alive = true;
  private buffer: SourceBuffer | null = null;
  /** Position asked from the player until it gets there: its clock still tells the old one. */
  private target: number | null = null;
  private started = false;
  private paused = false;

  constructor(private readonly surface: string, private readonly events: EngineEvents) {}

  async load({playlistUrl, hasAudio, offset, paused}: Stream): Promise<void> {
    this.paused = paused;
    this.target = offset;
    const player = new VideoPlayer();
    await player.initialize();
    this.player = player;
    player.setSurfaceHandle(this.surface);
    player.autoplay = false;
    const on = (type: string, listener: () => void) =>
      player.addEventListener(type, () => {
        if (this.alive) {
          listener();
        }
      });
    on('seeked', () => {
      this.target = null;
      this.events.onReady();
    });
    on('playing', () => this.events.onReady());
    on('waiting', () => this.events.onWaiting());
    on('ended', () => this.events.onEnded());
    on('error', () => this.events.onError(!FATAL_CODES.includes(player.error?.code)));
    feed(playlistUrl, hasAudio, this.sink(player), streamHttp, () => this.alive, sleep).catch((error) => {
      if (this.alive) {
        console.warn('Stream loading failed:', error instanceof Error ? error.message : 'unknown error');
        this.events.onError(true);
      }
    });
  }

  async unload(): Promise<void> {
    const player = this.player;
    this.alive = false;
    this.player = null;
    this.buffer = null;
    if (player) {
      if (this.started && this.paused) {
        // A paused decoder takes a second to stop, a playing one a tenth.
        player.volume = 0;
        player.play().catch(() => {});
      }
      player.clearSurfaceHandle(this.surface);
      await player.deinitialize();
    }
  }

  play(): void {
    this.paused = false;
    if (this.started) {
      this.player?.play().catch(() => this.events.onError(true));
    }
  }

  pause(): void {
    this.paused = true;
    this.player?.pause();
  }

  time(): number {
    return this.target ?? this.player?.currentTime ?? 0;
  }

  ahead(): number {
    const time = this.time();
    return (rangeAt(this.ranges(), time)?.[1] ?? time) - time;
  }

  seek(time: number): boolean {
    if (!this.player || !this.started || !rangeAt(this.ranges(), time)) {
      return false;
    }
    this.target = time;
    this.player.currentTime = time;
    return true;
  }

  private ranges(): Range[] {
    const buffered = this.alive ? this.buffer?.buffered : null;
    return Array.from({length: buffered?.length ?? 0}, (_, i) => [buffered!.start(i), buffered!.end(i)]);
  }

  /** Starts as soon as the position to play is loaded: the stream starts at the key frame before it. */
  private start(player: VideoPlayer): void {
    const offset = this.target ?? 0;
    if (this.started || !rangeAt(this.ranges(), offset + 0.1)) {
      return;
    }
    this.started = true;
    if (offset > 0) {
      player.currentTime = offset;
    } else {
      this.target = null;
      this.events.onReady();
    }
    if (!this.paused) {
      this.play();
    }
  }

  private sink(player: VideoPlayer): Sink {
    const updated = (action: (buffer: SourceBuffer) => void) =>
      new Promise<void>((resolve, reject) => {
        const buffer = this.buffer;
        if (!buffer) {
          resolve();
          return;
        }
        const done = () => {
          buffer.removeEventListener('updateend', done);
          resolve();
        };
        buffer.addEventListener('updateend', done);
        try {
          action(buffer);
        } catch (error) {
          buffer.removeEventListener('updateend', done);
          reject(error);
        }
      });
    let source: MediaSource;
    return {
      open: async (type) => {
        source = new MediaSource();
        const opened = new Promise<void>((resolve) => source.addEventListener('sourceopen', () => resolve()));
        // The polyfills of the media library add this method, without typing it.
        player.src = (URL as unknown as {createObjectURL(source: MediaSource): string}).createObjectURL(source);
        await opened;
        if (this.alive) {
          this.buffer = source.addSourceBuffer(type);
        }
      },
      append: async (data) => {
        try {
          await updated((buffer) => buffer.appendBuffer(data));
        } catch (error) {
          if (error instanceof Error && /quota/i.test(`${error.name} ${error.message}`)) {
            return false;
          }
          throw error;
        }
        if (this.alive) {
          this.start(player);
        }
        return true;
      },
      remove: (start, end) => updated((buffer) => buffer.remove(start, end)),
      buffered: () => this.ranges(),
      time: () => this.time(),
      end: () => {
        source.endOfStream();
        const last = this.ranges().pop();
        if (!this.started && last) {
          // The picture may stop a little before the duration of the file: plays the last second instead of waiting.
          this.target = Math.max(last[0], last[1] - 1);
          this.start(player);
        }
      },
    };
  }
}
