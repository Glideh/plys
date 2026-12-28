import {StreamError, type StreamHttp} from './http';

export interface Run {
  text: string;
  italic: boolean;
}

/** A subtitle, with its times in the stream, in seconds. */
export interface Cue {
  start: number;
  end: number;
  runs: Run[];
}

const TIMING = /^(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{3})$/;
const ENTITIES: Record<string, string> = {amp: '&', lt: '<', gt: '>', nbsp: ' ', lrm: '', rlm: ''};
/** The server writes the file as it converts the video. */
const REFRESH_MS = 10_000;
const RETRY_MS = 3000;
const MAX_FAILURES = 5;

function seconds(value: string): number | null {
  const match = TIMING.exec(value);
  return match && Number(match[1] ?? 0) * 3600 + Number(match[2]) * 60 + Number(match[3]) + Number(match[4]) / 1000;
}

/** The text of a cue. Only italics are kept from its markup. */
function parseRuns(source: string): Run[] {
  const runs: Run[] = [];
  let italic = 0;
  // `{\an8}` is a position left by some SubRip files.
  for (const part of source.replace(/\{\\[^}]*\}/g, '').split(/(<[^>]*>)/)) {
    if (/^<i[.\s>]/.test(part)) {
      italic++;
    } else if (part === '</i>') {
      italic = Math.max(0, italic - 1);
    } else if (part && !/^<[^>]*>$/.test(part)) {
      const text = part.replace(/&(\w+);/g, (entity, name) => ENTITIES[name] ?? entity);
      runs.push({text, italic: italic > 0});
    }
  }
  return runs;
}

/** Reads WebVTT. A file still being written may stop in the middle of its last cue, which is then left out. */
export function parseVtt(source: string, complete: boolean): Cue[] {
  const text = source.replace(/\r\n?/g, '\n');
  const blocks = text.split(/\n{2,}/);
  if (!complete && !text.endsWith('\n\n')) {
    blocks.pop();
  }
  const cues: Cue[] = [];
  for (const block of blocks) {
    const lines = block.split('\n');
    const at = lines.findIndex((line) => line.includes('-->'));
    if (at < 0) {
      continue;
    }
    const [from, to] = lines[at].split('-->');
    const start = seconds(from.trim());
    const end = seconds(to.trim().split(/\s+/)[0]);
    const runs = parseRuns(
      lines
        .slice(at + 1)
        .join('\n')
        .trim(),
    );
    if (start !== null && end !== null && runs.some((run) => run.text.trim())) {
      cues.push({start, end, runs});
    }
  }
  return cues.sort((a, b) => a.start - b.start);
}

/** The cues to show at `time`: people speaking together may have one each. */
export const cuesAt = (cues: Cue[], time: number) => cues.filter((cue) => cue.start <= time && time < cue.end);

/**
 * Loads the subtitles of a stream until the file is complete, or until `alive` is false. Rejects when they stay out of
 * reach.
 */
export async function loadSubtitles(
  url: string,
  onCues: (cues: Cue[]) => void,
  http: StreamHttp,
  alive: () => boolean,
  sleep: (ms: number) => Promise<void>,
): Promise<void> {
  let failures = 0;
  while (alive()) {
    let wait = RETRY_MS;
    try {
      const file = await http.subtitles(url);
      failures = 0;
      if (file && alive()) {
        onCues(parseVtt(file.text, file.complete));
        if (file.complete) {
          return;
        }
        wait = REFRESH_MS;
      }
    } catch (error) {
      const lost = error instanceof StreamError && error.status === 404;
      if (lost || ++failures >= MAX_FAILURES) {
        throw error;
      }
    }
    await sleep(wait);
  }
}
