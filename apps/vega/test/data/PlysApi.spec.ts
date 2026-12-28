import {PlysApi} from '../../src/data/PlysApi';
import {MemorySessionStore} from '../../src/data/sessionStore';
import {fakeServer, SERVER, session, type Handler} from '../fakeServer';

function setup(routes: Record<string, Handler> = {}, store = new MemorySessionStore()) {
  const server = fakeServer(routes);
  return {...server, store, api: new PlysApi(store, server.http)};
}

const failure = (name: string, status?: number) =>
  expect.objectContaining(status === undefined ? {failure: name} : {failure: name, status});

/** A server whose access token 1 has expired, and which refuses a refresh token used twice. */
function expired(): Record<string, Handler> {
  let current = 1;
  return {
    'POST auth/refresh': async ({body}) => {
      await new Promise<void>((resolve) => setTimeout(resolve, 5));
      return body.refreshToken === `refresh-${current}` ? {json: session(++current)} : {status: 401, text: ''};
    },
    'GET items': ({headers}) =>
      current > 1 && headers.Authorization === `Bearer access-${current}`
        ? {json: {ok: true}}
        : {status: 401, text: ''},
  };
}

describe('login', () => {
  it('opens and saves the session', async () => {
    const {api, store, calls} = setup();
    await api.login(`${SERVER}/`, 'ana', 'secret');
    expect(api.user?.displayName).toBe('Ana');
    expect(await store.read()).toEqual({server: SERVER, refreshToken: 'refresh-1'});
    expect(calls[1].body).toMatchObject({username: 'ana', password: 'secret', tokenDelivery: 'body'});
    expect(calls[1].headers['User-Agent']).toMatch(/^Plys-Vega\/\d/);
    expect(calls[1].headers.Authorization).toBeUndefined();
  });

  it.each<[string, number, Handler]>([
    ['notPlys', 200, () => ({text: '<html>'})],
    ['notPlys', 404, () => ({status: 404, text: ''})],
    ['notPlys', 200, () => ({json: {needsSetup: false}, url: 'https://evil.example/api/v1/setup/status'})],
    ['network', 502, () => ({status: 502, text: ''})],
    ['rateLimited', 429, () => ({status: 429, text: ''})],
    ['setup', 0, () => ({json: {needsSetup: true}})],
  ])('stops before sending the password: %s %d', async (name, status, probe) => {
    const {api, count} = setup({'GET setup/status': probe});
    await expect(api.login(SERVER, 'ana', 'secret')).rejects.toEqual(failure(name, status));
    expect(count('auth/login')).toBe(0);
  });

  it('reports an unreachable server and wrong credentials', async () => {
    const down = setup({
      'GET setup/status': () => {
        throw new TypeError('Network request failed');
      },
    });
    await expect(down.api.login(SERVER, 'ana', 'x')).rejects.toEqual(failure('network'));
    const wrong = setup({'POST auth/login': () => ({status: 401, text: ''})});
    await expect(wrong.api.login(SERVER, 'ana', 'x')).rejects.toEqual(failure('credentials', 401));
  });

  it('gives up on a server that never answers', async () => {
    jest.useFakeTimers();
    try {
      const api = new PlysApi(
        new MemorySessionStore(),
        (_, init) =>
          new Promise((_resolve, reject) => init!.signal!.addEventListener('abort', () => reject(new Error()))),
      );
      const result = expect(api.login(SERVER, 'ana', 'x')).rejects.toEqual(failure('network'));
      await jest.advanceTimersByTimeAsync(10_000);
      await result;
    } finally {
      jest.useRealTimers();
    }
  });

  it('does not stay signed in when the session cannot be saved', async () => {
    const store = new MemorySessionStore();
    store.save = async () => {
      throw new Error('disk');
    };
    const {api} = setup({}, store);
    await expect(api.login(SERVER, 'ana', 'secret')).rejects.toEqual(failure('storage'));
    expect(api.user).toBeNull();
  });
});

