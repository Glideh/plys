import {act, fireEvent, render, screen} from '@testing-library/react-native';
import React from 'react';
import {BackHandler, Image} from 'react-native';
import {PlysApi} from '../../src/data/PlysApi';
import {MemorySessionStore} from '../../src/data/sessionStore';
import {t} from '../../src/i18n';
import {VegaEngine} from '../../src/playback/VegaEngine';
import {Browser} from '../../src/ui/Browser';
import {SEARCH_DELAY_MS} from '../../src/ui/SearchScreen';
import {durationLabel, episodeCode, itemTitle, partialLabel, sizeLabel} from '../../src/ui/format';
import {pressKey} from '../mocks/kepler';
import {fakeServer, SERVER, type Handler} from '../fakeServer';

const movies = Array.from({length: 60}, (_, index) => ({id: `m${index}`, kind: 'movie', title: `Movie ${index}`}));

const page =
  (all: unknown[]): Handler =>
  ({url}) => {
    const offset = Number(/offset=(\d+)/.exec(url)![1]);
    const limit = Number(/limit=(\d+)/.exec(url)![1]);
    return {json: {items: all.slice(offset, offset + limit), total: all.length}};
  };

const routes: Record<string, Handler> = {
  'GET kinds/movies/items': page(movies),
  'GET kinds/series/items': page([{id: 's1', kind: 'series', title: 'Show'}]),
  'GET kinds/other/items': page([]),
};

const handlers: (() => boolean | null | undefined)[] = [];
/** The handler added last answers first, like in the system. */
const back = () => handlers[handlers.length - 1]?.() ?? false;

async function open(extra: Record<string, Handler> = {}) {
  const server = fakeServer({...routes, ...extra});
  const api = new PlysApi(new MemorySessionStore(), server.http);
  await api.login(SERVER, 'ana', 'secret');
  const onSessionLost = jest.fn();
  render(
    <Browser
      api={api}
      onAccountsChanged={jest.fn()}
      onAddAccount={jest.fn()}
      onSessionLost={onSessionLost}
      onSignOut={jest.fn()}
    />,
  );
  await act(async () => {});
  return {...server, onSessionLost};
}

const press = (id: string) => act(async () => fireEvent.press(screen.getByTestId(id)));

beforeEach(() => {
  handlers.length = 0;
  jest.spyOn(BackHandler, 'addEventListener').mockImplementation((_, handler) => {
    handlers.push(handler);
    return {remove: () => handlers.splice(handlers.indexOf(handler), 1)};
  });
});
afterEach(() => jest.restoreAllMocks());

it('goes from a series to an episode, and back step by step', async () => {
  await open({
    'GET items/s1': () => ({
      json: {
        id: 's1',
        kind: 'series',
        title: 'Show',
        children: [{id: 'n1', kind: 'season', title: '', seasonNumber: 1}],
      },
    }),
    'GET items/n1': () => ({
      json: {
        id: 'n1',
        kind: 'season',
        title: '',
        seasonNumber: 1,
        ancestors: [{id: 's1', kind: 'series', title: 'Show'}],
        children: [{id: 'e1', kind: 'episode', title: 'Pilot', episodeNumber: 1}],
      },
    }),
    'GET items/e1': () => ({
      json: {id: 'e1', kind: 'episode', title: 'Pilot', versions: [{id: 'v'}], overview: 'It begins.'},
    }),
  });
  expect(back()).toBe(false);
  await press('recent-s1');
  await press('child-n1');
  await press('child-e1');
  expect(screen.getByText('It begins.')).toBeTruthy();
  for (const id of ['child-e1', 'child-n1', 'recent-s1']) {
    await act(async () => {
      expect(back()).toBe(true);
    });
    expect(screen.getByTestId(id)).toBeTruthy();
  }
  expect(back()).toBe(false);
});

it('loads the next page of a catalog once, and starts over when the order changes', async () => {
  const {calls} = await open();
  const offsets = () =>
    calls
      .filter((call) => call.url.includes('kinds/movies') && call.url.includes('limit=40'))
      .map((call) => call.url.split('?')[1]);
  await press('menu-movies');
  const list = screen.getByTestId('grid');
  await act(async () => {
    list.props.onEndReached?.();
    list.props.onEndReached?.();
  });
  expect(offsets().map((query) => /offset=(\d+)/.exec(query)![1])).toEqual(['0', '40']);
  await press('sort-added');
  expect(offsets().slice(2)[0]).toContain('sort=added&offset=0');
});

