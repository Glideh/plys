import {act, fireEvent, render, screen} from '@testing-library/react-native';
import React from 'react';
import {BackHandler} from 'react-native';
import {App} from '../src/App';
import {PlysApi} from '../src/data/PlysApi';
import {MemorySessionStore} from '../src/data/sessionStore';
import {t} from '../src/i18n';
import {qrRuns} from '../src/ui/QrCode';
import {fakeServer, oneSession, savedTokens, session, type Handler} from './fakeServer';

async function start(routes: Record<string, Handler>, store = new MemorySessionStore()) {
  const server = fakeServer(routes);
  render(<App api={new PlysApi(store, server.http)} />);
  await act(async () => {});
  return {...server, store};
}

async function open(routes: Record<string, Handler> = {}) {
  const server = await start(routes);
  fireEvent.changeText(screen.getByTestId('server'), 'http://192.168.1.10:8080');
  return server;
}

const press = (id: string) => act(async () => fireEvent.press(screen.getByTestId(id)));

beforeEach(() => jest.useFakeTimers());
afterEach(() => jest.useRealTimers());

it('signs in with a password, then out', async () => {
  const {calls, count} = await open();
  await press('sign-in');
  expect(calls).toEqual([]);
  fireEvent.changeText(screen.getByTestId('username'), ' ana ');
  fireEvent.changeText(screen.getByTestId('password'), 'secret');
  await press('sign-in');
  expect(calls[1].url).toBe('http://192.168.1.10:8080/api/v1/auth/login');
  expect(calls[1].body.username).toBe('ana');
  expect(screen.getByTestId('menu-home')).toBeTruthy();
  await press('sign-out');
  expect(count('auth/logout')).toBe(1);
  expect(screen.getByTestId('server')).toBeTruthy();
});

it('explains a refused password and clears it', async () => {
  await open({'POST auth/login': () => ({status: 401, text: ''})});
  fireEvent.changeText(screen.getByTestId('username'), 'ana');
  fireEvent.changeText(screen.getByTestId('password'), 'wrong');
  await press('sign-in');
  expect(screen.getByText(t.errors.credentials)).toBeTruthy();
  expect(screen.getByTestId('password').props.value).toBe('');
});

describe('with a phone', () => {
  const device: Record<string, Handler> = {
    'POST auth/device': () => ({json: {deviceCode: 'd', userCode: 'ABCD-EFGH', verificationUrl: '', interval: 5}}),
  };

  it('waits through a dropped connection until the approval', async () => {
    const answers = [
      () => ({status: 409, text: ''}),
      () => {
        throw new TypeError('Network request failed');
      },
      () => ({json: session(1)}),
    ];
    await open({...device, 'POST auth/device/token': () => answers.shift()!()});
    await press('phone');
    expect(screen.getByText('ABCD-EFGH')).toBeTruthy();
    await act(() => jest.advanceTimersByTimeAsync(10_000));
    expect(screen.getByText('ABCD-EFGH')).toBeTruthy();
    await act(() => jest.advanceTimersByTimeAsync(5_000));
    expect(screen.getByTestId('menu-home')).toBeTruthy();
  });

  it('stops asking after Back, and explains an ended request', async () => {
    const {count} = await open({...device, 'POST auth/device/token': () => ({status: 404, text: ''})});
    await press('phone');
    await press('phone-back');
    await act(() => jest.advanceTimersByTimeAsync(20_000));
    expect(count('auth/device/token')).toBe(0);
    await press('phone');
    await act(() => jest.advanceTimersByTimeAsync(5_000));
    expect(screen.getByText(t.errors.deviceLogin)).toBeTruthy();
  });
});

describe('with a saved session', () => {
  const saved = async () => {
    const store = new MemorySessionStore();
    await store.save(oneSession('refresh-1', 'http://192.168.1.10:8080'));
    return store;
  };

  it('opens without signing in', async () => {
    const {store} = await start({'POST auth/refresh': () => ({json: session(2)})}, await saved());
    expect(screen.getByTestId('menu-home')).toBeTruthy();
    expect(await savedTokens(store)).toEqual(['refresh-2']);
  });

  it('can retry when the server is unreachable', async () => {
    const answers = [
      () => {
        throw new TypeError('Network request failed');
      },
      () => ({json: session(2)}),
    ];
    const {store} = await start({'POST auth/refresh': () => answers.shift()!()}, await saved());
    expect(screen.getByText(t.errors.network)).toBeTruthy();
    expect(await savedTokens(store)).toEqual(['refresh-1']);
    await press('retry');
    expect(screen.getByTestId('menu-home')).toBeTruthy();
  });

  it('asks to sign in again, at the same server, when the session has ended', async () => {
    await start({'POST auth/refresh': () => ({status: 401, text: ''})}, await saved());
    expect(screen.getByText(t.errors.session)).toBeTruthy();
    expect(screen.getByTestId('server').props.value).toBe('192.168.1.10:8080');
  });

  it('asks to sign in when the saved session cannot be read', async () => {
    const store = await saved();
    store.read = async () => {
      throw new Error('vault');
    };
    await start({}, store);
    expect(screen.getByText(t.errors.storage)).toBeTruthy();
    expect(screen.getByTestId('server')).toBeTruthy();
  });
});

