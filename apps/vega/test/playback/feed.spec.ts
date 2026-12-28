import {feed, rangeAt, type Range, type Sink} from '../../src/playback/feed';
import {StreamError, type StreamHttp} from '../../src/playback/http';
import {parsePlaylist, streamType} from '../../src/playback/playlist';

const SEGMENT = 4;
const HEAD = '#EXTM3U\n#EXT-X-PLAYLIST-TYPE:EVENT\n#EXT-X-MAP:URI="init.mp4"\n';
const list = (count: number, ended = true) =>
  HEAD +
  Array.from({length: count}, (_, i) => `#EXTINF:4.0,\nseg_${i}.m4s\n`).join('') +
  (ended ? '#EXT-X-ENDLIST\n' : '');

/** A player whose clock moves by `speed` seconds each time the loader waits. */
function player({speed = 1, capacity = Infinity} = {}) {
  const state = {time: 0, start: 0, end: 0, ended: false, types: [] as string[], appended: 0, maxAhead: 0, sleeps: 0};
  const sink: Sink = {
    open: async (type) => {
      state.types.push(type);
    },
    append: async (data) => {
      if (data.byteLength === 0) {
        return true;
      }
      if (state.end + SEGMENT - state.start > capacity) {
        return false;
      }
      state.end += SEGMENT;
      state.appended++;
      state.maxAhead = Math.max(state.maxAhead, state.end - state.time);
      return true;
    },
    remove: async (start, end) => {
      expect(start).toBe(state.start);
      expect(end).toBeLessThanOrEqual(state.time);
      state.start = end;
    },
    buffered: () => (state.end > state.start ? [[state.start, state.end]] : []),
    time: () => state.time,
    end: () => {
      state.ended = true;
    },
  };
  const sleep = async () => {
    state.sleeps++;
    state.time = Math.min(state.end, state.time + speed);
  };
  return {state, sink, sleep};
}

const files = (text: () => string): StreamHttp => ({
  subtitles: async () => null,
  text: async () => text(),
  bytes: async (url) => new ArrayBuffer(url.endsWith('init.mp4') ? 0 : 1),
});

const URL = 'http://plys/api/v1/stream/s/index.m3u8';

it('reads the playlist of a session', () => {
  expect(parsePlaylist(list(2))).toEqual({init: 'init.mp4', segments: ['seg_0.m4s', 'seg_1.m4s'], ended: true});
  expect(parsePlaylist('#EXTM3U\r\n')).toEqual({init: null, segments: [], ended: false});
});

it('reads the H.264 profile of the stream', () => {
  const init = new Uint8Array([0, 0, 0, 40, 0x61, 0x76, 0x63, 0x43, 1, 0x4d, 0x40, 0x1f, 0xff]).buffer;
  expect(streamType(init, true)).toBe('video/mp4; codecs="avc1.4d401f,mp4a.40.2"');
  expect(streamType(new ArrayBuffer(4), false)).toBe('video/mp4; codecs="avc1.640028"');
});

it('finds the range being played across small gaps', () => {
  const ranges: Range[] = [
    [0, 4],
    [4.1, 8],
    [20, 30],
  ];
  expect(rangeAt(ranges, 2)).toEqual([0, 8]);
  expect(rangeAt(ranges, 25)).toEqual([20, 30]);
  expect(rangeAt(ranges, 15)).toBeNull();
});

it('loads a long stream piece by piece and drops what was played', async () => {
  const {state, sink, sleep} = player();
  await feed(
    URL,
    true,
    sink,
    files(() => list(100)),
    () => true,
    sleep,
  );
  expect(state).toMatchObject({appended: 100, ended: true, types: ['video/mp4; codecs="avc1.640028,mp4a.40.2"']});
  expect(state.maxAhead).toBeLessThanOrEqual(34);
  expect(state.end - state.start).toBeLessThan(80);
});

it('goes on when the player has little memory', async () => {
  const {state, sink, sleep} = player({capacity: 24});
  await feed(
    URL,
    true,
    sink,
    files(() => list(40)),
    () => true,
    sleep,
  );
  expect(state).toMatchObject({appended: 40, ended: true});
});

it('follows a stream that the server still produces', async () => {
  const {state, sink, sleep} = player();
  let count = 0;
  await feed(
    URL,
    true,
    sink,
    files(() => (count++ === 0 ? '#EXTM3U\n' : list(count, count > 6))),
    () => true,
    sleep,
  );
  expect(state).toMatchObject({appended: 7, ended: true});
});

it('tries again when the server is busy, but not when the session is gone', async () => {
  const {state, sink, sleep} = player();
  const http = files(() => list(3));
  let failures = 2;
  const busy: StreamHttp = {
    ...http,
    bytes: async (url) => {
      if (url.endsWith('seg_1.m4s') && failures-- > 0) {
        throw new StreamError(503);
      }
      return http.bytes(url);
    },
  };
  await feed(URL, true, sink, busy, () => true, sleep);
  expect(state.appended).toBe(3);

  const gone = jest.fn(async () => {
    throw new StreamError(404);
  });
  await expect(feed(URL, true, sink, {...http, text: gone}, () => true, sleep)).rejects.toMatchObject({status: 404});
  expect(gone).toHaveBeenCalledTimes(1);

  const down = jest.fn(async () => {
    throw new StreamError(0);
  });
  await expect(feed(URL, true, sink, {...http, text: down}, () => true, sleep)).rejects.toMatchObject({status: 0});
  expect(down).toHaveBeenCalledTimes(6);
});

it('keeps the session of a paused video alive', async () => {
  let now = 0;
  const clock = jest.spyOn(Date, 'now').mockImplementation(() => now);
  const {sink} = player();
  const text = jest.fn(() => list(100));
  await feed(
    URL,
    true,
    sink,
    files(text),
    () => now < 600_000,
    async (ms) => {
      now += ms;
    },
  );
  expect(text.mock.calls.length).toBeGreaterThan(8);
  clock.mockRestore();
});

it('stops when the player leaves', async () => {
  const {state, sink, sleep} = player();
  await feed(
    URL,
    true,
    sink,
    files(() => list(100)),
    () => state.appended < 3,
    sleep,
  );
  expect(state).toMatchObject({appended: 3, ended: false});
});
