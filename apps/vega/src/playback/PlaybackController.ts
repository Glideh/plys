import type {Catalog} from '../data/Catalog';
import {ClientError, toClientError} from '../data/errors';
import type {ItemDetail, ItemRef, PlaybackSelection, PlaybackSession, TrackRules, Version} from '../data/models';
import {uiLanguage} from '../i18n';
import type {Engine, EngineEvents} from './engine';
import {streamHttp, type StreamHttp} from './http';
import {seekPosition, sourcePosition} from './position';
import {cuesAt, loadSubtitles, type Cue} from './subtitles';
import {playable} from './defaultVersion';
import {audioRule, initialSelection, pickAudio, sameSubtitles, subtitleRule} from './tracks';

const TICK_MS = 1000;
const SUBTITLE_TICK_MS = 100;
const REPORT_EVERY_TICKS = 10;
/** A stream that keeps failing shows its error after this many attempts in the window. */
const MAX_RECOVERIES = 3;
const RECOVERY_WINDOW_MS = 60_000;
/** The player of Vega sometimes stops for good with the next pictures loaded: it is then replaced. */
const STALL_TICKS = 10;
const STALL_AHEAD = 2;
const CLOSE_TIMEOUT_MS = 3000;

export interface PlaybackState {
  position: number;
  duration: number;
  /** Waiting for the server or for data. */
  loading: boolean;
  paused: boolean;
  ended: boolean;
  error: ClientError | null;
  /** The tracks chosen; null when no version of the title can be played. */
  selection: PlaybackSelection | null;
  /** The subtitles to show now. */
  cues: Cue[];
  subtitlesFailed: boolean;
}

const sleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/** Plays a title: opens the sessions of the server, follows the position and saves it. */
export class PlaybackController {
  state: PlaybackState;
  readonly version: Version | null;
  private engine: Engine | null = null;
  private session: PlaybackSession | null = null;
  /** The tracks of the session: the subtitles may have been turned off since. */
  private served: PlaybackSelection | null = null;
  private cues: Cue[] = [];
  private createEngine: ((events: EngineEvents) => Engine) | null = null;
  private operations: Promise<void> = Promise.resolve();
  /** The last stream asked for: a seek replaces the one being opened. */
  private request = 0;
  private closing: Promise<void> | null = null;
  private failures: number[] = [];
  private reported = -1;
  private ready = false;
  private ticks = 0;
  private stalledTicks = 0;
  private lastTime = 0;
  private readonly timers: ReturnType<typeof setInterval>[];

