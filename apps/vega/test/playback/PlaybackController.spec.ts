import {Catalog} from '../../src/data/Catalog';
import type {ItemDetail} from '../../src/data/models';
import {PlysApi} from '../../src/data/PlysApi';
import {MemorySessionStore} from '../../src/data/sessionStore';
import type {Engine, EngineEvents, Stream} from '../../src/playback/engine';
import {playable, PlaybackController} from '../../src/playback/PlaybackController';
import {fakeServer, SERVER, type Handler} from '../fakeServer';

class FakeEngine implements Engine {
  stream: Stream | null = null;
  clock = 0;
  loaded = 30;
  paused = false;
  unloaded = false;
  constructor(readonly events: EngineEvents) {}
  load = async (stream: Stream) => {
    this.stream = stream;
    this.clock = stream.offset;
  };
  unload = async () => {
    this.unloaded = true;
  };
  play = () => {
    this.paused = false;
  };
  pause = () => {
    this.paused = true;
  };
  time = () => this.clock;
  seek = (time: number) => {
    if (time < 0 || time > this.loaded) {
      return false;
    }
    this.clock = time;
    return true;
  };
}

const detail: ItemDetail = {
  id: 'm1',
  kind: 'movie',
  title: 'Movie',
  versions: [{id: 'v1', durationSeconds: 1000}],
};

const settle = () => jest.advanceTimersByTimeAsync(0);
let controller: PlaybackController;

async function start(position = 0, item = detail, extra: Record<string, Handler> = {}) {
  let sessions = 0;
  const server = fakeServer({
    // The server moves the start back to a key frame.
    'POST playback/sessions': ({body}) => ({
      status: 201,
      json: {
        id: `p${++sessions}`,
        playlistUrl: `/api/v1/stream/p${sessions}/index.m3u8`,
        start: Math.max(0, body.start - 3),
        duration: 1000,
        audioIndex: 1,
      },
    }),
    'PUT items/m1/progress': () => ({json: {watched: false}}),
    ...Object.fromEntries(
      [1, 2, 3, 4, 5].map((n) => [`DELETE playback/sessions/p${n}`, () => ({status: 204, text: ''})]),
    ),
    ...extra,
  });
  const api = new PlysApi(new MemorySessionStore(), server.http);
  await api.login(SERVER, 'ana', 'secret');
  const engines: FakeEngine[] = [];
  controller = new PlaybackController(new Catalog(api), {id: 'm1'}, item, position, jest.fn());
  const attach = () =>
    controller.resume((events) => {
      const engine = new FakeEngine(events);
      engines.push(engine);
      return engine;
    });
  attach();
  await settle();
  const of = (method: string, path: string) =>
    server.calls.filter((call) => call.method === method && call.url.includes(path)).map((call) => call.body);
  return {
    engines,
    attach,
    opened: () => of('POST', 'playback/sessions'),
    stopped: () => of('DELETE', 'playback/sessions').length,
    saved: () => of('PUT', 'progress'),
  };
}

beforeEach(() => jest.useFakeTimers());
afterEach(async () => {
  controller.close();
  await jest.runAllTimersAsync();
  jest.useRealTimers();
});

it('resumes, follows the position and saves it', async () => {
  const {engines, opened, stopped, saved} = await start(100);
  expect(opened()[0]).toMatchObject({versionId: 'v1', start: 100, caps: {videoCodecs: ['h264'], maxAudioChannels: 2}});
  expect(engines[0].stream).toEqual({
    playlistUrl: `${SERVER}/api/v1/stream/p1/index.m3u8`,
    hasAudio: true,
    offset: 3,
    paused: false,
  });
  expect(controller.state).toMatchObject({loading: true, position: 100, duration: 1000});
  engines[0].events.onReady();
  expect(controller.state.loading).toBe(false);
  engines[0].clock = 13;
  await jest.advanceTimersByTimeAsync(10_000);
  expect(controller.state.position).toBe(110);
  expect(saved()).toEqual([{positionSeconds: 110, durationSeconds: 1000}]);

  engines[0].clock = 20;
  controller.togglePause();
  await settle();
  expect(engines[0].paused).toBe(true);
  expect(saved()[1].positionSeconds).toBe(117);
  await controller.close();
  expect(engines[0].unloaded).toBe(true);
  expect(stopped()).toBe(1);
});

