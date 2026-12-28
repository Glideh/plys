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
    'DELETE kinds/movies/titles/7/watchlist': done,
    'DELETE items/v1/watchlist': done,
  });
  await catalog.setWatchlisted({id: 'm1'}, {id: 'm1', kind: 'movie', title: 'A', tmdbId: 7}, false);
  await catalog.setWatchlisted({id: 'v1'}, {id: 'v1', kind: 'video', title: 'B'}, false);
  expect(calls.slice(-2).map((call) => call.url.split('/api/v1/')[1])).toEqual([
    'kinds/movies/titles/7/watchlist',
    'items/v1/watchlist',
  ]);
});

it('builds image addresses', async () => {
  const {catalog} = await setup({});
  expect(catalog.imageUrl('/api/v1/images/a.jpg')).toBe(`${SERVER}/api/v1/images/a.jpg`);
  expect(catalog.imageUrl('/api/v1/images/a.jpg', peer)).toBe(`${PEER}/api/v1/images/a.jpg`);
  expect(catalog.imageUrl('https://other/a.jpg')).toBe('https://other/a.jpg');
});