it('marks a title as watched, then shows its new state', async () => {
  let watched = false;
  await open({
    'GET items/m0': () => ({json: {id: 'm0', kind: 'movie', title: 'Movie 0', versions: [{id: 'v'}], watched}}),
    'POST items/m0/watched': () => {
      watched = true;
      return {status: 204, text: ''};
    },
  });
  await press('menu-movies');
  await press('card-m0');
  expect(screen.getByText(t.markWatched)).toBeTruthy();
  await press('watched');
  expect(screen.getByText(t.markUnwatched)).toBeTruthy();
  await act(async () => {
    back();
  });
  expect(screen.getAllByTestId('watched')).toHaveLength(1);
});

it('can retry after a failure', async () => {
  let down = true;
  await open({
    'GET me/home': () => {
      if (down) {
        throw new TypeError('Network request failed');
      }
      return {json: {continueWatching: [], nextUp: []}};
    },
  });
  expect(screen.getByText(t.errors.network)).toBeTruthy();
  down = false;
  await press('retry');
  expect(screen.getByTestId('recent-m0')).toBeTruthy();
});

it('fills the landscape cards with a landscape image and its logo, and never crops a poster in them', async () => {
  const item = (id: string, kind: string, extra: object) => ({
    id,
    kind,
    title: id,
    source: {serverId: 'local'},
    posterUrl: `/api/v1/images/${id}-poster.jpg`,
    ...extra,
  });
  await open({
    'GET me/home': () => ({
      json: {
        continueWatching: [
          item('film', 'movie', {backdropUrl: '/api/v1/images/film-wide.jpg', logoUrl: '/api/v1/images/film-logo.png'}),
          item('bare', 'movie', {backdropUrl: null, logoUrl: '/api/v1/images/bare-logo.png'}),
          item('clip', 'video', {}),
        ],
        nextUp: [],
      },
    }),
  });
  const shown = screen.UNSAFE_getAllByType(Image).map(({props}) => [props.source?.uri, props.resizeMode]);
  const of = (name: string) => shown.find(([uri]) => uri?.endsWith(name))?.[1];
  expect(of('film-wide.jpg')).toBe('cover');
  expect(of('film-poster.jpg')).toBeUndefined();
  expect(of('film-logo.png')).toBe('contain');
  expect(of('bare-logo.png')).toBeUndefined();
  expect(of('bare-poster.jpg')).toBe('contain');
  expect(of('clip-poster.jpg')).toBe('cover');
});

it('leaves when the session has ended', async () => {
  const {onSessionLost} = await open({
    'GET items/m0': () => ({status: 401, text: ''}),
    'POST auth/refresh': () => ({status: 401, text: ''}),
  });
  await press('recent-m0');
  expect(onSessionLost).toHaveBeenCalledWith(expect.objectContaining({failure: 'session'}));
});

it('formats labels', () => {
  expect(durationLabel(65 * 60)).toBe('1 h 05');
  expect(durationLabel(20)).toBe('1 min');
  expect(episodeCode(1, 2)).toBe('S1 · E2');
  expect(episodeCode(1, null)).toBeNull();
  expect(itemTitle({kind: 'season', title: ' ', seasonNumber: 0})).toBe('Season 0');
  expect(partialLabel({unavailableServers: 1, unavailableServerNames: ['dev2']})).toContain('dev2');
  expect(partialLabel({unavailableServers: 0})).toBeNull();
});