it('moves inside the loaded stream, or opens another one', async () => {
  const {engines, opened, stopped} = await start(100);
  engines[0].events.onReady();
  controller.seek(10);
  expect(controller.state.position).toBe(110);
  expect(opened()).toHaveLength(1);
  engines[0].events.onReady();

  controller.seek(300);
  // A second seek while the first one loads starts from its target, and replaces it.
  controller.seek(60);
  await settle();
  expect(controller.state).toMatchObject({position: 470, loading: true});
  expect(opened().map((body) => body.start)).toEqual([100, 470]);
  expect(stopped()).toBe(1);
  expect(engines).toHaveLength(2);

  engines[1].events.onReady();
  controller.seek(-600);
  await settle();
  expect(opened()[2].start).toBe(0);
});

it('opens the stream again when it breaks, then gives up', async () => {
  const {engines, opened} = await start();
  for (let i = 0; i < 3; i++) {
    engines[i].events.onReady();
    engines[i].clock = 20;
    engines[i].events.onError(true);
    await settle();
  }
  expect(opened()).toHaveLength(4);
  engines[3].events.onError(true);
  expect(controller.state.error?.failure).toBe('playback');
  // An event of a player already replaced changes nothing.
  engines[0].events.onError(true);
  controller.retry();
  await settle();
  expect(controller.state.error).toBeNull();
  expect(opened()).toHaveLength(5);
  engines[4].events.onError(false);
  expect(controller.state.error?.failure).toBe('playback');
});

it('frees the player when the app is hidden, and comes back paused', async () => {
  const {engines, attach, stopped, saved} = await start(50);
  engines[0].events.onReady();
  await controller.suspend();
  expect(engines[0].unloaded).toBe(true);
  expect(stopped()).toBe(1);
  expect(saved()).toHaveLength(1);
  attach();
  await settle();
  expect(engines[1].stream).toMatchObject({paused: true, offset: 3});
});

it('saves the end of the video', async () => {
  const {engines, saved} = await start(990);
  engines[0].events.onReady();
  engines[0].events.onEnded();
  await controller.close();
  expect(controller.state.ended).toBe(true);
  expect(saved()).toEqual([{positionSeconds: 1000, durationSeconds: 1000}]);
});

it('keeps the tracks chosen on another device', async () => {
  const resumeSelection = {versionId: 'v2', audioIndex: 2, subtitleIndex: 5, externalSubtitleId: null};
  const versions = [
    {id: 'v1', durationSeconds: 1000},
    {id: 'v2', durationSeconds: 1000, subtitles: [{index: 5, imageBased: false}]},
  ];
  const {opened, saved} = await start(100, {...detail, versions, resumeSelection});
  expect(opened()[0]).toMatchObject({versionId: 'v2', audioIndex: 2, subtitleIndex: null});
  await controller.close();
  expect(saved()[0].selection).toEqual(resumeSelection);
});

it('ignores a saved choice whose version is gone, and versions that do not play', () => {
  const resumeSelection = {versionId: 'old', audioIndex: 2, subtitleIndex: null, externalSubtitleId: null};
  const versions = [{id: 'v1', error: 'unreadable'}, {id: 'v2'}];
  expect(playable({...detail, versions, resumeSelection})).toEqual({version: {id: 'v2'}, selection: null});
  expect(playable({...detail, versions: [versions[0]]})).toBeNull();
});

it('plays from a server that does not know every capability', async () => {
  const {engines, opened} = await start(0, detail, {
    'POST playback/sessions': ({body}) =>
      body.caps.maxAudioChannels
        ? {status: 400, json: {}}
        : {status: 201, json: {id: 'p1', playlistUrl: '/x/index.m3u8', start: 0, duration: 1000, audioIndex: null}},
  });
  expect(opened()).toHaveLength(2);
  expect(engines[0].stream?.hasAudio).toBe(false);
});

it('does not keep the user waiting for a server that is gone', async () => {
  const {engines} = await start(50, detail, {'DELETE playback/sessions/p1': () => new Promise(() => {})});
  engines[0].events.onReady();
  const closed = jest.fn();
  controller.close().then(closed);
  await jest.advanceTimersByTimeAsync(3000);
  expect(closed).toHaveBeenCalled();
});
