import {Catalog} from '../../src/data/Catalog';
import type {ItemDetail} from '../../src/data/models';
import {PlysApi} from '../../src/data/PlysApi';
import {MemorySessionStore} from '../../src/data/sessionStore';
import type {Engine, EngineEvents, Stream} from '../../src/playback/engine';
import {StreamError, type StreamHttp} from '../../src/playback/http';
import {PlaybackController} from '../../src/playback/PlaybackController';
import {playable} from '../../src/playback/defaultVersion';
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
  buffer = 0;
  ahead = () => this.buffer;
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

const selection = {versionId: 'v1', audioIndex: null, subtitleIndex: null, externalSubtitleId: null};
/** The WebVTT files of the server, by the end of their address. */
const subtitleFiles = jest.fn<ReturnType<StreamHttp['subtitles']>, [string]>();
const http = {subtitles: subtitleFiles} as unknown as StreamHttp;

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
  controller = new PlaybackController(new Catalog(api), {id: 'm1'}, item, position, null, jest.fn(), http);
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
    learnt: () => of('PATCH', 'me'),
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
  expect(saved()).toEqual([{positionSeconds: 110, durationSeconds: 1000, selection}]);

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

it('replaces a player that stops although the video is loaded', async () => {
  const {engines, opened} = await start(100);
  engines[0].events.onReady();
  engines[0].clock = 20;
  // Waiting for data is not a stall, neither is a pause.
  await jest.advanceTimersByTimeAsync(30_000);
  engines[0].buffer = 20;
  controller.setPaused(true);
  await jest.advanceTimersByTimeAsync(30_000);
  expect(opened()).toHaveLength(1);
  controller.setPaused(false);
  await jest.advanceTimersByTimeAsync(10_000);
  expect(opened()).toHaveLength(2);
  expect(opened()[1].start).toBe(117);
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
  expect(saved()).toEqual([{positionSeconds: 1000, durationSeconds: 1000, selection}]);
});

it('keeps the tracks chosen on another device', async () => {
  const resumeSelection = {versionId: 'v2', audioIndex: 2, subtitleIndex: 5, externalSubtitleId: null};
  const versions = [
    {id: 'v1', durationSeconds: 1000},
    {id: 'v2', durationSeconds: 1000, audio: [{index: 1}, {index: 2}], subtitles: [{index: 5}]},
  ];
  const {opened, saved} = await start(100, {...detail, positionSeconds: 100, versions, resumeSelection});
  expect(opened()[0]).toMatchObject({versionId: 'v2', audioIndex: 2, subtitleIndex: 5});
  await controller.close();
  expect(saved()[0].selection).toEqual(resumeSelection);
});