describe('refresh', () => {
  it('happens once for concurrent requests', async () => {
    const {api, store, count} = setup(expired());
    await api.login(SERVER, 'ana', 'secret');
    const results = await Promise.all([api.request('items'), api.request('items'), api.request('items')]);
    expect(results).toEqual([{ok: true}, {ok: true}, {ok: true}]);
    expect(count('auth/refresh')).toBe(1);
    expect(await store.read()).toEqual({server: SERVER, refreshToken: 'refresh-2'});
  });

  it('is not repeated for a 401 that arrives after it', async () => {
    let release = () => {};
    const slow = new Promise<void>((resolve) => (release = resolve));
    const routes = expired();
    const {api, count} = setup({
      ...routes,
      'GET slow': async (call) => {
        if (call.headers.Authorization === 'Bearer access-1') {
          await slow;
          return {status: 401, text: ''};
        }
        return {json: {token: call.headers.Authorization}};
      },
    });
    await api.login(SERVER, 'ana', 'secret');
    const late = api.request('slow');
    await api.request('items');
    release();
    expect(await late).toEqual({token: 'Bearer access-2'});
    expect(count('auth/refresh')).toBe(1);
  });

  it('closes the session when the server refuses it', async () => {
    const {api, store} = setup({...expired(), 'POST auth/refresh': () => ({status: 401, text: ''})});
    await api.login(SERVER, 'ana', 'secret');
    await expect(api.request('items')).rejects.toEqual(failure('session', 401));
    expect(api.user).toBeNull();
    expect(await store.read()).toBeNull();
  });

  it('keeps the session when the server is unreachable', async () => {
    const {api, store} = setup({
      ...expired(),
      'POST auth/refresh': () => {
        throw new TypeError('Network request failed');
      },
    });
    await api.login(SERVER, 'ana', 'secret');
    await expect(api.request('items')).rejects.toEqual(failure('network'));
    expect(api.user).not.toBeNull();
    expect(await store.read()).not.toBeNull();
  });

  it('never sends the token of a new server to the previous one', async () => {
    let release = () => {};
    const slow = new Promise<void>((resolve) => (release = resolve));
    const {api, calls} = setup({
      'GET items': async () => {
        await slow;
        return {status: 401, text: ''};
      },
      'POST auth/login': ({url}) => ({json: url.startsWith(SERVER) ? session(1) : session(9, 'u9')}),
    });
    await api.login(SERVER, 'ana', 'secret');
    const late = expect(api.request('items')).rejects.toEqual(failure('session', 401));
    await api.login('https://other.example', 'ana', 'secret');
    release();
    await late;
    expect(calls.filter((call) => call.headers.Authorization === 'Bearer access-9')).toEqual([]);
    expect(api.user?.id).toBe('u9');
  });
});

describe('restore', () => {
  it('reopens a saved session with a new token', async () => {
    const {api, store} = setup(expired());
    expect(await api.restore()).toBe(false);
    await store.save({server: SERVER, refreshToken: 'refresh-1'});
    expect(await api.restore()).toBe(true);
    expect(await store.read()).toEqual({server: SERVER, refreshToken: 'refresh-2'});
  });

  it('keeps the saved session when the server is unreachable', async () => {
    const {api, store} = setup();
    await store.save({server: SERVER, refreshToken: 'refresh-1'});
    await expect(api.restore()).rejects.toEqual(failure('network'));
    expect(await store.read()).not.toBeNull();
  });
});

describe('logout', () => {
  it('forgets the session even when the server is unreachable', async () => {
    const {api, store} = setup({
      'POST auth/logout': () => {
        throw new TypeError('Network request failed');
      },
    });
    await api.login(SERVER, 'ana', 'secret');
    await api.logout();
    expect(api.user).toBeNull();
    expect(await store.read()).toBeNull();
  });

  it('revokes the token of a refresh under way', async () => {
    const {api, calls} = setup(expired());
    await api.login(SERVER, 'ana', 'secret');
    const pending = api.request('items').catch(() => {});
    await new Promise<void>((resolve) => setTimeout(resolve, 1));
    await api.logout();
    await pending;
    expect(calls.find((call) => call.url.endsWith('auth/logout'))?.body).toEqual({refreshToken: 'refresh-2'});
    expect(api.user).toBeNull();
  });
});

describe('phone sign-in', () => {
  const start = (json: object): Record<string, Handler> => ({
    'POST auth/device': () => ({json: {deviceCode: 'd', userCode: 'AB CD', interval: 5, ...json}}),
  });

  it('uses the public address, or the one of the TV', async () => {
    const open = setup(start({verificationUrl: 'https://public.example/link?code=ABCD'}));
    expect(await open.api.startDeviceLogin(SERVER)).toMatchObject({
      verificationUrl: 'https://public.example/link?code=ABCD',
      manualUrl: 'https://public.example/link',
      intervalMs: 5000,
    });
    const local = setup(start({verificationUrl: '', interval: 0}));
    expect(await local.api.startDeviceLogin(SERVER)).toMatchObject({
      verificationUrl: `${SERVER}/link?code=AB%20CD`,
      manualUrl: `${SERVER}/link`,
      intervalMs: 1000,
    });
  });

  it('waits, signs in, and reports an ended request', async () => {
    const answers = [{status: 409, text: ''}, {json: session(1)}, {status: 404, text: ''}];
    const {api} = setup({'POST auth/device/token': () => answers.shift()!});
    const login = {server: SERVER, deviceCode: 'd'};
    expect(await api.pollDeviceLogin(login)).toBe(false);
    expect(await api.pollDeviceLogin(login)).toBe(true);
    expect(api.user?.id).toBe('u1');
    await expect(api.pollDeviceLogin(login)).rejects.toEqual(failure('deviceLogin', 404));
  });

  it('revokes a session approved after the user left', async () => {
    const {api, count} = setup({'POST auth/device/token': () => ({json: session(1)})});
    expect(await api.pollDeviceLogin({server: SERVER, deviceCode: 'd'}, () => false)).toBe(false);
    expect(api.user).toBeNull();
    expect(count('auth/logout')).toBe(1);
  });
});