describe('with two accounts', () => {
  const two = async () => {
    const store = new MemorySessionStore();
    const server = 'http://192.168.1.10:8080';
    await store.save({
      sessions: [
        {server, refreshToken: 'ana-1', user: {id: 'ana', name: 'Ana', avatarUpdatedAt: '2026-12-01T10:00:00Z'}},
        {server, refreshToken: 'bob-1', user: {id: 'bob', name: 'Bob'}},
      ],
      current: 0,
    });
    return store;
  };
  const refresh: Handler = ({body}) => {
    const [id, count] = body.refreshToken.split('-');
    const name = id === 'ana' ? 'Ana' : 'Bob';
    return {
      json: {
        accessToken: id,
        refreshToken: `${id}-${Number(count) + 1}`,
        user: {id, username: id, displayName: name, locale: 'fr', avatarUpdatedAt: id === 'ana' ? '2026' : undefined},
      },
    };
  };

  it('shows the avatar of the account in use, and switches to the other one', async () => {
    const {store, count} = await start({'POST auth/refresh': refresh}, await two());
    expect(screen.getByTestId('avatar-image').props.source.uri).toBe(
      'http://192.168.1.10:8080/api/v1/images/avatars/ana?v=2026',
    );
    await press('menu-accounts');
    // Pressed twice, it sends the token once.
    await act(async () => {
      fireEvent.press(screen.getByTestId('account-1'));
      fireEvent.press(screen.getByTestId('account-1'));
    });
    expect(count('auth/refresh')).toBe(2);
    expect(screen.queryByTestId('account-1')).toBeNull();
    expect(screen.queryByTestId('avatar-image')).toBeNull();
    expect(await savedTokens(store)).toEqual(['ana-2', 'bob-2']);
    expect((await store.read()).current).toBe(1);
  });

  it('asks which account to use after signing out, then to sign in once none is left', async () => {
    const {store} = await start({'POST auth/refresh': refresh}, await two());
    await press('sign-out');
    expect(screen.getByText(t.chooseAccount)).toBeTruthy();
    expect(screen.queryByText('Ana')).toBeNull();
    await press('account-sign-out-0');
    expect(screen.getByTestId('server').props.value).toBe('192.168.1.10:8080');
    expect(await savedTokens(store)).toEqual([]);
  });

  it('offers the other account when the server cannot confirm the one in use', async () => {
    let down = true;
    await start(
      {
        'POST auth/refresh': (call) => {
          if (down) {
            throw new TypeError('Network request failed');
          }
          return refresh(call);
        },
      },
      await two(),
    );
    expect(screen.getByText(t.errors.network)).toBeTruthy();
    down = false;
    await press('account-1');
    expect(screen.getByTestId('menu-home')).toBeTruthy();
  });

  it('keeps the account in use while another one is added', async () => {
    const handlers: (() => boolean | null | undefined)[] = [];
    const spy = jest.spyOn(BackHandler, 'addEventListener').mockImplementation((_, handler) => {
      handlers.push(handler);
      return {remove: () => handlers.splice(handlers.indexOf(handler), 1)};
    });
    const {store} = await start(
      {'POST auth/refresh': refresh, 'POST auth/login': () => ({status: 401, text: ''})},
      await two(),
    );
    await press('menu-accounts');
    await press('account-add');
    fireEvent.changeText(screen.getByTestId('username'), 'eve');
    fireEvent.changeText(screen.getByTestId('password'), 'wrong');
    await press('sign-in');
    expect(screen.getByText(t.errors.credentials)).toBeTruthy();
    await act(async () => {
      expect(handlers[handlers.length - 1]()).toBe(true);
    });
    expect(screen.getByTestId('menu-home')).toBeTruthy();
    expect(await savedTokens(store)).toEqual(['ana-2', 'bob-1']);
    spy.mockRestore();
  });

  it('opens the account just added', async () => {
    const {store} = await start(
      {'POST auth/refresh': refresh, 'POST auth/login': () => ({json: session(9, 'eve')})},
      await two(),
    );
    await press('menu-accounts');
    await press('account-add');
    fireEvent.changeText(screen.getByTestId('username'), 'eve');
    fireEvent.changeText(screen.getByTestId('password'), 'secret');
    await press('sign-in');
    expect(screen.getByTestId('menu-home')).toBeTruthy();
    expect(await savedTokens(store)).toEqual(['ana-2', 'bob-1', 'refresh-9']);
    expect((await store.read()).current).toBe(2);
  });

  it('says why another account cannot be opened, and leaves the one in use', async () => {
    await start(
      {'POST auth/refresh': (call) => (call.body.refreshToken === 'bob-1' ? {status: 401, text: ''} : refresh(call))},
      await two(),
    );
    await press('menu-accounts');
    await press('account-1');
    expect(screen.getByText(t.errors.session)).toBeTruthy();
    expect(screen.queryByTestId('account-1')).toBeNull();
    expect(screen.getByTestId('menu-home')).toBeTruthy();
  });
});

it('draws the finder patterns of the QR code', () => {
  const {size, runs} = qrRuns('https://plys.example/link?code=ABCD-EFGH');
  expect(runs).toContainEqual([0, 0, 7]);
  expect(runs).toContainEqual([0, size - 7, 7]);
  expect(runs).toContainEqual([size - 1, 0, 7]);
});