it('ignores a saved choice whose version is gone, and versions that do not play', () => {
  const resumeSelection = {versionId: 'old', audioIndex: 2, subtitleIndex: null, externalSubtitleId: null};
  const versions = [{id: 'v1', error: 'unreadable'}, {id: 'v2'}];
  expect(playable({...detail, positionSeconds: 9, versions, resumeSelection})).toEqual({id: 'v2'});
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

describe('tracks', () => {
  const versions = [
    {
      id: 'v1',
      durationSeconds: 1000,
      audio: [
        {index: 1, language: 'eng'},
        {index: 2, language: 'fre'},
      ],
      subtitles: [
        {index: 3, language: 'eng'},
        {index: 4, language: 'fre'},
      ],
    },
  ];
  const movie = {...detail, originalLanguage: 'en', versions};
  /** Like the server: the subtitles asked for have an address. */
  const routes = (burnedSubtitle = false): Record<string, Handler> => ({
    'POST playback/sessions': ({body}) => ({
      status: 201,
      json: {
        id: 'p1',
        playlistUrl: '/s/index.m3u8',
        start: body.start,
        duration: 1000,
        audioIndex: body.audioIndex,
        burnedSubtitle,
        subtitleUrl: body.subtitleIndex && !burnedSubtitle ? `/s/${body.subtitleIndex}.vtt` : null,
      },
    }),
    'PATCH me': () => ({json: {}}),
  });
  const vtt = 'WEBVTT\n\n00:01.000 --> 00:03.000\nHello\n\n00:05.000 --> 00:06.000\n<i>Bye</i>\n\n';
  const shown = () => controller.state.cues.map((cue) => cue.runs.map((run) => run.text).join(''));

  beforeEach(() => {
    subtitleFiles.mockReset();
    subtitleFiles.mockResolvedValue({text: vtt, complete: true});
  });

  it('shows the subtitles in time, and turns them off without another stream', async () => {
    const {engines, opened, saved} = await start(100, movie, routes());
    expect(opened()[0]).toMatchObject({audioIndex: 1, subtitleIndex: null});
    engines[0].events.onReady();
    controller.selectSubtitles({subtitleIndex: 3, externalSubtitleId: null});
    await settle();
    expect(opened()[1]).toMatchObject({start: 100, audioIndex: 1, subtitleIndex: 3});
    expect(subtitleFiles).toHaveBeenCalledWith(`${SERVER}/s/3.vtt`);
    engines[1].events.onReady();
    for (const [clock, texts] of [
      [0.5, []],
      [1.5, ['Hello']],
      [4, []],
      [5.5, ['Bye']],
    ] as const) {
      engines[1].clock = clock;
      await jest.advanceTimersByTimeAsync(100);
      expect(shown()).toEqual(texts);
    }
    controller.selectSubtitles({subtitleIndex: null, externalSubtitleId: null});
    expect(shown()).toEqual([]);
    await settle();
    expect(saved()[saved().length - 1].selection).toMatchObject({audioIndex: 1, subtitleIndex: null});
    controller.selectSubtitles({subtitleIndex: 3, externalSubtitleId: null});
    expect(shown()).toEqual(['Bye']);
    expect(opened()).toHaveLength(2);
  });

  it('opens another stream to remove subtitles drawn on the video', async () => {
    const resumeSelection = {versionId: 'v1', audioIndex: 1, subtitleIndex: 3, externalSubtitleId: null};
    const {opened} = await start(100, {...movie, positionSeconds: 100, resumeSelection}, routes(true));
    controller.selectSubtitles({subtitleIndex: null, externalSubtitleId: null});
    await settle();
    expect(opened().map((body) => body.subtitleIndex)).toEqual([3, null]);
  });

  it('learns the audio picked, and brings the subtitles of its language', async () => {
    const {engines, opened, learnt} = await start(100, movie, routes());
    engines[0].events.onReady();
    engines[0].clock = 20;
    controller.selectAudio(2);
    await settle();
    expect(opened()[1]).toMatchObject({start: 120, audioIndex: 2, subtitleIndex: 3});
    expect(learnt()).toEqual([{trackPreferences: {audio: {en: 'fr'}, subtitles: {}}}]);
  });

  it('reads again a file that the server is writing, and tells when there is none', async () => {
    subtitleFiles.mockResolvedValueOnce(null).mockResolvedValueOnce({text: 'WEBVTT\n\n00:01.0', complete: false});
    const {engines} = await start(100, movie, routes());
    controller.selectSubtitles({subtitleIndex: 3, externalSubtitleId: null});
    await settle();
    engines[1].events.onReady();
    engines[1].clock = 1.5;
    await jest.advanceTimersByTimeAsync(3100);
    expect(shown()).toEqual([]);
    await jest.advanceTimersByTimeAsync(10_000);
    expect(shown()).toEqual(['Hello']);
    expect(subtitleFiles).toHaveBeenCalledTimes(3);

    subtitleFiles.mockRejectedValue(new StreamError(404));
    controller.selectSubtitles({subtitleIndex: 4, externalSubtitleId: null});
    await settle();
    expect(controller.state).toMatchObject({subtitlesFailed: true, error: null});
  });
});
