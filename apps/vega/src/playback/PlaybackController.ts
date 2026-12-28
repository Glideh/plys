import type {Catalog} from '../data/Catalog';
import {ClientError, toClientError} from '../data/errors';
import type {ItemDetail, ItemRef, PlaybackSelection, PlaybackSession, Version} from '../data/models';
import type {Engine, EngineEvents} from './engine';
import {seekPosition, sourcePosition} from './position';

const TICK_MS = 1000;
const REPORT_EVERY_TICKS = 10;
/** A stream that keeps failing shows its error after this many attempts in the window. */
const MAX_RECOVERIES = 3;
const RECOVERY_WINDOW_MS = 60_000;
const CLOSE_TIMEOUT_MS = 3000;

export interface PlaybackState {
  position: number;
  duration: number;
  /** Waiting for the server or for data. */
  loading: boolean;
  paused: boolean;
  ended: boolean;
  error: ClientError | null;
}

/** The version to play, with the tracks chosen on this or another device when the playback is resumed. */
export function playable(item: ItemDetail): {version: Version; selection: PlaybackSelection | null} | null {
  const versions = item.versions?.filter((version) => !version.error) ?? [];
  const saved = item.resumeSelection;
  const resumed = versions.find((version) => version.id === saved?.versionId);
  if (saved && resumed) {
    return {version: resumed, selection: saved};
  }
  return versions.length ? {version: versions[0], selection: null} : null;
}

/** Plays a title: opens the sessions of the server, follows the position and saves it. */
export class PlaybackController {
  state: PlaybackState;
  private engine: Engine | null = null;
  private session: PlaybackSession | null = null;
  private createEngine: ((events: EngineEvents) => Engine) | null = null;
  private operations: Promise<void> = Promise.resolve();
  /** The last stream asked for: a seek replaces the one being opened. */
  private request = 0;
  private closing: Promise<void> | null = null;
  private failures: number[] = [];
  private reported = -1;
  private ready = false;
  private ticks = 0;
  private readonly timer: ReturnType<typeof setInterval>;

  constructor(
    private readonly catalog: Catalog,
    private readonly ref: ItemRef,
    private readonly item: ItemDetail,
    position: number,
    private readonly onChange: (state: PlaybackState) => void,
  ) {
    const duration = playable(item)?.version.durationSeconds ?? 0;
    this.state = {position, duration, loading: true, paused: false, ended: false, error: null};
    this.timer = setInterval(() => this.tick(), TICK_MS);
  }

  /** There is a surface to draw on, and the app is on screen. */
  resume(createEngine: (events: EngineEvents) => Engine): void {
    if (this.closing || this.createEngine) {
      return;
    }
    this.createEngine = createEngine;
    if (!this.state.ended) {
      this.open(this.state.position);
    }
  }

  /** The surface is gone, or the app is hidden: frees the player and the session, and stays paused. */
  suspend(): Promise<void> {
    if (!this.createEngine) {
      return this.operations;
    }
    this.follow();
    this.createEngine = null;
    this.request++;
    this.engine?.pause();
    this.update({paused: true, loading: false});
    return this.run(() => this.release());
  }

  togglePause(): void {
    this.setPaused(!this.state.paused);
  }

  setPaused(paused: boolean): void {
    if (this.state.ended || this.state.error || this.state.paused === paused) {
      return;
    }
    this.follow();
    this.update({paused});
    if (paused) {
      this.engine?.pause();
      this.run(() => this.report());
    } else {
      this.engine?.play();
    }
  }

  /** Moves by `delta` seconds, from the position already asked for while a seek loads. */
  seek(delta: number): void {
    if (this.state.ended || this.state.error) {
      return;
    }
    this.follow();
    const position = seekPosition(this.state.position, delta, this.state.duration);
    if (this.ready && this.session && this.engine?.seek(position - this.session.start)) {
      this.update({position, loading: true});
    } else {
      // The stream only holds what follows its start, as the server produces it: ask for another one.
      this.open(position);
    }
  }

  retry(): void {
    this.failures = [];
    this.open(this.state.position);
  }

