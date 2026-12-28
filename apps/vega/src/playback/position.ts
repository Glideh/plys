/** Position in the file, in seconds: a stream starts at `start`, and the player counts from there. */
export function sourcePosition(start: number, playerTime: number, duration: number): number {
  const played = Number.isFinite(playerTime) ? Math.max(0, playerTime) : 0;
  const position = Math.max(0, start + played);
  return duration > 0 ? Math.min(position, duration) : position;
}

/** Target of a jump of `delta` seconds, kept a second before the end so that it does not finish the video. */
export function seekPosition(position: number, delta: number, duration: number): number {
  const target = Math.max(0, position + delta);
  return duration > 0 ? Math.min(target, Math.max(0, duration - 1)) : target;
}
