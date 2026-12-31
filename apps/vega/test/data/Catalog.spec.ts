import {Catalog, cardRef} from '../../src/data/Catalog';
import {PlysApi} from '../../src/data/PlysApi';
import {MemorySessionStore} from '../../src/data/sessionStore';
import {fakeServer, SERVER, session, type Handler} from '../fakeServer';

const PEER = 'https://peer.example';
const peer = {serverId: 'peer', serverUrl: PEER, itemId: 'p1'};

async function setup(routes: Record<string, Handler>) {
  const server = fakeServer(routes);
  const api = new PlysApi(new MemorySessionStore(), server.http);
  await api.login(SERVER, 'ana', 'secret');
  return {...server, api, catalog: new Catalog(api)};
}

const token =
  (value: string, seconds: number): Handler =>
  () => ({
    json: {token: value, expiresAt: new Date(Date.now() + seconds * 1000).toISOString()},
  });

it('opens the copy of the own server at the address used to sign in', async () => {
  const {catalog, calls, count} = await setup({
    'GET kinds/movies/items': () => ({
      json: {
        total: 1,
        items: [
          {
            id: 'x',
            kind: 'movie',
            title: 'A',
            sources: [peer, {serverId: 'local', serverUrl: 'http://public', itemId: 'l1'}],
          },
        ],
      },
    }),
    'GET items/l1': () => ({json: {id: 'l1'}}),
  });
  const page = await catalog.page('movies', 'added', 40);
  await catalog.page('movies', 'added', 80);
  expect(count('server')).toBe(1);
  expect(calls.some((call) => call.url.endsWith('kinds/movies/items?query=&sort=added&offset=40&limit=40'))).toBe(true);
  const ref = cardRef(page.items[0]);
  expect(ref.id).toBe('l1');
  await catalog.item(ref);
  expect(calls[calls.length - 1].url).toBe(`${SERVER}/api/v1/items/l1`);
});

it('asks a paired server with its own token, never the one of the session', async () => {
  const {catalog, calls, count} = await setup({
    'POST me/federation-token': token('peer-token', 300),
    'GET items/p1': () => ({json: {id: 'p1'}}),
  });
  const ref = cardRef({id: 'x', kind: 'movie', title: 'A', sources: [peer]});
  await catalog.item(ref);
  await catalog.item(ref);
  expect(count('me/federation-token')).toBe(1);
  expect(calls.find((call) => call.url.endsWith('federation-token'))?.body).toEqual({audience: 'peer'});
  const sent = calls.filter((call) => call.url.startsWith(PEER));
  expect(sent.map((call) => call.headers.Authorization)).toEqual(['Bearer peer-token', 'Bearer peer-token']);
});

it('renews an expired or refused token of a paired server, and keeps the session', async () => {
  const {api, catalog, count} = await setup({
    'POST me/federation-token': token('peer-token', 10),
    'GET items/p1': () => ({status: 401, text: ''}),
  });
  await expect(catalog.item({id: 'p1', source: peer})).rejects.toMatchObject({failure: 'server', status: 401});
  expect(count('me/federation-token')).toBe(2);
  expect(api.user).not.toBeNull();
});

it('does not reuse the token of a paired server for another user', async () => {
  let id = 'u1';
  const {api, catalog, count} = await setup({
    'POST auth/login': () => ({json: session(1, id)}),
    'POST me/federation-token': token('peer-token', 300),
    'GET items/p1': () => ({json: {id: 'p1'}}),
  });
  await catalog.item({id: 'p1', source: peer});
  await api.logout();
  id = 'u2';
  await api.login(SERVER, 'bob', 'secret');
  await catalog.item({id: 'p1', source: peer});
  expect(count('me/federation-token')).toBe(2);
});

it('removes every copy of a title from the watchlist', async () => {
  const done = () => ({status: 204, text: ''});
  const {catalog, calls} = await setup({
    'DELETE kinds/movie/titles/7/watchlist': done,
    'DELETE items/v1/watchlist': done,
  });
  await catalog.setWatchlisted({id: 'm1'}, {id: 'm1', kind: 'movie', title: 'A', tmdbId: 7}, false);
  await catalog.setWatchlisted({id: 'v1'}, {id: 'v1', kind: 'video', title: 'B'}, false);
  expect(calls.slice(-2).map((call) => call.url.split('/api/v1/')[1])).toEqual([
    'kinds/movie/titles/7/watchlist',
    'items/v1/watchlist',
  ]);
});

describe('a title on several servers', () => {
  const own = {serverId: 'local', serverName: 'Plys', itemId: 'l1'};
  const movie = (id: string, extra: object = {}) => ({
    json: {id, kind: 'movie', title: 'A', tmdbId: 7, versions: [{id: `v-${id}`}], ...extra},
  });
  const broken = {versions: [{id: 'v', error: 'unreadable'}]};

  it('shows another copy when the one opened cannot be played, unless it was picked', async () => {
    const {catalog} = await setup({
      'POST me/federation-token': token('peer-token', 300),
      'GET items/l1': () => movie('l1', {...broken, sources: [own, peer], inWatchlist: true}),
      'GET items/p1': () => movie('p1'),
    });
    const title = await catalog.title({id: 'l1'});
    expect(title.ref).toEqual({id: 'p1', source: peer});
    expect(title.item).toMatchObject({id: 'p1', inWatchlist: true});
    expect(title.serverName).toBe('');
    expect((await catalog.title({id: 'l1'}, true)).item.id).toBe('l1');
  });

  it('keeps the copy opened when no other answers', async () => {
    const {catalog} = await setup({'GET items/l1': () => movie('l1', {...broken, sources: [own, peer]})});
    const title = await catalog.title({id: 'l1'});
    expect(title.item.id).toBe('l1');
    expect(title.serverName).toBe('Plys');
    expect(title.sources).toHaveLength(2);
  });

  it('asks the own server about the other copies of the one of a paired server', async () => {
    const {catalog} = await setup({
      'POST me/federation-token': token('peer-token', 300),
      'GET items/p1': () => movie('p1', {sources: []}),
      'GET kinds/movie/titles/7/sources': () => ({json: {sources: [own, peer], inWatchlist: true}}),
    });
    const title = await catalog.title({id: 'p1', source: peer});
    expect(title.sources.map((copy) => copy.serverUrl)).toEqual([null, PEER]);
    expect(title.item.inWatchlist).toBe(true);
  });
});

it('builds image addresses', async () => {
  const {catalog} = await setup({});
  expect(catalog.mediaUrl('/api/v1/images/a.jpg')).toBe(`${SERVER}/api/v1/images/a.jpg`);
  expect(catalog.mediaUrl('/api/v1/images/a.jpg', peer)).toBe(`${PEER}/api/v1/images/a.jpg`);
  expect(catalog.mediaUrl('https://other/a.jpg')).toBe('https://other/a.jpg');
});