describe('search', () => {
  const card = (id: string, kind = 'movie') => ({id, kind, title: `Match ${id}`});
  const found =
    (...groups: object[]): Handler =>
    () => ({json: {groups, unavailableServers: 0}});
  const type = (text: string) => act(async () => fireEvent.changeText(screen.getByTestId('search'), text));
  const settle = () => act(async () => void (await jest.advanceTimersByTimeAsync(SEARCH_DELAY_MS)));
  beforeEach(() => jest.useFakeTimers());
  afterEach(() => jest.useRealTimers());

  it('asks once for what is typed, from 3 characters', async () => {
    const {calls} = await open({'GET search': found({kind: 'movies', items: [card('a')], total: 1})});
    const asked = () => calls.filter((call) => call.url.includes('/search?')).map((call) => call.url.split('/v1/')[1]);
    await press('menu-search');
    await type(' ét ');
    await settle();
    expect(asked()).toEqual([]);
    await type('été');
    await type('été & co ');
    await settle();
    expect(asked()).toEqual(['search?query=%C3%A9t%C3%A9%20%26%20co&limit=20']);
    expect(screen.getByText('Match a')).toBeTruthy();
    await type('ét');
    expect(screen.queryByText('Match a')).toBeNull();
  });

  it('ignores the answer to an older search', async () => {
    let answer = () => {};
    await open({
      'GET search': async ({url}) => {
        if (url.includes('query=old')) {
          await new Promise<void>((resolve) => (answer = resolve));
        }
        const id = url.includes('query=old') ? 'old' : 'new';
        return {json: {groups: [{kind: 'movies', items: [card(id)], total: 1}]}};
      },
    });
    await press('menu-search');
    await type('old');
    await settle();
    await type('newer');
    await settle();
    await act(async () => answer());
    expect(screen.getByText('Match new')).toBeTruthy();
    expect(screen.queryByText('Match old')).toBeNull();
  });

  it('opens every match of a kind, then comes back to the search', async () => {
    const {calls} = await open({
      'GET search': found({kind: 'series', items: [card('s', 'series')], total: 34}),
    });
    await press('menu-search');
    await type('sho');
    await settle();
    await press('all-series');
    expect(calls[calls.length - 1].url).toContain('kinds/series/items?query=sho&sort=title&offset=0');
    expect(screen.getByText(`${t.series} · sho`)).toBeTruthy();
    await act(async () => void back());
    expect(screen.getByTestId('search').props.value).toBe('sho');
  });

  it('tells when nothing matches, and tries again after a failure', async () => {
    let fails = true;
    await open({'GET search': () => (fails ? {status: 500, text: ''} : {json: {groups: []}})});
    await press('menu-search');
    await type('zzz');
    await settle();
    fails = false;
    await press('retry');
    await settle();
    expect(screen.queryByTestId('retry')).toBeNull();
    expect(screen.getByText(t.noMatch.replace('{query}', 'zzz'))).toBeTruthy();
  });
});

describe('menu', () => {
  const focus = (id: string) => act(async () => void fireEvent(screen.getByTestId(id), 'focus'));
  const key = (name: string) => act(async () => pressKey(name));

  it('unfolds with Left, then folds with Back or when the focus returns to the screen', async () => {
    await open();
    expect(screen.queryByText(t.signOut)).toBeNull();
    await key('left');
    await focus('menu-home');
    expect(screen.getByText(t.signOut)).toBeTruthy();
    await act(async () => {
      expect(back()).toBe(true);
    });
    expect(screen.queryByText(t.signOut)).toBeNull();
    await key('down');
    expect(screen.getByText(t.signOut)).toBeTruthy();
    await focus('recent-m0');
    expect(screen.queryByText(t.signOut)).toBeNull();
  });

  it('stays folded when the system gives it the focus', async () => {
    await open();
    await focus('menu-home');
    expect(screen.queryByText(t.signOut)).toBeNull();
  });
});

describe('filters', () => {
  const OPTIONS: Handler = ({url}) => {
    const category = /category=(\w+)/.exec(url)![1];
    const all = {
      genres: [
        {id: '28', label: 'Action'},
        {id: '35', label: 'Comedy'},
      ],
      actors: [{id: '7', label: 'Ana'}],
    };
    return {json: {options: {[category]: all[category as keyof typeof all]}, unavailableServers: 0}};
  };
  const settle = () => act(async () => void (await jest.advanceTimersByTimeAsync(SEARCH_DELAY_MS)));
  const type = (id: string, text: string) => act(async () => fireEvent.changeText(screen.getByTestId(id), text));
  const asked = (calls: {url: string}[]) => {
    const filters = /filters=([^&]*)/.exec(calls.filter((call) => call.url.includes('/items?')).pop()!.url);
    return filters && JSON.parse(decodeURIComponent(filters[1]));
  };
  beforeEach(() => jest.useFakeTimers());
  afterEach(() => jest.useRealTimers());

  it('applies the criteria together, and clears them', async () => {
    const {calls} = await open({'GET kinds/movies/filters': OPTIONS});
    await press('menu-movies');
    await press('filters');
    await press('filter-genres');
    await settle();
    await press('option-35');
    // A genre cannot be both included and excluded.
    await press('filter-excludeGenres');
    await settle();
    expect(screen.getByTestId('option-28')).toBeTruthy();
    expect(screen.queryByTestId('option-35')).toBeNull();
    await act(async () => void back());
    await press('filter-resolution');
    await press('option-720p');
    await type('filter-yearMin', '1990a');
    expect(asked(calls)).toBeNull();
    await press('apply');
    expect(asked(calls)).toEqual({genres: [35], resolution: '720p', yearMin: 1990});
    expect(screen.getByText(t.filters.replace('{count}', '3'))).toBeTruthy();
    await press('filters');
    await press('reset');
    await press('apply');
    expect(asked(calls)).toBeNull();
  });

  it('keeps the catalog as it is on Back or with wrong bounds', async () => {
    const {calls} = await open();
    await press('menu-movies');
    await press('filters');
    await type('filter-yearMin', '2000');
    await type('filter-yearMax', '1990');
    await press('apply');
    expect(screen.getByText(t.invalidFilters)).toBeTruthy();
    await act(async () => void back());
    expect(asked(calls)).toBeNull();
    expect(screen.getByText(t.filters.replace('{count}', '0'))).toBeTruthy();
  });

  it('waits for a search to list the actors', async () => {
    const {calls} = await open({'GET kinds/series/filters': OPTIONS});
    const searches = () => calls.filter((call) => call.url.includes('/filters?')).map((call) => call.url.split('?')[1]);
    await press('menu-series');
    await press('filters');
    expect(screen.queryByTestId('filter-runtimeMin')).toBeNull();
    await press('filter-actors');
    await type('filter-search', 'an');
    await settle();
    expect(searches()).toEqual([]);
    await type('filter-search', 'ana');
    await settle();
    expect(searches()).toEqual([expect.stringContaining('category=actors&query=ana&locale=')]);
    await press('option-7');
    await press('apply');
    expect(asked(calls)).toEqual({actors: [7]});
  });

  it('has none for other videos, and stays reachable when nothing matches', async () => {
    await open({
      'GET kinds/movies/items': ({url}) => (url.includes('filters=') ? page([]) : page(movies))({url} as never),
    });
    await press('menu-other');
    expect(screen.queryByTestId('filters')).toBeNull();
    await press('menu-movies');
    await press('filters');
    await type('filter-votesMin', '9');
    await press('apply');
    expect(screen.getByText(t.noResults)).toBeTruthy();
    expect(screen.getByTestId('filters')).toBeTruthy();
  });
});