  constructor(
    private readonly catalog: Catalog,
    private readonly ref: ItemRef,
    private readonly item: ItemDetail,
    position: number,
    /** The version and the tracks picked by the user, instead of the usual ones. */
    picked: PlaybackSelection | null,
    private readonly onChange: (state: PlaybackState) => void,
    private readonly http: StreamHttp = streamHttp,
  ) {
    const chosen = item.versions?.find((version) => version.id === picked?.versionId && !version.error);
    this.version = chosen ?? playable(item);
    this.state = {
      position,
      duration: this.version?.durationSeconds ?? 0,
      loading: true,
      paused: false,
      ended: false,
      error: null,
      selection: chosen
        ? picked
        : this.version && initialSelection(item, this.version, catalog.trackPreferences, uiLanguage),
      cues: [],
      subtitlesFailed: false,
    };
    this.timers = [setInterval(() => this.tick(), TICK_MS), setInterval(() => this.showSubtitles(), SUBTITLE_TICK_MS)];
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

  /** Plays another audio track, with the subtitles that the user wants with its language. */
  selectAudio(index: number): void {
    const {selection} = this.state;
    if (this.version && selection && selection.audioIndex !== index) {
      const rules = this.catalog.trackPreferences;
      this.learn(audioRule(this.item, this.version, index));
      this.select(pickAudio(selection, index, this.version, rules, uiLanguage));
    }
  }

  /** Shows a subtitle track of the file or a downloaded one; both null turns the subtitles off. */
  selectSubtitles(tracks: Pick<PlaybackSelection, 'subtitleIndex' | 'externalSubtitleId'>): void {
    const {selection} = this.state;
    const next = selection && {...selection, ...tracks};
    if (this.version && next && !sameSubtitles(selection, next)) {
      this.learn(subtitleRule(this.version, next));
      this.select(next);
    }
  }

  retry(): void {
    this.failures = [];
    this.open(this.state.position);
  }

  /** Saves the position and frees everything. A server that does not answer does not keep the user waiting. */
  close(): Promise<void> {
    this.closing ??= (async () => {
      this.timers.forEach(clearInterval);
      const released = this.suspend();
      let timer: ReturnType<typeof setTimeout>;
      const timeout = new Promise<void>((resolve) => {
        timer = setTimeout(resolve, CLOSE_TIMEOUT_MS);
      });
      await Promise.race([released, timeout]).finally(() => clearTimeout(timer));
    })();
    return this.closing;
  }

  private select(selection: PlaybackSelection): void {
    this.follow();
    const {served, session} = this;
    this.reported = -1;
    this.update({selection, subtitlesFailed: false});
    const off = selection.subtitleIndex === null && selection.externalSubtitleId === null;
    if (
      session &&
      served?.audioIndex === selection.audioIndex &&
      !session.burnedSubtitle &&
      (off || sameSubtitles(served, selection))
    ) {
      this.showSubtitles();
      this.run(() => this.report());
    } else {
      this.open(this.state.position);
    }
  }

  private learn(rules: TrackRules | null): void {
    if (rules) {
      this.catalog
        .learnTracks(rules)
        .catch((error) => console.warn('Track choice not learnt:', toClientError(error).failure));
    }
  }

  private open(position: number): void {
    const request = ++this.request;
    const current = () => request === this.request && !!this.createEngine;
    this.engine?.pause();
    this.ready = false;
    this.cues = [];
    this.update({position, loading: true, ended: false, error: null, cues: [], subtitlesFailed: false});
    this.run(async () => {
      if (!current()) {
        return;
      }
      await this.release(false);
      try {
        const {selection} = this.state;
        if (!selection) {
          throw new ClientError('notFound');
        }
        const session = await this.catalog.startPlayback(this.ref, selection, position);
        this.session = session;
        this.served = selection;
        if (!current()) {
          await this.release(false);
          return;
        }
        this.update({duration: session.duration || this.state.duration});
        this.followSubtitles(session, current);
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

  private followSubtitles({subtitleUrl}: PlaybackSession, current: () => boolean): void {
    if (!subtitleUrl) {
      return;
    }
    const onCues = (cues: Cue[]) => {
      this.cues = cues;
    };
    loadSubtitles(this.catalog.mediaUrl(subtitleUrl, this.ref.source), onCues, this.http, current, sleep).catch(() => {
      if (current()) {
        this.update({subtitlesFailed: true});
      }
    });
  }

  /** The times of the subtitles are those of the player: both start with the stream. */
  private showSubtitles(): void {
    const {selection, cues} = this.state;
    const wanted = !!this.engine && !!this.served && !!selection && sameSubtitles(this.served, selection);
    const now = wanted ? cuesAt(this.cues, this.engine!.time()) : [];
    // The file is read again while it grows: compare what is shown, not the objects.
    if (now.length !== cues.length || now.some((cue, index) => cue.start !== cues[index].start)) {
      this.update({cues: now});
    }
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
    this.watchStall();
    if (++this.ticks % REPORT_EVERY_TICKS === 0 && this.ready && !this.state.paused && !this.state.ended) {
      this.run(() => this.report());
    }
  }

  private watchStall(): void {
    const {engine} = this;
    const time = engine?.time() ?? 0;
    const {paused, ended, error} = this.state;
    const stalled = !!engine && !paused && !ended && !error && time === this.lastTime && engine.ahead() > STALL_AHEAD;
    this.stalledTicks = stalled ? this.stalledTicks + 1 : 0;
    this.lastTime = time;
    if (this.stalledTicks >= STALL_TICKS) {
      this.stalledTicks = 0;
      console.warn('The player has stopped: opening the stream again');
      this.recover(true);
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
    const {position, duration, selection} = this.state;
    if (!selection || duration <= 0 || position < 1 || Math.abs(position - this.reported) < 1) {
      return;
    }
    try {
      await this.catalog.saveProgress(this.ref, position, duration, selection);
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
    this.served = null;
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