  /** Saves the position and frees everything. A server that does not answer does not keep the user waiting. */
  close(): Promise<void> {
    this.closing ??= (async () => {
      clearInterval(this.timer);
      const released = this.suspend();
      let timer: ReturnType<typeof setTimeout>;
      const timeout = new Promise<void>((resolve) => {
        timer = setTimeout(resolve, CLOSE_TIMEOUT_MS);
      });
      await Promise.race([released, timeout]).finally(() => clearTimeout(timer));
    })();
    return this.closing;
  }

  private open(position: number): void {
    const request = ++this.request;
    const current = () => request === this.request && !!this.createEngine;
    this.engine?.pause();
    this.ready = false;
    this.update({position, loading: true, ended: false, error: null});
    this.run(async () => {
      if (!current()) {
        return;
      }
      await this.release(false);
      try {
        const target = playable(this.item);
        if (!target) {
          throw new ClientError('notFound');
        }
        const session = await this.catalog.startPlayback(this.ref, target.version, target.selection, position);
        this.session = session;
        if (!current()) {
          await this.release(false);
          return;
        }
        this.update({duration: session.duration || this.state.duration});
        const engine = this.createEngine!(this.events(current));
        this.engine = engine;
        await engine.load({
          playlistUrl: this.catalog.mediaUrl(session.playlistUrl, this.ref.source),
          hasAudio: session.audioIndex != null,
          offset: Math.max(0, position - session.start),
          paused: this.state.paused,
        });
      } catch (error) {
        if (current()) {
          this.fail(error instanceof ClientError ? error : new ClientError('playback'));
        }
      }
    });
  }

  private events(current: () => boolean): EngineEvents {
    const guard = (action: () => void) => () => {
      if (current()) {
        action();
      }
    };
    return {
      onReady: guard(() => {
        this.ready = true;
        this.update({loading: false});
      }),
      onWaiting: guard(() => this.update({loading: true})),
      onEnded: guard(() => {
        const position = this.state.duration || this.state.position;
        this.update({ended: true, loading: false, position});
        this.run(() => this.report());
      }),
      onError: (recoverable) => {
        if (current()) {
          this.recover(recoverable);
        }
      },
    };
  }

  /** The server drops idle sessions, and connections break: opens the stream again where it stopped. */
  private recover(recoverable: boolean): void {
    this.follow();
    const now = Date.now();
    this.failures = [...this.failures.filter((time) => now - time < RECOVERY_WINDOW_MS), now];
    if (recoverable && this.failures.length <= MAX_RECOVERIES) {
      this.open(this.state.position);
    } else {
      this.fail(new ClientError('playback'));
    }
  }

  private fail(error: ClientError): void {
    this.engine?.pause();
    this.ready = false;
    this.update({error, loading: false});
  }

  private tick(): void {
    this.follow();
    if (++this.ticks % REPORT_EVERY_TICKS === 0 && this.ready && !this.state.paused && !this.state.ended) {
      this.run(() => this.report());
    }
  }

  /** Reads the position from the player. */
  private follow(): void {
    if (this.engine && this.session && this.ready && !this.state.ended) {
      const position = sourcePosition(this.session.start, this.engine.time(), this.state.duration);
      if (position !== this.state.position) {
        this.update({position});
      }
    }
  }

  private async report(): Promise<void> {
    const {position, duration} = this.state;
    if (duration <= 0 || position < 1 || Math.abs(position - this.reported) < 1) {
      return;
    }
    try {
      await this.catalog.saveProgress(this.ref, position, duration, playable(this.item)?.selection ?? null);
      this.reported = position;
    } catch (error) {
      // Tried again at the next report.
      console.warn('Progress not saved:', toClientError(error).failure);
    }
  }

  private async release(save = true): Promise<void> {
    const {engine, session} = this;
    this.engine = null;
    this.session = null;
    this.ready = false;
    if (engine) {
      await engine.unload().catch(() => console.warn('The player could not be released'));
    }
    if (session) {
      if (save) {
        await this.report();
      }
      // An unreachable server closes the session by itself after 5 minutes.
      await this.catalog.stopPlayback(this.ref, session.id).catch(() => {});
    }
  }

  private run(action: () => Promise<void>): Promise<void> {
    this.operations = this.operations.then(action);
    return this.operations;
  }

  private update(change: Partial<PlaybackState>): void {
    this.state = {...this.state, ...change};
    this.onChange(this.state);
  }
}