describe('watchlist', () => {
  const own = {serverId: 'local', serverName: 'Home'};
  const peer = {serverId: 'peer', serverName: 'Friend', serverUrl: 'https://peer.example'};
  const entry = (id: string, more: object = {}) => ({id, kind: 'movie', title: `Title ${id}`, source: own, ...more});

  it('loses a title removed from its page', async () => {
    let items = [entry('a'), entry('b', {year: 2002, source: peer})];
    const {calls} = await open({
      'GET me/watchlist': () => ({json: {items, unavailableServers: 0, unavailableServerNames: []}}),
      'GET items/a': () => ({
        json: {id: 'a', kind: 'movie', title: 'Title a', tmdbId: 7, sources: [], inWatchlist: true},
      }),
      'DELETE kinds/movie/titles/7/watchlist': () => {
        items = items.slice(1);
        return {status: 204, text: ''};
      },
    });
    await press('menu-watchlist');
    expect(screen.getByText('2002 · Friend')).toBeTruthy();
    await press('card-a');
    await press('watchlist');
    await act(async () => void back());
    expect(screen.queryByTestId('card-a')).toBeNull();
    expect(screen.getByTestId('card-b')).toBeTruthy();
    expect(calls.filter((call) => call.url.endsWith('me/watchlist'))).toHaveLength(2);
  });

  it('tells when it is empty', async () => {
    await open({'GET me/watchlist': () => ({json: {items: [], unavailableServers: 0}})});
    await press('menu-watchlist');
    expect(screen.getByText(t.watchlistEmpty)).toBeTruthy();
  });
});

