/** A stream of the server, as the player sees it: its clock starts at zero. */
export interface Stream {
  playlistUrl: string;
  hasAudio: boolean;
  /** Seconds between the start of the stream and the position to play. */
  offset: number;
  paused: boolean;
}

export interface EngineEvents {
  /** The picture moves, or is ready to when paused. */
  onReady(): void;
  /** The player waits for data. */
  onWaiting(): void;
  onEnded(): void;
  /** `recoverable` when opening the stream again may help. */
  onError(recoverable: boolean): void;
}

/** What plays a stream. An engine plays one stream only. */
export interface Engine {
  load(stream: Stream): Promise<void>;
  unload(): Promise<void>;
  play(): void;
  pause(): void;
  time(): number;
  /** Seconds loaded after the position. */
  ahead(): number;
  /** Moves inside the loaded part of the stream; false when `time` is outside. */
  seek(time: number): boolean;
}