describe('player', () => {
  const engines: {stream: any; seek: jest.Mock; events: any}[] = [];
  beforeEach(() => {
    engines.length = 0;
    jest.spyOn(VegaEngine.prototype, 'load').mockImplementation(async function (this: any, stream) {
      engines.push({stream, seek: this.seek, events: this.events});
    });
    jest.spyOn(VegaEngine.prototype, 'time').mockImplementation(() => 0);
    jest.spyOn(VegaEngine.prototype, 'seek').mockImplementation(() => false);
  });

  const movie = {id: 'm0', kind: 'movie', title: 'Movie 0', versions: [{id: 'v', durationSeconds: 4000}]};
  const playerRoutes = (positionSeconds: number) => ({
    'GET items/m0': () => ({json: {...movie, positionSeconds}}),
    'POST playback/sessions': ({body}: any) => ({
      status: 201,
      json: {id: 'p', playlistUrl: '/s/index.m3u8', start: body.start, duration: 4000, audioIndex: 1},
    }),
    'PUT items/m0/progress': () => ({json: {watched: false}}),
    'DELETE playback/sessions/p': () => ({status: 204, text: ''}),
  });

  it('resumes a movie, seeks with the remote and goes back to its page', async () => {
    const {calls} = await open(playerRoutes(3725));
    await press('recent-m0');
    expect(screen.getByText(t.resume.replace('{time}', '1:02:05'))).toBeTruthy();
    await press('play');
    expect(engines[0].stream.offset).toBe(0);
    await act(async () => engines[0].events.onReady());

    jest.useFakeTimers();
    await act(async () => {
      pressKey('left');
      pressKey('left');
    });
    expect(screen.getByTestId('position').props.children).toBe('1:01:45');
    await act(async () => jest.advanceTimersByTimeAsync(700));
    jest.useRealTimers();
    const starts = () => calls.filter((call) => call.url.endsWith('playback/sessions')).map((call) => call.body.start);
    expect(starts()).toEqual([3725, 3705]);

    await act(async () => engines[1].events.onReady());
    await act(async () => pressKey('play'));
    expect(screen.getByTestId('paused')).toBeTruthy();
    await act(async () => {
      expect(back()).toBe(true);
    });
    expect(screen.queryByTestId('player')).toBeNull();
    expect(screen.getByTestId('play')).toBeTruthy();
  });

  it('goes back by itself at the end', async () => {
    const {calls} = await open(playerRoutes(0));
    await press('recent-m0');
    await press('play');
    await act(async () => engines[0].events.onReady());
    await act(async () => engines[0].events.onEnded());
    expect(screen.queryByTestId('player')).toBeNull();
    expect(calls.find((call) => call.method === 'PUT')?.body.positionSeconds).toBe(4000);
  });

  it('offers to try again when the server refuses', async () => {
    let busy = true;
    const working = playerRoutes(0);
    await open({
      ...working,
      'POST playback/sessions': (call) => (busy ? {status: 503, json: {}} : working['POST playback/sessions'](call)),
    });
    await press('recent-m0');
    await press('play');
    expect(screen.getByText(t.errors.busy)).toBeTruthy();
    busy = false;
    await press('retry');
    expect(screen.queryByText(t.errors.busy)).toBeNull();
    expect(engines).toHaveLength(1);
  });

  it('chooses the tracks over the video', async () => {
    const {calls} = await open({
      ...playerRoutes(0),
      'GET items/m0': () => ({
        json: {
          ...movie,
          versions: [{...movie.versions[0], audio: [{index: 1}, {index: 2}], subtitles: [{index: 3, language: 'fre'}]}],
        },
      }),
    });
    await press('recent-m0');
    await press('play');
    await act(async () => engines[0].events.onReady());
    expect(screen.getByText(t.tracks)).toBeTruthy();
    await act(async () => pressKey('down'));
    await press('audio-2');
    // The arrows move in the list, not in the video.
    await act(async () => pressKey('right'));
    await press('subtitles-3');
    const bodies = calls.filter((call) => call.url.endsWith('playback/sessions')).map((call) => call.body);
    expect(bodies.map((body) => [body.audioIndex, body.subtitleIndex])).toEqual([
      [1, null],
      [2, null],
      [2, 3],
    ]);
    expect(screen.getByTestId('subtitles-3').props.accessibilityState).toEqual({checked: true});
    await act(async () => {
      expect(back()).toBe(true);
    });
    expect(screen.queryByTestId('tracks')).toBeNull();
    expect(screen.getByTestId('player')).toBeTruthy();
  });

  describe('choices of a page', () => {
    const sources = [
      {serverId: 'local', serverName: 'Home', itemId: 'm0'},
      {serverId: 'peer', serverName: 'Friend', serverUrl: 'https://peer.example', itemId: 'p0'},
    ];
    const token: Record<string, Handler> = {
      'POST me/federation-token': () => ({json: {token: 'peer', expiresAt: new Date(Date.now() + 3e5).toISOString()}}),
    };
    const openMovie = async (extra: Record<string, Handler>) => {
      const server = await open({...token, ...extra});
      await press('menu-movies');
      await act(async () => fireEvent.press(screen.getByText('Movie 0')));
      return server;
    };
    const shown = (line: string) => screen.getByTestId(`choose-${line}`).props.accessibilityLabel;
    const sessions = (calls: any[]) => calls.filter((call) => call.url.endsWith('playback/sessions'));

    it('names the server of the version when it is the only one', async () => {
      await openMovie({
        'GET server': () => ({json: {id: 'local', name: 'Home'}}),
        'GET items/m0': () => ({
          json: {id: 'm0', kind: 'movie', title: 'Copy m0', versions: [{id: 'v', label: '1080p · H264', size: 8.44e9}]},
        }),
      });
      expect(screen.getByText(t.version)).toBeTruthy();
      expect(screen.getByText(`Home · 1080p · H264 · ${sizeLabel(8.44e9)}`)).toBeTruthy();
      expect(screen.queryByTestId('choose-version')).toBeNull();
    });

    it('plays the version picked among those of one server', async () => {
      const {calls} = await openMovie({
        'GET server': () => ({json: {id: 'local', name: 'Home'}}),
        'GET items/m0': () => ({
          json: {
            id: 'm0',
            kind: 'movie',
            title: 'Copy m0',
            versions: [
              {id: 'big', label: '2160p'},
              {id: 'broken', label: '480p', error: 'unreadable'},
              {id: 'small', label: '1080p'},
            ],
          },
        }),
      });
      expect(shown('version')).toBe(`${t.version}, Home · 2160p`);
      await press('choose-version');
      expect(screen.queryByTestId('version-broken')).toBeNull();
      await press('version-small');
      expect(screen.queryByTestId('choices')).toBeNull();
      expect(shown('version')).toBe(`${t.version}, Home · 1080p`);
      await press('play');
      expect(sessions(calls)[0].body.versionId).toBe('small');
    });

    it('offers the versions of every server for a movie, and plays the one picked', async () => {
      const movie = (id: string, more: object = {}) => ({
        json: {id, kind: 'movie', title: `Copy ${id}`, tmdbId: 7, versions: [{id: `v-${id}`, label: '1080p'}], ...more},
      });
      const {calls} = await openMovie({
        'GET items/m0': () => movie('m0', {sources}),
        'GET items/p0': () => movie('p0', {sources: []}),
        'GET kinds/movie/titles/7/sources': () => ({json: {sources, inWatchlist: false}}),
      });
      expect(shown('version')).toBe(`${t.version}, Home · 1080p`);
      await press('choose-version');
      expect(screen.getByRole('radio', {name: 'Home · 1080p', checked: true})).toBeTruthy();
      await press('version-v-p0');
      expect(screen.getByText('Copy p0')).toBeTruthy();
      expect(shown('version')).toBe(`${t.version}, Friend · 1080p`);
      await press('play');
      expect(sessions(calls)[0].url).toBe('https://peer.example/api/v1/playback/sessions');
      expect(sessions(calls)[0].body.versionId).toBe('v-p0');
    });

    describe('with a version that needs no conversion on another server', () => {
      const copy = (id: string, version: object, more: object = {}) => ({
        json: {id, kind: 'movie', title: `Copy ${id}`, tmdbId: 7, versions: [{id: `v-${id}`, ...version}], ...more},
      });
      const hevc = {label: 'HEVC', videoCodec: 'HEVC', resolution: '2160p', size: 9e9};
      const h264 = {label: 'H264', videoCodec: 'H.264', resolution: '1080p', size: 4e9};
      const movieRoutes = (peer: Handler): Record<string, Handler> => ({
        'GET items/m0': () => copy('m0', hevc, {sources}),
        'GET items/p0': peer,
        'GET kinds/movie/titles/7/sources': () => ({json: {sources, inWatchlist: false}}),
      });

      it('moves to its copy', async () => {
        const {calls} = await openMovie(movieRoutes(() => copy('p0', h264)));
        expect(shown('version')).toContain('Friend · H264');
        await press('choose-version');
        const ids = screen.getAllByRole('radio').map((option) => option.props.testID);
        expect(ids).toEqual(['version-v-m0', 'version-v-p0']);
        await press('version-v-m0');
        expect(shown('version')).toContain('Home · HEVC');
        await press('play');
        expect(sessions(calls)[0].body.versionId).toBe('v-m0');
      });

      it('stays on the page as it is once the user did something', async () => {
        let answer = () => {};
        const waiting = new Promise<void>((resolve) => (answer = resolve));
        await openMovie({
          ...movieRoutes(async () => {
            await waiting;
            return copy('p0', h264);
          }),
          'POST items/m0/watchlist': () => ({status: 204, text: ''}),
        });
        await press('watchlist');
        await act(async () => answer());
        expect(shown('version')).toContain('Home · HEVC');
      });
    });

    it('leaves out the versions of a server that does not answer', async () => {
      await openMovie({
        'GET items/m0': () => ({
          json: {id: 'm0', kind: 'movie', title: 'Copy m0', tmdbId: 7, versions: [{id: 'v', label: '1080p'}], sources},
        }),
      });
      expect(screen.getByTestId('value-version')).toBeTruthy();
      expect(screen.getByText('Home · 1080p')).toBeTruthy();
      expect(screen.queryByText(t.errors.network)).toBeNull();
    });

    it('picks the audio and the subtitles, plays them and learns them', async () => {
      const {calls} = await openMovie({
        'GET items/m0': () => ({
          json: {
            id: 'm0',
            kind: 'movie',
            title: 'Copy m0',
            originalLanguage: 'en',
            versions: [
              {
                id: 'v',
                audio: [
                  {index: 1, codec: 'aac', language: 'eng', channels: 2, default: true},
                  {index: 2, codec: 'aac', language: 'fra', channels: 2},
                ],
                subtitles: [{index: 3, codec: 'subrip', language: 'eng', kind: 'text'}],
              },
            ],
          },
        }),
        'PATCH me': () => ({json: {}}),
      });
      await press('choose-audio');
      await press('audio-2');
      // The usual subtitles for this audio.
      expect(shown('subtitles')).not.toContain(t.noSubtitles);
      await press('choose-subtitles');
      await press('subtitles-off');
      expect(shown('subtitles')).toContain(t.noSubtitles);
      await press('play');
      expect(sessions(calls)[0].body).toEqual(expect.objectContaining({audioIndex: 2, subtitleIndex: null}));
      expect(calls.filter((call) => call.method === 'PATCH').map((call) => call.body)).toEqual([
        {trackPreferences: {audio: {en: 'fr'}, subtitles: {}}},
        {trackPreferences: {audio: {}, subtitles: {fr: 'off'}}},
      ]);
    });

    it('closes with Back, which stays on the page', async () => {
      await openMovie({
        'GET items/m0': () => ({
          json: {id: 'm0', kind: 'movie', title: 'Copy m0', versions: [{id: 'a', label: 'A'}, {id: 'b', label: 'B'}]},
        }),
      });
      await press('choose-version');
      await act(async () => {
        expect(back()).toBe(true);
      });
      expect(screen.queryByTestId('choices')).toBeNull();
      expect(shown('version')).toContain('A');
    });

    describe('of a series', () => {
      const next = {id: 'e2', kind: 'episode', title: 'Two', seasonNumber: 1, episodeNumber: 2, positionSeconds: 30};
      const series = (more: object = {}) => ({
        json: {
          id: 'm0',
          kind: 'series',
          title: 'Show',
          tmdbId: 7,
          sources,
          children: [{id: 's1', kind: 'season', title: 'One'}],
          ...more,
        },
      });
      const episode = (id: string, versions: object[], more: object = {}) => ({
        json: {id, kind: 'episode', title: `Episode ${id}`, seasonNumber: 1, episodeNumber: 2, versions, ...more},
      });

      it('names its server when nothing can be played', async () => {
        await openMovie({'GET items/m0': () => series()});
        expect(shown('version')).toBe(`${t.version}, Home`);
        expect(screen.queryByTestId('play')).toBeNull();
      });

      it('plays the version picked of its next episode, and Back returns to it', async () => {
        const {calls} = await openMovie({
          'GET items/m0': () => series({playTarget: next}),
          'GET items/e2': () =>
            episode('e2', [
              {id: 'big', label: '2160p'},
              {id: 'small', label: '1080p'},
            ]),
          'PUT items/e2/progress': () => ({json: {}}),
        });
        expect(screen.getByText(/S1 · E2/)).toBeTruthy();
        await press('choose-version');
        expect(screen.getByTestId('server-peer')).toBeTruthy();
        await press('version-small');
        await press('play');
        expect(sessions(calls)[0].body).toEqual(expect.objectContaining({versionId: 'small', start: 30}));
        await act(async () => {
          back();
        });
        expect(screen.queryByTestId('player')).toBeNull();
        expect(screen.getByRole('header', {name: 'Show'})).toBeTruthy();
      });

      it('switches to another server, whose next episode plays', async () => {
        const {calls} = await openMovie({
          'GET items/m0': () => series({playTarget: next}),
          'GET items/e2': () => episode('e2', [{id: 'v', label: '1080p'}]),
          'GET items/p0': () => series({id: 'p0', sources: [], playTarget: {...next, id: 'p2'}}),
          'GET items/p2': () => episode('p2', [{id: 'pv', label: '720p'}]),
          'GET kinds/series/titles/7/sources': () => ({json: {sources, inWatchlist: false}}),
        });
        await press('choose-version');
        await press('server-peer');
        expect(shown('version')).toBe(`${t.version}, Friend · 720p`);
        await press('play');
        expect(sessions(calls)[0].url).toBe('https://peer.example/api/v1/playback/sessions');
        expect(sessions(calls)[0].body.versionId).toBe('pv');
      });

      it('keeps the copy shown when the server picked does not answer', async () => {
        const {count} = await openMovie({
          'GET items/m0': () => series(),
          'POST items/m0/watched': () => ({status: 204, text: ''}),
        });
        await press('choose-version');
        await press('server-peer');
        expect(screen.getByText(t.errors.network)).toBeTruthy();
        expect(shown('version')).toBe(`${t.version}, Home`);
        await press('watched');
        expect(screen.queryByText(t.errors.network)).toBeNull();
        expect(count('items/p0')).toBe(1);
      });

      it('comes back after its last episode played, or shows the page of the one that fails', async () => {
        const start = async (following: Handler) => {
          await openMovie({
            ...playerRoutes(0),
            'GET items/m0': () => series({playTarget: next}),
            'GET items/e2': () => episode('e2', [{id: 'v'}], {next: {...next, id: 'e3', positionSeconds: 0}}),
            'GET items/e3': following,
            'PUT items/e2/progress': () => ({json: {}}),
            'PUT items/e3/progress': () => ({json: {}}),
          });
          await press('play');
          await act(async () => engines[engines.length - 1].events.onReady());
          await act(async () => pressKey('down'));
          await press('play-next');
        };
        const leave = () =>
          act(async () => {
            back();
          });
        await start(() => episode('e3', [{id: 'v3'}]));
        await leave();
        expect(screen.queryByTestId('player')).toBeNull();
        expect(screen.getByRole('header', {name: 'Show'})).toBeTruthy();
        screen.unmount();
        await start(() => ({status: 404, json: {}}));
        expect(screen.getByText(t.errors.notFound)).toBeTruthy();
        await leave();
        expect(screen.getByRole('header', {name: 'Show'})).toBeTruthy();
      });
    });
  });

  describe('next episode', () => {
    const episode = (n: number, next?: object) => () => ({
      json: {
        id: `e${n}`,
        kind: 'episode',
        title: `Episode ${n}`,
        versions: [{id: `v${n}`, durationSeconds: 4000}],
        next,
      },
    });
    const second = {id: 'e2', kind: 'episode', title: 'Two', seasonNumber: 1, episodeNumber: 2, positionSeconds: 30};
    const routesOf = (extra: Record<string, Handler> = {}): Record<string, Handler> => ({
      ...playerRoutes(0),
      'GET me/home': () => ({
        json: {
          continueWatching: [],
          nextUp: [{id: 'e1', kind: 'episode', title: 'Opening', source: {serverId: 'local'}}],
        },
      }),
      'GET items/e1': episode(1, second),
      'GET items/e2': episode(2),
      'PUT items/e1/progress': () => ({json: {watched: true}}),
      'PUT items/e2/progress': () => ({json: {watched: true}}),
      'PATCH me': () => ({json: {}}),
      ...extra,
    });
    const start = async (extra?: Record<string, Handler>) => {
      const server = await open(routesOf(extra));
      await act(async () => fireEvent.press(screen.getByText('Opening')));
      await press('play');
      await act(async () => engines[0].events.onReady());
      return server;
    };
    const versions = (calls: any[]) =>
      calls
        .filter((call) => call.url.endsWith('playback/sessions'))
        .map((call) => [call.body.versionId, call.body.start]);

    it('is only played by itself when the user asked for it', async () => {
      const {calls} = await start();
      await act(async () => engines[0].events.onEnded());
      expect(screen.queryByTestId('player')).toBeNull();
      expect(versions(calls)).toEqual([['v1', 0]]);
    });

    it('follows the end of the video, then Back opens its page', async () => {
      const {calls} = await start();
      await act(async () => pressKey('down'));
      await press('autoplay');
      expect(calls.find((call) => call.method === 'PATCH')?.body).toEqual({autoplayNext: true});
      expect(screen.getByTestId('autoplay').props.accessibilityState).toEqual({checked: true});
      await act(async () => engines[0].events.onEnded());
      expect(calls.find((call) => call.url.endsWith('items/e1/progress'))?.body.positionSeconds).toBe(4000);
      expect(versions(calls)).toEqual([
        ['v1', 0],
        ['v2', 30],
      ]);
      await act(async () => engines[1].events.onReady());
      await act(async () => {
        // An impatient user must not leave the page too.
        back();
        back();
      });
      expect(screen.queryByTestId('player')).toBeNull();
      expect(screen.getByRole('header', {name: 'Episode 2'})).toBeTruthy();
      await act(async () => {
        expect(back()).toBe(true);
      });
      expect(screen.getByText('Opening')).toBeTruthy();
    });

    it('can be chosen at any time, and its page shows a failure', async () => {
      const {calls} = await start({'GET items/e2': () => ({status: 404, json: {}})});
      await act(async () => pressKey('down'));
      await press('play-next');
      expect(versions(calls)).toEqual([['v1', 0]]);
      expect(screen.queryByTestId('player')).toBeNull();
      expect(screen.getByText(t.errors.notFound)).toBeTruthy();
    });
  });
});
